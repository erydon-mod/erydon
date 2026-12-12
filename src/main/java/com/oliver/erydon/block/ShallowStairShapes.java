package com.oliver.erydon.block;

import net.minecraft.block.enums.StairShape;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;

/** Shared collision and selection for the two fixed stair sections. */
final class ShallowStairShapes {
    // Round the sloped underside to the nearest sixteenth, including both exact
    // endpoints. Split the middle band at 8 to preserve the full-height riser.
    private static final double[] BANDS = {0, 1/16d, 3/16d, 5/16d, 7/16d, .5, 9/16d, 11/16d, 13/16d, 15/16d, 1};
    private static final int[] SAMPLES = {0, 2, 4, 6, 8, 8, 10, 12, 14, 16};
    private static final double[] FULL = {0, 1};

    private ShallowStairShapes() { }

    private static final class Shared {
        private static final VoxelShape[] TABLE = buildTable();
    }

    static VoxelShape get(boolean upper, Direction facing, StairShape shape) {
        return Shared.TABLE[StairShapeSlots.index(upper, facing.getHorizontal(), shape.ordinal())];
    }

    private static VoxelShape[] buildTable() {
        var table = new VoxelShape[StairShapeSlots.COUNT];
        for (boolean upper : new boolean[]{false, true}) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                int slot = facing.getHorizontal();
                for (StairShape shape : StairShape.values()) {
                    if (shape == StairShape.INNER_RIGHT || shape == StairShape.OUTER_RIGHT) continue;
                    VoxelShape volume = create(upper, facing, shape);
                    table[StairShapeSlots.index(upper, slot, shape.ordinal())] = volume;
                    // North + west and west + north are the same corner.
                    if (shape != StairShape.STRAIGHT) {
                        int other = facing.rotateYCounterclockwise().getHorizontal();
                        StairShape right = shape == StairShape.INNER_LEFT ? StairShape.INNER_RIGHT : StairShape.OUTER_RIGHT;
                        table[StairShapeSlots.index(upper, other, right.ordinal())] = volume;
                    }
                }
            }
        }
        return table;
    }

    static VoxelShape create(boolean upper, Direction facing, StairShape shape) {
        boolean straight = shape == StairShape.STRAIGHT;
        double[] xs = straight && facing.getAxis() == Direction.Axis.Z ? FULL : BANDS;
        double[] zs = straight && facing.getAxis() == Direction.Axis.X ? FULL : BANDS;
        double[] ys = new double[11];
        for (int i = 0; i <= 8; i++) ys[i] = ShallowStairProfile.underside(upper, i * 2) / 16d;
        ys[9] = ShallowStairProfile.tread(upper, 4) / 16d;
        ys[10] = ShallowStairProfile.tread(upper, 12) / 16d;

        // Fill the compact grid directly. Straight sections have one cell across
        // their width. No intermediate cuboid unions or rotated voxel copies.
        var cells = new BitSetVoxelSet(xs.length - 1, ys.length - 1, zs.length - 1);
        for (int x = 0; x < xs.length - 1; x++) {
            for (int z = 0; z < zs.length - 1; z++) {
                int slope = run(facing, shape, SAMPLES[x], SAMPLES[z]);
                int tread = run(facing, shape, xs[x] < .5 ? 4 : 12, zs[z] < .5 ? 4 : 12);
                for (int y = slope / 2; y < (tread < 8 ? 9 : 10); y++) cells.set(x, y, z);
            }
        }
        return AlcoveVoxelShapes.fromGrid(cells, xs, ys, zs);
    }

    private static int run(Direction facing, StairShape shape, int x, int z) {
        return switch (facing) {
            case NORTH -> ShallowStairProfile.run(shape, x, z);
            case EAST -> ShallowStairProfile.run(shape, z, 16 - x);
            case SOUTH -> ShallowStairProfile.run(shape, 16 - x, 16 - z);
            case WEST -> ShallowStairProfile.run(shape, 16 - z, x);
            default -> throw new IllegalArgumentException("Non-horizontal stair facing");
        };
    }
}
