package com.oliver.erydon.util;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.ErydonConfig;
import com.oliver.erydon.block.BrazierBlock;
import com.oliver.erydon.block.CeilingBlock;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.block.CoverBlock;
import com.oliver.erydon.block.LightBlock;
import com.oliver.erydon.block.LightPendantBlock;
import com.oliver.erydon.block.LightPendantHaloBlock;
import com.oliver.erydon.block.OilBurnerBlock;
import com.oliver.erydon.block.StoneLightOcclusion;
import com.oliver.erydon.block.WallLightBlock;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.WorldChunk;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Rechecks dynamic light sources and saved light around stone barriers in bounded batches.
 * Chunk palette filtering avoids visiting individual cells in sections that do
 * not contain a configured light family.
 */
public final class ErydonLightUpdateQueue {
    private static final int MODERN_LIGHTS = 1;
    private static final int WALL_LIGHTS = 1 << 1;
    private static final int PENDANT_LIGHTS = 1 << 2;
    private static final int BRAZIERS = 1 << 3;
    private static final int OIL_BURNERS = 1 << 4;
    private static final int CEILINGS_AND_COVERS = 1 << 5;
    private static final int ALL_LIGHT_FAMILIES = (1 << 6) - 1;
    private static final int STONE_BARRIERS = 1 << 6;
    private static final Direction[] FACES = Direction.values();
    private static final int CHUNKS_SCANNED_PER_TICK = 2;
    private static final int LIGHTS_CHECKED_PER_TICK = 512;
    private static final int MAX_PENDING_LIGHTS_BEFORE_SCAN = 8_192;
    private static final int STALE_CHUNKS_DISCARDED_PER_TICK = 64;
    private static final int STALE_LIGHTS_DISCARDED_PER_TICK = 2_048;
    private static final Map<ServerWorld, WorldWork> WORK_BY_WORLD = new HashMap<>();
    private static boolean registered;

