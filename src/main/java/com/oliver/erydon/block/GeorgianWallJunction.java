package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.enums.WallShape;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

/** Level arms that actually meet the centre of an inclined Georgian wall. */
public final class GeorgianWallJunction {
    private GeorgianWallJunction() {}

    public static int levelArms(BlockView world, BlockPos pos, BlockState state, GeorgianWallSlopeResolver.Mode mode) {
        return levelArms(railConnections(world, pos), mode);
    }

    static int railConnections(BlockView world, BlockPos pos) {
        int rails = 0;
        for (Direction side : Direction.Type.HORIZONTAL) {
            if (GeorgianWallSlopeResolver.isWall(world, pos.offset(side))) rails |= bit(side);
        }
        for (Direction side : Direction.Type.HORIZONTAL) {
            Direction next = side.rotateYClockwise();
            if ((rails & (bit(side) | bit(next))) == 0
                    && GeorgianWallSlopeResolver.isWall(world, pos.offset(side).offset(next))
                    && !GeorgianWallSlopeResolver.turnsThroughLanding(world, pos.offset(side), side.getOpposite(), next)
                    && !GeorgianWallSlopeResolver.turnsThroughLanding(world, pos.offset(next), next.getOpposite(), side)) {
                rails |= diagonalBit(side);
            }
        }
        return rails;
    }

    public static int levelArms(BlockState state, GeorgianWallSlopeResolver.Mode mode) {
        int arms = 0;
        if (state.get(DiagonalWallBlock.NORTH_SHAPE) != WallShape.NONE) arms |= bit(Direction.NORTH);
        if (state.get(DiagonalWallBlock.EAST_SHAPE) != WallShape.NONE) arms |= bit(Direction.EAST);
        if (state.get(DiagonalWallBlock.SOUTH_SHAPE) != WallShape.NONE) arms |= bit(Direction.SOUTH);
        if (state.get(DiagonalWallBlock.WEST_SHAPE) != WallShape.NONE) arms |= bit(Direction.WEST);
        if (state.get(DiagonalWallBlock.NORTH_EAST)) arms |= diagonalBit(Direction.NORTH);
        if (state.get(DiagonalWallBlock.SOUTH_EAST)) arms |= diagonalBit(Direction.EAST);
        if (state.get(DiagonalWallBlock.SOUTH_WEST)) arms |= diagonalBit(Direction.SOUTH);
        if (state.get(DiagonalWallBlock.NORTH_WEST)) arms |= diagonalBit(Direction.WEST);

        return levelArms(arms, mode);
    }

    private static int levelArms(int arms, GeorgianWallSlopeResolver.Mode mode) {
        if (mode.isJunction()) {
            for (Direction outward : Direction.Type.HORIZONTAL) {
                if (mode.flight(outward).isSlope()) arms &= ~bit(outward);
            }
            return arms;
        }
        int uphill = bit(mode.uphill());
        int downhill = bit(mode.uphill().getOpposite());
        // Ordinary straight runs keep their full authored models and handoffs.
        if ((arms & ~(uphill | downhill)) == 0) return 0;
        if (centreRise(mode) != 0) return arms & ~(uphill | downhill);
        if (hasUphillIncline(mode)) arms &= ~uphill;
        if (hasDownhillIncline(mode)) arms &= ~downhill;
        return arms;
    }

    /** Pixel offset of the middle post on a continuous shallow flight. */
    public static int centreRise(GeorgianWallSlopeResolver.Mode mode) {
        if (mode.profile() != GeorgianWallSlopeResolver.Profile.SHALLOW_27
                || mode.variant() != GeorgianWallSlopeResolver.Variant.REGULAR) return 0;
        return mode.part() == GeorgianWallSlopeResolver.Part.LOWER ? 4 : -4;
    }

    public static boolean hasShallowLandingFiller(GeorgianWallSlopeResolver.Mode mode, int arms) {
        return mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27
                && mode.variant() == GeorgianWallSlopeResolver.Variant.OFFRAMP
                && (arms & bit(mode.uphill())) != 0;
    }

    public static boolean hasUphillIncline(GeorgianWallSlopeResolver.Mode mode) {
        return mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27
                ? mode.part() == GeorgianWallSlopeResolver.Part.LOWER
                : mode.variant() != GeorgianWallSlopeResolver.Variant.OFFRAMP;
    }

    public static boolean hasDownhillIncline(GeorgianWallSlopeResolver.Mode mode) {
        return mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27
                ? mode.part() == GeorgianWallSlopeResolver.Part.UPPER
                : mode.variant() != GeorgianWallSlopeResolver.Variant.ONRAMP;
    }

    public static int bit(Direction direction) {
        return 1 << direction.getHorizontal();
    }

    /** The diagonal between this cardinal and its clockwise neighbour. */
    public static int diagonalBit(Direction direction) {
        return bit(direction) << 4;
    }
}
