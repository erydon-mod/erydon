package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ShallowSlopeBlock;
import com.oliver.erydon.block.SlopeBlock;
import com.oliver.erydon.block.SlopeOrientation;
import com.oliver.erydon.block.SlopeSteepBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;

/** Boundary heights of the rendered inclines, independent of their stepped collision shapes. */
final class SlopeLightSurface {
    private SlopeLightSurface() { }

    // x and z are centred half-block units (-1, 0, 1). The two ends of an incline
    // are its thin edge (-1) and full height (+1), even when inverted.
    static boolean reaches(BlockState state, int dy, int x, int z, int end) {
        BlockHalf half = dy < 0 ? BlockHalf.TOP : BlockHalf.BOTTOM;
        int yaw;
        boolean inner, outer;
        boolean steep = false;
        int threshold = 1;
        if (state.getBlock() instanceof SlopeBlock) {
            var shape = state.get(SlopeBlock.SHAPE);
            yaw = SlopeOrientation.standard(state.get(SlopeBlock.FACING), half, shape);
            inner = shape == SlopeBlock.SlopeShape.INNER_LEFT || shape == SlopeBlock.SlopeShape.INNER_RIGHT;
            outer = shape == SlopeBlock.SlopeShape.OUTER_LEFT || shape == SlopeBlock.SlopeShape.OUTER_RIGHT;
        } else if (state.getBlock() instanceof ShallowSlopeBlock block) {
            if ((block.variant() == ShallowSlopeBlock.Variant.UPPER) != (end > 0)) return false;
            var shape = state.get(ShallowSlopeBlock.SHAPE);
            yaw = SlopeOrientation.shallow(state.get(ShallowSlopeBlock.FACING), half, shape);
            inner = shape == ShallowSlopeBlock.SlopeShape.INNER_LEFT || shape == ShallowSlopeBlock.SlopeShape.INNER_RIGHT;
            outer = shape == ShallowSlopeBlock.SlopeShape.OUTER_LEFT || shape == ShallowSlopeBlock.SlopeShape.OUTER_RIGHT;
        } else if (state.getBlock() instanceof SlopeSteepBlock block) {
            steep = true;
            // The upper part has a flat plateau. The lower part stops at the centre.
            if (block.variant() == SlopeSteepBlock.Variant.UPPER && end > 0) threshold = 0;
            if (block.variant() == SlopeSteepBlock.Variant.LOWER && end < 0) threshold = 0;
            var shape = state.get(SlopeSteepBlock.SHAPE);
            yaw = SlopeOrientation.steep(state.get(SlopeSteepBlock.FACING), half, shape);
            inner = shape == SlopeSteepBlock.SlopeShape.INNER_LEFT || shape == SlopeSteepBlock.SlopeShape.INNER_RIGHT;
            outer = shape == SlopeSteepBlock.SlopeShape.OUTER_LEFT || shape == SlopeSteepBlock.SlopeShape.OUTER_RIGHT;
        } else return false;
        if (state.get(Properties.BLOCK_HALF) != half) return false;

        FixedSlopeRotation rotation = FixedSlopeRotation.of(dy < 0 ? 180 : 0, yaw);
        int height = projection(rotation.mapFace(Direction.WEST), x, z);
        if (inner || outer) {
            Direction second = outer && !steep ? Direction.NORTH : Direction.SOUTH;
            int other = projection(rotation.mapFace(second), x, z);
            height = inner ? Math.max(height, other) : Math.min(height, other);
        }
        // The lower steep mesh ends at its centre line. It has no flat extension.
        if (threshold == 0 && end < 0) return height == 0;
        return end * height >= threshold;
    }

    private static int projection(Direction axis, int x, int z) {
        return x * axis.getOffsetX() + z * axis.getOffsetZ();
    }
}
