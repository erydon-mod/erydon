package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

/** The plane underneath the square foot of a slope joint. Heights are relative to the wall cell. */
public record GeorgianWallPierFooting(float rise, float highEdge, Direction uphill, StairShape turn) {
    public static final GeorgianWallPierFooting FLAT = new GeorgianWallPierFooting(0, 0, Direction.NORTH, StairShape.STRAIGHT);
    private static final GeorgianWallPierFooting SLAB = new GeorgianWallPierFooting(0, -.5F, Direction.NORTH, StairShape.STRAIGHT);
    private static final GeorgianWallPierFooting[][][] INCLINES = inclines();

    private static GeorgianWallPierFooting[][][] inclines() {
        StairShape[] turns = StairShape.values();
        var values = new GeorgianWallPierFooting[3][4][turns.length];
        for (int grade = 0; grade < 3; grade++) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                for (StairShape turn : turns) {
                    values[grade][facing.getHorizontal()][turn.ordinal()] =
                            new GeorgianWallPierFooting(grade == 0 ? 1 : .5F, grade == 2 ? -.5F : 0, facing, turn);
                }
            }
        }
        return values;
    }

    public static GeorgianWallPierFooting at(BlockView world, BlockPos pos, GeorgianWallSlopeResolver.Mode mode) {
        BlockState state = GeorgianWallSlopeResolver.loadedState(world, pos.down());
        var support = GeorgianWallSupport.of(state);
        if (support == GeorgianWallSupport.OTHER || support == GeorgianWallSupport.INVERTED) {
            boolean half = state.getBlock() instanceof SlabBlock ? state.get(Properties.SLAB_TYPE) == SlabType.BOTTOM
                    : mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27
                    && mode.part() == GeorgianWallSlopeResolver.Part.UPPER;
            return half ? SLAB : FLAT;
        }
        var turn = GeorgianWallSupport.turn(state);
        // A framed inner fold uses the lower of the two meeting sheets.
        if (state.getBlock() instanceof GlazingSlopeBlock || state.getBlock() instanceof GlazingShallowSlopeBlock) {
            turn = switch (turn) {
                case INNER_LEFT -> StairShape.OUTER_LEFT;
                case INNER_RIGHT -> StairShape.OUTER_RIGHT;
                case OUTER_LEFT -> StairShape.INNER_LEFT;
                case OUTER_RIGHT -> StairShape.INNER_RIGHT;
                default -> turn;
            };
        }
        int grade = support == GeorgianWallSupport.STEEP ? 0 : support == GeorgianWallSupport.SHALLOW_LOWER ? 2 : 1;
        return INCLINES[grade][GeorgianWallSupport.uphillFacing(state).getHorizontal()][turn.ordinal()];
    }

    public float height(float x, float z) {
        float distance = downhillDistance(uphill, x, z);
        if (turn != StairShape.STRAIGHT) {
            boolean left = turn == StairShape.INNER_LEFT || turn == StairShape.OUTER_LEFT;
            Direction other = left ? uphill.rotateYCounterclockwise() : uphill.rotateYClockwise();
            float adjacent = downhillDistance(other, x, z);
            distance = turn == StairShape.INNER_LEFT || turn == StairShape.INNER_RIGHT
                    ? Math.min(distance, adjacent) : Math.max(distance, adjacent);
        }
        return highEdge - rise * distance;
    }

    private static float downhillDistance(Direction uphill, float x, float z) {
        return switch (uphill) {
            case NORTH -> z;
            case EAST -> 1 - x;
            case SOUTH -> 1 - z;
            case WEST -> x;
            default -> throw new IllegalArgumentException("A Georgian wall footing needs a horizontal facing");
        };
    }
}
