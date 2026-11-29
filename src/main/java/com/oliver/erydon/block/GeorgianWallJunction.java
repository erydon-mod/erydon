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
        return levelArms(railConnections(world, pos), mode, hasPier(state, mode));
    }

    /** Inclines use their existing UP bit to distinguish the ordinary post from a joint pier. */
    public static boolean hasPier(BlockState state, GeorgianWallSlopeResolver.Mode mode) {
        return mode.isSlope() && !state.get(DiagonalWallBlock.UP);
    }

    // An old save can have a starting-pier marker one flat cell beyond the actual joint.
    // Inspect the rail route so this also works on the first recalc, in either visit order.
    static boolean besideSlopeJoint(BlockView world, BlockPos pos, int rails) {
        for (Direction side : Direction.Type.HORIZONTAL) {
            if ((rails & bit(side)) != 0 && hasLevelArm(world, pos.offset(side), bit(side.getOpposite()))) return true;
            if ((rails & diagonalBit(side)) != 0 && hasLevelArm(world,
                    pos.offset(side).offset(side.rotateYClockwise()), diagonalBit(side.getOpposite()))) return true;
        }
        return false;
    }

    private static boolean hasLevelArm(BlockView world, BlockPos pos, int arm) {
        BlockState state = GeorgianWallSlopeResolver.loadedState(world, pos);
        var mode = GeorgianWallSlopeResolver.resolve(world, state, pos);
        return mode.isSlope() && (levelArms(railConnections(world, pos), mode, true) & arm) != 0;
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

        return levelArms(arms, mode, hasPier(state, mode));
    }

    static int levelArms(int arms, GeorgianWallSlopeResolver.Mode mode, boolean pier) {
        if (mode.isJunction()) {
            for (Direction outward : Direction.Type.HORIZONTAL) {
                if (mode.flight(outward).isSlope()) arms &= ~bit(outward);
            }
            return arms;
        }
        int uphill = bit(mode.uphill());
        int downhill = bit(mode.uphill().getOpposite());
        // Ordinary straight runs keep their full authored models and handoffs.
        if (!pier && (arms & ~(uphill | downhill)) == 0) return 0;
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
