package com.oliver.erydon.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;

import java.util.Arrays;

import static com.oliver.erydon.block.AlcoveBlock.*;

/** Replays the shape operations Minecraft uses when the crosshair hits a block. */
final class AlcoveOutlineRegressionChecks {
    private static final String TIMINGS = "erydon.alcove_test.outline_timings";
    private static volatile long consumed;

    private AlcoveOutlineRegressionChecks() { }

    static void run() {
        if (!Boolean.getBoolean(TIMINGS)) return;
        measure("plain", Blocks.STONE.getDefaultState());
        for (GeometryProfile profile : GeometryProfile.values()) {
            var block = new AlcoveBlock(AbstractBlock.Settings.create(), 3, profile);
            measure(profile.name(), block.getDefaultState().with(FACING, Direction.SOUTH));
            // Print one ordered geometry/outline fingerprint for all the states with distinct shapes.
            var fingerprint = new Fingerprint();
            for (AlcovePart part : AlcovePart.values()) {
                for (AlcoveSpan span : AlcoveSpan.values()) {
                    for (Direction facing : Direction.Type.HORIZONTAL) {
                        VoxelShape outline = outline(block.getDefaultState().with(PART, part).with(SPAN, span).with(FACING, facing));
                        outline.forEachEdge(fingerprint);
                        for (var box : outline.getBoundingBoxes()) {
                            fingerprint.consume(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                        }
                    }
                }
            }
            System.out.printf("ALCOVE_SHAPE %s entries=%d hash=%016x%n", profile, fingerprint.count, fingerprint.hash);
        }
    }

    private static void measure(String style, BlockState state) {
        VoxelShape shape = outline(state);
        var fingerprint = new Fingerprint();
        long start = System.nanoTime();
        shape.forEachEdge(fingerprint);
        long firstEdgeNanos = System.nanoTime() - start;
        var from = new Vec3d(.5, .94, 2.0);
        var to = new Vec3d(.5, .94, -.5);
        for (int i = 0; i < 24; i++) {
            shape.forEachEdge(fingerprint);
            shape.raycast(from, to, BlockPos.ORIGIN);
        }
        long[] edgeTimes = new long[31];
        long[] rayTimes = new long[31];
        for (int i = 0; i < edgeTimes.length; i++) {
            start = System.nanoTime();
            shape.forEachEdge(fingerprint);
            edgeTimes[i] = System.nanoTime() - start;
            start = System.nanoTime();
            for (int ray = 0; ray < 100; ray++) {
                var hit = shape.raycast(from, to, BlockPos.ORIGIN);
                if (hit != null) fingerprint.add(hit.getPos().z);
            }
            rayTimes[i] = (System.nanoTime() - start) / 100;
        }
        consumed = fingerprint.hash;
        Arrays.sort(edgeTimes);
        Arrays.sort(rayTimes);
        System.out.printf(java.util.Locale.ROOT,
                "ALCOVE_AIM %s firstOutlineUs=%.2f medianOutlineUs=%.2f p95OutlineUs=%.2f medianRayUs=%.2f%n",
                style, firstEdgeNanos / 1_000.0, edgeTimes[15] / 1_000.0, edgeTimes[29] / 1_000.0, rayTimes[15] / 1_000.0);
    }

    private static VoxelShape outline(BlockState state) {
        return state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent());
    }

    private static final class Fingerprint implements VoxelShapes.BoxConsumer {
        private int count;
        private long hash = 1;

        @Override public void consume(double x0, double y0, double z0, double x1, double y1, double z1) {
            count++;
            add(x0);
            add(y0);
            add(z0);
            add(x1);
            add(y1);
            add(z1);
        }

        private void add(double coordinate) {
            hash = 31 * hash + Double.doubleToLongBits(coordinate);
        }
    }
}
