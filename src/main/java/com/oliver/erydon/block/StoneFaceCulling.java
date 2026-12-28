package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;

/** Only these solid, single-cuboid models exactly match their cached collision shapes. */
final class StoneFaceCulling {
    private static final boolean ENABLED = Boolean.parseBoolean(
            System.getProperty("erydon.perf.stoneFaceCulling", "true"));

    private StoneFaceCulling() {}

    static boolean hidden(BlockState state, BlockState neighbor, Direction side) {
        // Exact types exclude glass variants and other subclasses with different geometry.
        if (!ENABLED || !supported(neighbor.getBlock().getClass()) || !supported(state.getBlock().getClass())) {
            return false;
        }
        return covered(state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN),
                neighbor.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN), side);
    }

    private static boolean supported(Class<?> type) {
        return type == LayerBlock.class || type == LayerVerticalBlock.class
                || type == VerticalSliceBlock.class || type == HorizontalSliceBlock.class
                || type == PostBlock.class;
    }

    // All coordinates are exact multiples of 1/16. Compare the two in-plane intervals
    // directly instead of allocating two face shapes per neighbor during a chunk build.
    static boolean covered(VoxelShape from, VoxelShape to, Direction side) {
        Axis normal = side.getAxis();
        if (side.getDirection() == Direction.AxisDirection.POSITIVE) {
            if (from.getMax(normal) != 1 || to.getMin(normal) != 0) return false;
        } else if (from.getMin(normal) != 0 || to.getMax(normal) != 1) {
            return false;
        }
        return (normal == Axis.X || contains(to, from, Axis.X))
                && (normal == Axis.Y || contains(to, from, Axis.Y))
                && (normal == Axis.Z || contains(to, from, Axis.Z));
    }

    private static boolean contains(VoxelShape outer, VoxelShape inner, Axis axis) {
        return outer.getMin(axis) <= inner.getMin(axis) && outer.getMax(axis) >= inner.getMax(axis);
    }
}
