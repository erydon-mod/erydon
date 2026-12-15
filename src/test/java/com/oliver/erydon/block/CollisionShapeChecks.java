package com.oliver.erydon.block;

import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** Compare the resolved movement shape with the original physical geometry. */
public final class CollisionShapeChecks {
    private CollisionShapeChecks() { }

    public static void check(VoxelShape original, VoxelShape collision) {
        if (original.getBoundingBoxes().size() <= 50) {
            if (original != collision) throw new AssertionError("Simple collision lost its shared shape");
            return;
        }
        if (collision.getBoundingBoxes().size() > 50 || collision.isEmpty()
                || !collision.getBoundingBox().equals(original.getBoundingBox())
                || VoxelShapes.matchesAnywhere(original, collision, BooleanBiFunction.ONLY_FIRST)) {
            throw new AssertionError("Collision exceeded 50 boxes, changed bounds or lost solid geometry");
        }
    }
}
