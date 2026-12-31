package com.oliver.erydon.block;

import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.List;

/** Join the authored slices before simplifying, so each face is traversed only once. */
final class ShapeUnion {
    private ShapeUnion() {}

    static VoxelShape of(List<VoxelShape> slices) {
        if (slices.isEmpty()) return VoxelShapes.empty();
        return join(slices, 0, slices.size()).simplify();
    }

    private static VoxelShape join(List<VoxelShape> slices, int from, int to) {
        if (to - from == 1) return slices.get(from);
        int mid = (from + to) >>> 1;
        return VoxelShapes.combine(join(slices, from, mid), join(slices, mid, to), BooleanBiFunction.OR);
    }
}
