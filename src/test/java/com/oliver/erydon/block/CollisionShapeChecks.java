package com.oliver.erydon.block;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** Compare the resolved movement shape with the original physical geometry. */
public final class CollisionShapeChecks {
    private CollisionShapeChecks() { }

    public static void check(VoxelShape original, VoxelShape collision) {
        if (original.getBoundingBoxes().size() <= 50) {
            // FerriteCore can intern a geometrically identical VoxelShape during cache initialization.
            // ERYDON itself must still return the original simple shape without any approximation.
            if (original != collision && (!FabricLoader.getInstance().isModLoaded("ferritecore")
                    || CollisionShapeBudget.limit(original) != original
                    || !original.getBoundingBoxes().equals(collision.getBoundingBoxes())
                    || VoxelShapes.matchesAnywhere(original, collision, BooleanBiFunction.NOT_SAME))) {
                throw new AssertionError("Simple collision lost its shared shape or changed geometry");
            }
            return;
        }
        if (collision.getBoundingBoxes().size() > 50 || collision.isEmpty()
                || !collision.getBoundingBox().equals(original.getBoundingBox())
                || VoxelShapes.matchesAnywhere(original, collision, BooleanBiFunction.ONLY_FIRST)) {
            throw new AssertionError("Collision exceeded 50 boxes, changed bounds or lost solid geometry");
        }
    }
}
