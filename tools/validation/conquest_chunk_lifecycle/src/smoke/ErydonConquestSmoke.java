package smoke;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.block.CorniceAssembly;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.block.CorniceBlock;
import com.oliver.erydon.block.CoverBlock;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Test-only server entrypoint. The remote chunks have no player, spawn or forced tickets. */
public final class ErydonConquestSmoke {
    private static final BlockPos BASE = new BlockPos(17935, 165, 18063);
    private static final BlockPos CARRIER = BASE.north(7).down(16);
    private static final ThreadLocal<Phase> ACTIVE = new ThreadLocal<>();
    private record Phase(ServerChunkManager manager, ChunkPos requested, String name) {}
    private static final class GuardControl extends RuntimeException {}

    public static void observe(ServerChunkManager manager, int x, int z, ChunkStatus status, boolean create) {
        Phase phase = ACTIVE.get();
        if (phase == null || phase.manager != manager || status != ChunkStatus.FULL || manager.getWorldChunk(x, z) != null) return;
        boolean familyRequested = StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                frame.getClassName().startsWith("com.oliver.erydon.") || frame.getClassName().startsWith("com.oliver.daedalon.")
                        || frame.getMethodName().contains("erydon$") || frame.getMethodName().contains("daedalon$")));
        if (familyRequested) {
            if (phase.name.equals("negative-control")) throw new GuardControl();
            throw new AssertionError("Family requested unavailable FULL chunk " + x + "," + z + " (create=" + create
                    + ") during " + phase.name + ", outer target " + phase.requested);
        }
        if (phase.name.equals("negative-control")) throw new AssertionError("Expected fixture's family caller to be recognised");
    }

    private static void guarded(ServerWorld world, ChunkPos intended, String name, Runnable action) {
        ACTIVE.set(new Phase(world.getChunkManager(), intended, name));
        try { action.run(); } finally { ACTIVE.remove(); }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1800)
    public void saveUnloadReload(TestContext test) {
        var world = test.getWorld();
        var manager = world.getChunkManager();
        for (var entry : Map.of("fabricloader", "0.17.3", "conquest", "1.7.0", "lithium", "0.11.4", "daedalon", "1.0.9").entrySet()) {
            String version = FabricLoader.getInstance().getModContainer(entry.getKey()).orElseThrow().getMetadata().getVersion().getFriendlyString();
            test.assertTrue(version.equals(entry.getValue()), "Expected " + entry + ", loaded " + version);
        }
        test.assertTrue(Arrays.stream(AbstractBlock.AbstractBlockState.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("leaves_getCollisionShape")), "Conquest collision hook did not apply");
        var near = new ChunkPos(BASE);
        var east = new ChunkPos(near.x + 1, near.z);
        var south = new ChunkPos(near.x, near.z + 1);
        checkGuard(test, near);

        var first = manager.getChunk(near.x, near.z, ChunkStatus.FULL, true);
        manager.getChunk(east.x, east.z, ChunkStatus.FULL, true);
        var placed = states();
        placed.forEach((pos, state) -> test.assertTrue(world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE),
                "Could not place " + state + " at " + pos));
        world.setBlockState(CARRIER.east(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        world.setBlockState(CARRIER.up(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        BlockState cornice = block("erydon:glacium_cornice_modern").with(CorniceBlock.FACING, Direction.EAST)
                .with(CorniceBlock.SHAPE, CorniceBlock.CorniceShape.STRAIGHT);
        BlockState cover = block("erydon:cover_white").with(CoverBlock.ATTACH, Direction.UP)
                .with(CoverBlock.SIZE, CoverBlock.CoverSize.SMALL);
        test.assertTrue(CorniceAssembly.add(world, CARRIER, cornice) && CorniceAssembly.add(world, CARRIER, cover),
                "Normal placement did not create the two paid parts");
        verifyCarrier(test, cornice, cover);

        Set<ChunkPos> unloaded = new HashSet<>(), restored = new HashSet<>();
        var targets = Set.of(near, east);
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            if (level == world && targets.contains(chunk.getPos())) {
                unloaded.add(chunk.getPos());
                System.out.println("[ERYDON CONQUEST] CHUNK_UNLOAD " + chunk.getPos());
            }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (level == world && unloaded.contains(chunk.getPos())) {
                restored.add(chunk.getPos());
                System.out.println("[ERYDON CONQUEST] CHUNK_LOAD " + chunk.getPos());
            }
        });
        guarded(world, near, "save", () -> world.save(null, true, false));
        boolean[] savedPendingTick = {false};
        test.runAtEveryTick(() -> {
            if (!unloaded.containsAll(targets)) return;
            guarded(world, near, "reload-owner", () -> test.assertTrue(
                    manager.getChunk(near.x, near.z, ChunkStatus.FULL, true) != first, "Expected a fresh chunk object"));
            test.assertTrue(manager.getWorldChunk(east.x, east.z) == null, "Eastern support was already published");
            var carrierState = world.getBlockState(CARRIER);
            var carrier = (CorniceAssemblyBlock) carrierState.getBlock();
            if (!savedPendingTick[0]) {
                guarded(world, near, "unavailable-carrier-support", () -> {
                    // A normal ticking chunk has dequeued the current tick before calling the handler.
                    world.getBlockTickScheduler().clearNextTicks(new BlockBox(CARRIER));
                    test.assertFalse(world.getBlockTickScheduler().isQueued(CARRIER, carrier), "Could not isolate the carrier retry");
                    carrier.scheduledTick(carrierState, world, CARRIER, world.random);
                    verifyCarrier(test, cornice, cover);
                    test.assertTrue(world.getBlockTickScheduler().isQueued(CARRIER, carrier), "No vanilla retry was queued");
                    world.save(null, true, false);
                });
                savedPendingTick[0] = true;
                unloaded.remove(near);
                System.out.println("[ERYDON CONQUEST] Saved native retry and both paid parts while east support was unavailable");
                return;
            }
            test.assertTrue(world.getBlockTickScheduler().isQueued(CARRIER, carrier), "Saved block tick did not survive a second disk reload");
            guarded(world, east, "reload-side", () -> manager.getChunk(east.x, east.z, ChunkStatus.FULL, true));
            guarded(world, near, "restored-carrier-support", () -> {
                carrier.scheduledTick(carrierState, world, CARRIER, world.random);
                verifyCarrier(test, cornice, cover);
            });
            test.assertTrue(restored.containsAll(targets), "Expected both chunk-load callbacks to return");
            placed.forEach((pos, state) -> test.assertTrue(manager.getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    .getBlockState(pos) == state, "Restored state differs at " + pos));
            test.assertTrue(manager.getWorldChunk(south.x, south.z) == null, "Southern neighbour must start absent");
            guarded(world, near, "interaction", () -> checkInteractions(test, placed));
            test.assertTrue(manager.getWorldChunk(south.x, south.z) == null, "Interaction loaded the southern neighbour");
            System.out.println("[ERYDON CONQUEST] PASS saved, unloaded and restored both chunks with protected neighbour");
            test.complete();
        });
    }

    private static void verifyCarrier(TestContext test, BlockState cornice, BlockState cover) {
        var world = test.getWorld();
        test.assertTrue(world.getBlockState(CARRIER).getBlock() instanceof CorniceAssemblyBlock, "Carrier was removed");
        var contents = CorniceAssembly.contents(world, CARRIER);
        test.assertTrue(contents.cornices().equals(java.util.List.of(cornice)) && contents.cover() == cover,
                "Carrier lost or changed a paid part");
    }

    private static void checkGuard(TestContext test, ChunkPos near) {
        var world = test.getWorld();
        var manager = world.getChunkManager();
        for (var probe : java.util.List.of(near, new ChunkPos(near.x + 200, near.z + 200))) {
            test.assertTrue(manager.getWorldChunk(probe.x, probe.z) == null, "Negative control must start absent");
            for (boolean create : new boolean[]{false, true}) {
                try {
                    guarded(world, near, "negative-control", () -> erydon$fixtureFullRequest(manager, probe, create));
                    throw new AssertionError("Absent FULL request bypassed the guard");
                } catch (GuardControl expected) {
                    test.assertTrue(manager.getWorldChunk(probe.x, probe.z) == null, "Negative control created a chunk");
                }
            }
        }
        System.out.println("[ERYDON CONQUEST] Rejected four unavailable FULL controls: owner and neighbour, create=false and true");
    }

    // Reproduce a family mixin frame under the same predicate as a woven production method.
    private static void erydon$fixtureFullRequest(ServerChunkManager manager, ChunkPos chunk, boolean create) {
        manager.getChunk(chunk.x, chunk.z, ChunkStatus.FULL, create);
    }

    private static Map<BlockPos, BlockState> states() {
        var placed = new LinkedHashMap<BlockPos, BlockState>();
        placed.put(BASE, block("erydon:aganite_alcove_georgian").with(AlcoveBlock.PART, AlcoveBlock.AlcovePart.SINGLE)
                .with(AlcoveBlock.SPAN, AlcoveBlock.AlcoveSpan.SINGLE).with(AlcoveBlock.FACING, Direction.SOUTH));
        placed.put(BASE.down(8), block("erydon:aganite_stairs_spiral_large").with(StairsSpiralLargeBlock.FACING, Direction.WEST)
                .with(StairsSpiralLargeBlock.PART, StairsSpiralLargeBlock.Part.B).with(StairsSpiralLargeBlock.CAP, true));
        placed.put(BASE.north(5), block("erydon:aganite_wall_georgian").with(Properties.EAST_WALL_SHAPE, net.minecraft.block.enums.WallShape.LOW));
        placed.put(BASE.north(5).east(), block("erydon:aganite_wall_georgian").with(Properties.WEST_WALL_SHAPE, net.minecraft.block.enums.WallShape.LOW));
        placed.put(BASE.west(5), block("erydon:aganite_light_wall"));
        placed.put(BASE.west(5).north(3), block("daedalon:aganite_hedra"));
        placed.put(BASE.west(7).north(7), Blocks.OAK_LEAVES.getDefaultState().with(Properties.PERSISTENT, true));
        return placed;
    }

    private static BlockState block(String id) {
        return Registries.BLOCK.getOrEmpty(new Identifier(id)).orElseThrow(() -> new AssertionError("Missing stock block " + id)).getDefaultState();
    }

    private static void checkInteractions(TestContext test, Map<BlockPos, BlockState> states) {
        var world = test.getWorld();
        var marker = new MarkerEntity(EntityType.MARKER, world);
        var owner = BASE.down(8);
        Vec3d center = Vec3d.of(owner);
        var pick = world.raycast(new RaycastContext(center.add(-.5, .5, -.5), center.add(-.5, 1.5, -.5),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        test.assertTrue(pick.getType() == HitResult.Type.BLOCK && pick.getBlockPos().equals(owner), "Remote spiral pick missed");
        // The single's projecting band occupies [13.39936,8,0]..[16.5,8.5,17] in model pixels.
        // The triple-corner crest belongs to a joined, left-hand alcove and is absent on this state.
        var outerBand = new Box(1.008, .51, 1.02, 1.012, .52, 1.03).offset(BASE);
        var upperOpening = new Box(1.002, 1.075, 1.02, 1.004, 1.08, 1.03).offset(BASE);
        var single = world.getBlockState(BASE).getCollisionShape(world, BASE).offset(BASE.getX(), BASE.getY(), BASE.getZ());
        test.assertTrue(single.getBoundingBoxes().stream().anyMatch(outerBand::intersects), "Single alcove lacks its authored band");
        test.assertFalse(single.getBoundingBoxes().stream().anyMatch(upperOpening::intersects), "Single alcove blocks its upper opening");
        test.assertTrue(world.getBlockCollisions(marker, outerBand).iterator().hasNext(), "Minecraft missed the projecting single-alcove band");
        test.assertFalse(world.getBlockCollisions(marker, upperOpening).iterator().hasNext(), "Minecraft blocked the single alcove's upper opening");
        // Lithium 0.11.4 routes World.isSpaceEmpty through its own chunk-aware movement sweeper.
        test.assertFalse(world.isSpaceEmpty(null, outerBand), "Lithium missed the projecting single-alcove band");
        test.assertTrue(world.isSpaceEmpty(null, upperOpening), "Lithium blocked the single alcove's upper opening");
        var wall = BASE.north(5);
        test.assertTrue(!states.get(wall).getOutlineShape(world, wall).isEmpty(), "Cross-border railing resolved empty");
    }
}
