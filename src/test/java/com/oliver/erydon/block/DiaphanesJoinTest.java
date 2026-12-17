package com.oliver.erydon.block;

import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiaphanesJoinTest {
    @Test void allSlabAndLayerJoinsAgreeWithOccupiedFaceCells() {
        for (Direction side : Direction.values()) {
            for (Direction anchor : Direction.values()) for (int depth = 1; depth <= 8; depth++) {
                long source = footprint(side, anchor, depth);
                for (Direction other : Direction.values()) for (int thickness = 1; thickness <= 8; thickness++) {
                    long neighbor = footprint(side.getOpposite(), other, thickness);
                    boolean covered = source != 0 && (source & ~neighbor) == 0;
                    assertEquals(covered, DiaphanesBlock.Join.covered(anchor, depth, other, thickness, side),
                            anchor + "/" + depth + " facing " + side + " against " + other + "/" + thickness);
                }
            }
        }
    }

    // Rasterize the boundary in world axes, one bit per eighth-block square.
    private static long footprint(Direction side, Direction anchor, int depth) {
        long cells = 0;
        int edge = side.getDirection() == Direction.AxisDirection.POSITIVE ? 7 : 0;
        for (int i = 0; i < 64; i++) {
            int x = side.getAxis() == Direction.Axis.X ? edge : i % 8;
            int y = side.getAxis() == Direction.Axis.Y ? edge : i / 8;
            int z = switch (side.getAxis()) {
                case X -> i % 8;
                case Y -> i / 8;
                case Z -> edge;
            };
            int distance = switch (anchor) {
                case NORTH -> z;
                case SOUTH -> 7 - z;
                case WEST -> x;
                case EAST -> 7 - x;
                case DOWN -> y;
                case UP -> 7 - y;
            };
            if (distance < depth) cells |= 1L << i;
        }
        return cells;
    }
}
