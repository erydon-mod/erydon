package com.oliver.erydon.block;

import net.minecraft.block.enums.StairShape;

/** North-facing shallow stair dimensions in sixteenths of a block, shared by mesh and voxels. */
public final class ShallowStairProfile {
    private ShallowStairProfile() { }

    /** Distance uphill. At a corner the two planes meet on the diagonal. */
    public static int run(StairShape shape, int x, int z) {
        int forward = 16 - z;
        return switch (shape) {
            case STRAIGHT -> forward;
            case INNER_LEFT -> Math.max(forward, 16 - x);
            case INNER_RIGHT -> Math.max(forward, x);
            case OUTER_LEFT -> Math.min(forward, 16 - x);
            case OUTER_RIGHT -> Math.min(forward, x);
        };
    }

    /** Sample within a tread, away from the riser at 8. */
    public static int tread(boolean upper, int run) {
        return (upper ? 8 : 0) + (run < 8 ? 4 : 8);
    }

    /** The uphill end of each section meets an 8/16 slab. The next section starts at that height. */
    public static float underside(boolean upper, int run) {
        return (upper ? 0 : -8) + run * 0.5F;
    }
}
