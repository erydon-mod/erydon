package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import java.lang.reflect.Proxy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Exercises the actual block-state lighting and shape calls made by lighting workers. */
public final class WallLightShapeSafetyLaunchChecks {
    private WallLightShapeSafetyLaunchChecks() { }

    static void run(LightBlock light, Block[] layers) {
        BlockView forbiddenReads = (BlockView) Proxy.newProxyInstance(
                BlockView.class.getClassLoader(), new Class<?>[]{BlockView.class},
                (proxy, method, args) -> { throw new AssertionError("Lighting read the world: " + method.getName()); });
        BlockPos owner = new BlockPos(15, 6, 15);
        int mounted = 0, absent = 0, workers = 0;
        for (BlockState state : light.getStateManager().getStates()) {
            require(state.getOpacity(forbiddenReads, owner) == 0, "Fixture gained light-blocking opacity");
            require(state.isTransparent(forbiddenReads, owner), "Fixture lost transparent light propagation");
            // The Modern body, brackets, frame and lit properties share the same support query.
            if (!(light instanceof WallLightBlock) && state != light.getDefaultState().with(LightBlock.FACING, state.get(LightBlock.FACING)))
                continue;
            BlockPos supportPos = owner.offset(state.get(LightBlock.FACING));
            for (Block layer : layers) for (Direction facing : Direction.Type.HORIZONTAL)
                for (int depth = 1; depth <= 8; depth++) {
                    var world = CorniceAssemblyLaunchChecks.world();
                    world.states.put(supportPos, WallLightPlacementLaunchChecks.singleFace(layer, facing, depth));
                    WallLightMount expected = WallLightMount.forLayer(state.get(LightBlock.FACING), facing, depth);
                    require(WallLightSupport.offset(world, owner, state) == expected,
                            "Loaded support lost its measured layer mount");
                    mounted++;
                    world.unloadedChunks.add(ChunkPos.toLong(supportPos));
                    int reads = world.reads;
                    require(WallLightSupport.offset(world, owner, state) == WallLightMount.NONE,
                            "Unavailable support must use the ordinary shape without loading a chunk");
                    require(world.reads == reads, "Shape queried an unavailable full chunk");
                    absent++;
                }

            // This is an actual ServerWorld, with a manager that rejects load
            // requests and world reads that reject background access. Exercise
            // the same dynamic BlockState calls seen in the Starlight hang.
            var world = CorniceAssemblyLaunchChecks.world();
            world.states.put(supportPos, layers[0].getDefaultState()
                    .with(LayerVerticalBlock.FACING, Direction.NORTH).with(LayerVerticalBlock.LAYERS, 1));
            try {
                CompletableFuture.runAsync(() -> {
                    require(WallLightSupport.offset(world, owner, state) == WallLightMount.NONE,
                            "Lighting worker resolved a server-owned neighbour");
                    require(!state.getOutlineShape(world, owner).isEmpty(), "Worker lost the ordinary outline");
                    require(!state.getCollisionShape(world, owner, ShapeContext.absent()).isEmpty(),
                            "Worker lost the ordinary collision shape");
                    require(!state.getCullingShape(world, owner).isEmpty(), "Worker lost the ordinary culling shape");
                    require(state.getOpacity(world, owner) == 0 && state.isTransparent(world, owner),
                            "Worker lighting queries depend on neighbouring geometry");
                }).get(5, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError("Worker shape query blocked or accessed server chunks", failure);
            }
            require(world.reads == 0, "Worker shape query read server-owned state");
            workers++;
        }
        System.out.println("ERYDON_WALL_LIGHT_ASYNC_SHAPES_OK light=" + light + " mounted=" + mounted
                + " unavailable=" + absent + " workers=" + workers
                + " blockingChunkLoads=0 opacity=0 transparent=true");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