    private ErydonLightUpdateQueue() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;

        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            WorldWork work = work(world);
            long chunkKey = chunk.getPos().toLong();
            work.loadedChunks.add(chunkKey);
            work.queueChunk(chunkKey, ALL_LIGHT_FAMILIES | STONE_BARRIERS);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            WorldWork work = work(world);
            long chunkKey = chunk.getPos().toLong();
            work.loadedChunks.remove(chunkKey);
            work.queuedChunkMasks.remove(chunkKey);
        });
        ServerTickEvents.END_WORLD_TICK.register(ErydonLightUpdateQueue::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORK_BY_WORLD.clear());
    }

    public static void queueChangedLoadedChunks(
            MinecraftServer server,
            ErydonConfig.ServerSnapshot previous,
            ErydonConfig.ServerSnapshot current
    ) {
        int familyMask = changedFamilyMask(previous, current);
        if (familyMask == 0) {
            return;
        }

        int queued = 0;
        for (ServerWorld world : server.getWorlds()) {
            WorldWork work = work(world);
            if (!work.loadedChunks.isEmpty()) {
                work.announceCompletion = true;
            }
            for (long chunkKey : work.loadedChunks) {
                if (work.queueChunk(chunkKey, familyMask)) {
                    queued++;
                }
            }
        }
        Erydon.LOGGER.info("[{}] Queued {} loaded chunk{} for staged light refresh.",
                Erydon.MOD_ID, queued, queued == 1 ? "" : "s");
    }

    private static void tick(ServerWorld world) {
        WorldWork work = work(world);
        int chunksScanned = 0;
        int staleChunks = 0;
        int chunksAtStart = work.pendingChunks.size();
        while (chunksAtStart-- > 0 && chunksScanned < CHUNKS_SCANNED_PER_TICK
                // A dense chunk can contribute more than the per-tick relight budget.
                // Drain that work before scanning another; queued chunk masks remain intact.
                && work.pendingLights.size() < MAX_PENDING_LIGHTS_BEFORE_SCAN
                && staleChunks < STALE_CHUNKS_DISCARDED_PER_TICK
                && !work.pendingChunks.isEmpty()) {
            long chunkKey = work.pendingChunks.dequeueLong();
            Integer familyMask = work.queuedChunkMasks.remove(chunkKey);
            if (familyMask == null) {
                staleChunks++;
                continue;
            }

            int chunkX = ChunkPos.getPackedX(chunkKey);
            int chunkZ = ChunkPos.getPackedZ(chunkKey);
            WorldChunk chunk = loadedChunk(world, chunkX, chunkZ);
            if (chunk == null) {
                // The load event can precede publication of the completed chunk.
                // Keep its light refresh for a later tick without waiting or spinning.
                if (work.loadedChunks.contains(chunkKey)) work.queueChunk(chunkKey, familyMask);
                staleChunks++;
                continue;
            }
            chunksScanned++;
            boolean recheckStone = (familyMask & STONE_BARRIERS) != 0;
            chunk.forEachBlockMatchingPredicate(
                    state -> isConfiguredLight(state, familyMask) || recheckStone && StoneLightOcclusion.canOcclude(state),
                    (pos, state) -> {
                        work.queueLight(pos.asLong());
                        if (!recheckStone) return;
                        int faces = StoneLightOcclusion.blockedFaces(state);
                        // A stale value can survive on the far side of a newly sealed light link.
                        for (Direction face : FACES) {
                            if ((faces & (1 << face.ordinal())) != 0) {
                                work.queueLight(BlockPos.offset(pos.asLong(), face));
                            }
                        }
                    }
            );
        }

        int lightsChecked = 0;
        int staleLights = 0;
        while (lightsChecked < LIGHTS_CHECKED_PER_TICK
                && staleLights < STALE_LIGHTS_DISCARDED_PER_TICK
                && !work.pendingLights.isEmpty()) {
            long packed = work.pendingLights.dequeueLong();
            work.queuedLights.remove(packed);
            BlockPos pos = BlockPos.fromLong(packed);
            if (!world.isOutOfHeightLimit(pos) && world.isChunkLoaded(pos)) {
                world.getChunkManager().getLightingProvider().checkBlock(pos);
                lightsChecked++;
            } else {
                staleLights++;
            }
        }

        if (work.announceCompletion && work.pendingChunks.isEmpty() && work.pendingLights.isEmpty()) {
            work.announceCompletion = false;
            Erydon.LOGGER.info("[{}] Finished staged light refresh in {}.",
                    Erydon.MOD_ID, world.getRegistryKey().getValue());
        }
    }

    /** Saved emitting mode, independent of a temporarily configured maximum of zero. */
    public static boolean isConfiguredLight(BlockState state) {
        return isConfiguredLight(state, ALL_LIGHT_FAMILIES);
    }

    static boolean isConfiguredLight(BlockState state, int familyMask) {
        Block block = state.getBlock();
        if (block instanceof WallLightBlock) {
            return (familyMask & WALL_LIGHTS) != 0 && state.get(LightBlock.LIT);
        }
        if (block instanceof LightBlock) {
            return (familyMask & MODERN_LIGHTS) != 0 && state.get(LightBlock.LIT);
        }
        if (block instanceof LightPendantBlock) {
            var part = state.get(LightPendantBlock.PART);
            return (familyMask & PENDANT_LIGHTS) != 0 && state.get(LightPendantBlock.LIT)
                    && (part == LightPendantBlock.Part.SINGLE || part == LightPendantBlock.Part.BOTTOM);
        }
        if (block instanceof LightPendantHaloBlock) {
            return (familyMask & PENDANT_LIGHTS) != 0 && state.get(LightPendantHaloBlock.LIT);
        }
        if (block instanceof BrazierBlock) {
            return (familyMask & BRAZIERS) != 0;
        }
        if (block instanceof OilBurnerBlock) {
            return (familyMask & OIL_BURNERS) != 0;
        }
        if ((familyMask & CEILINGS_AND_COVERS) == 0) {
            return false;
        }
        if (block instanceof CeilingBlock) {
            return state.get(CeilingBlock.LIGHT) != CeilingBlock.CeilingLight.NONE;
        }
        if (block instanceof CoverBlock) {
            return CoverBlock.isLightEnabled(state);
        }
        return block instanceof CorniceAssemblyBlock
                && state.get(CorniceAssemblyBlock.LIGHT) != CorniceAssemblyBlock.Light.OFF;
    }

    static int changedFamilyMask(
            ErydonConfig.ServerSnapshot previous,
            ErydonConfig.ServerSnapshot current
    ) {
        int mask = 0;
        if (previous.modernLightLevel() != current.modernLightLevel()) {
            mask |= MODERN_LIGHTS;
        }
        if (previous.wallLightLevel() != current.wallLightLevel()) {
            mask |= WALL_LIGHTS;
        }
        if (previous.pendantLightLevel() != current.pendantLightLevel()) {
            mask |= PENDANT_LIGHTS;
        }
        if (previous.brazierLightLevel() != current.brazierLightLevel()) {
            mask |= BRAZIERS;
        }
        if (previous.oilBurnerLightLevel() != current.oilBurnerLightLevel()) {
            mask |= OIL_BURNERS;
        }
        if (previous.cofferedCeilingLightLevel() != current.cofferedCeilingLightLevel()) {
            mask |= CEILINGS_AND_COVERS;
        }
        return mask;
    }

    private static WorldChunk loadedChunk(ServerWorld world, int chunkX, int chunkZ) {
        return world.getChunkManager().getWorldChunk(chunkX, chunkZ);
    }

    private static WorldWork work(ServerWorld world) {
        return WORK_BY_WORLD.computeIfAbsent(world, ignored -> new WorldWork());
    }

    private static final class WorldWork {
        private final Set<Long> loadedChunks = new HashSet<>();
        private final Map<Long, Integer> queuedChunkMasks = new HashMap<>();
        private final LongArrayFIFOQueue pendingChunks = new LongArrayFIFOQueue();
        private final LongArrayFIFOQueue pendingLights = new LongArrayFIFOQueue();
        private final LongOpenHashSet queuedLights = new LongOpenHashSet();
        private boolean announceCompletion;

        private void queueLight(long pos) {
            if (queuedLights.add(pos)) pendingLights.enqueue(pos);
        }

        private boolean queueChunk(long chunkKey, int familyMask) {
            Integer queuedMask = queuedChunkMasks.get(chunkKey);
            if (queuedMask != null) {
                queuedChunkMasks.put(chunkKey, queuedMask | familyMask);
                return false;
            }
            queuedChunkMasks.put(chunkKey, familyMask);
            pendingChunks.enqueue(chunkKey);
            return true;
        }
    }
}
