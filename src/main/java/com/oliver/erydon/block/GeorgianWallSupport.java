package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;

/** Describes the actual walking surface independently of its material and block ID. */
enum GeorgianWallSupport {
    OTHER, INVERTED, STEEP, SHALLOW_LOWER, SHALLOW_UPPER;

    static GeorgianWallSupport of(BlockState state) {
        var block = state.getBlock();
        if (block instanceof ShallowStairsBlockBase stairs) {
            return stairs.isTopHalf() ? SHALLOW_UPPER : SHALLOW_LOWER;
        }
        if (block instanceof ShallowSlopeBlock slope) {
            return solid(state.get(ShallowSlopeBlock.HALF),
                    slope.variant() == ShallowSlopeBlock.Variant.UPPER ? SHALLOW_UPPER : SHALLOW_LOWER);
        }
        if (block instanceof StairsBlock || block instanceof SlopeBlock) {
            return solid(state.get(Properties.BLOCK_HALF), STEEP);
        }
        // A glazed roof is a thin inclined sheet. Both poses of its 45-degree pane still rise.
        if (block instanceof GlazingSlopeBlock) return STEEP;
        if (block instanceof GlazingShallowSlopeBlock glazing) {
            return glazing.variant() == GlazingShallowSlopeBlock.Variant.UPPER ? SHALLOW_UPPER : SHALLOW_LOWER;
        }
        return OTHER;
    }

    static GeorgianWallSupport solid(BlockHalf half, GeorgianWallSupport upright) {
        return half == BlockHalf.BOTTOM ? upright : INVERTED;
    }

    // The wall cell sits one block above its support: the lower wedge carries the upper rail section.
    GeorgianWallSlopeResolver.Part shallowPart() {
        return switch (this) {
            case SHALLOW_LOWER -> GeorgianWallSlopeResolver.Part.UPPER;
            case SHALLOW_UPPER -> GeorgianWallSlopeResolver.Part.LOWER;
            default -> GeorgianWallSlopeResolver.Part.NONE;
        };
    }

    boolean shallow() {
        return this == SHALLOW_LOWER || this == SHALLOW_UPPER;
    }

    static StairShape turn(BlockState state) {
        var block = state.getBlock();
        if (block instanceof SlopeBlock) return StairShape.valueOf(state.get(SlopeBlock.SHAPE).name());
        if (block instanceof ShallowSlopeBlock) return StairShape.valueOf(state.get(ShallowSlopeBlock.SHAPE).name());
        if (block instanceof GlazingSlopeBlock) return StairShape.valueOf(state.get(GlazingSlopeBlock.SHAPE).name());
        if (block instanceof GlazingShallowSlopeBlock) return StairShape.valueOf(state.get(GlazingShallowSlopeBlock.SHAPE).name());
        return state.get(Properties.STAIR_SHAPE);
    }

    static boolean follows(BlockState state, Direction uphill) {
        return GeorgianWallSlopeResolver.isAlignedShallowStair(turn(state), uphillFacing(state), uphill);
    }

    static Direction uphillFacing(BlockState state) {
        Direction facing = state.get(Properties.HORIZONTAL_FACING);
        // Solid ramp blocks name the low edge. Stairs and framed glazing name the high edge.
        if (state.getBlock() instanceof SlopeBlock || state.getBlock() instanceof ShallowSlopeBlock) {
            return facing.getOpposite();
        }
        return facing;
    }
}
