package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.chunk.WorldChunk;

/** A synchronous shape query can inspect already available neighbours, even when another mod
 * reads the supplied view from inside getCollisionShape. Never request or wait for a chunk. */
public final class LoadedInteractionView implements BlockView {
    private final ServerWorld world;
    private int chunkX;
    private int chunkZ;
    private boolean lookedUp;
    private WorldChunk chunk;
    private final boolean trackMissing;
    private boolean incomplete;

    private LoadedInteractionView(ServerWorld world, boolean trackMissing) {
        this.world = world;
        this.trackMissing = trackMissing;
    }

    public static BlockView of(BlockView view) {
        if (!(view instanceof ServerWorld world)) return view;
        return world.getServer().isOnThread() ? new LoadedInteractionView(world, false) : EmptyBlockView.INSTANCE;
    }

    /** Server-thread mutation decisions must distinguish unavailable data from real air. */
    static LoadedInteractionView tracking(ServerWorld world) { return new LoadedInteractionView(world, true); }
    boolean incomplete() { return incomplete; }
    boolean ready(int x, int z) { return chunk(x, z) != null; }

    private WorldChunk chunk(BlockPos pos) {
        return chunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private WorldChunk chunk(int x, int z) {
        if (!lookedUp || x != chunkX || z != chunkZ) {
            chunk = world.getChunkManager().getWorldChunk(x, z);
            chunkX = x;
            chunkZ = z;
            lookedUp = true;
            if (chunk == null && trackMissing) incomplete = true;
        }
        return chunk;
    }

    @Override public BlockState getBlockState(BlockPos pos) {
        WorldChunk ready = chunk(pos);
        return ready == null ? Blocks.AIR.getDefaultState() : ready.getBlockState(pos);
    }

    @Override public FluidState getFluidState(BlockPos pos) {
        WorldChunk ready = chunk(pos);
        return ready == null ? Fluids.EMPTY.getDefaultState() : ready.getFluidState(pos);
    }

    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        WorldChunk ready = chunk(pos);
        return ready == null ? null : ready.getBlockEntity(pos, WorldChunk.CreationType.CHECK);
    }

    @Override public int getBottomY() { return world.getBottomY(); }
    @Override public int getHeight() { return world.getHeight(); }
}
