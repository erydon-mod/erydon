package com.oliver.erydon.block;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapeUnionTest {
    @Test void preservesOrderedCollisionBoxesForSlicedAndRotatedProfiles() {
        assertTrue(ShapeUnion.of(List.of()).isEmpty());
        for (int steps : new int[]{1, 7, 32, 39}) {
            for (boolean rotated : new boolean[]{false, true}) {
                var slices = new ArrayList<VoxelShape>();
                var reference = VoxelShapes.empty();
                for (int i = -2; i < steps + 2; i++) {
                    double low = i / 32.0, high = (i + 1) / 32.0;
                    double bottom = 0.25 + low * 0.5;
                    var slice = rotated
                            ? VoxelShapes.cuboid(0, bottom, 1 - high, 1, bottom + 0.225, 1 - low)
                            : VoxelShapes.cuboid(low, bottom, 0, high, bottom + 0.225, 1);
                    slices.add(slice);
                    reference = VoxelShapes.union(reference, slice);
                }
                var result = ShapeUnion.of(slices);
                assertEquals(reference.getBoundingBoxes(), result.getBoundingBoxes());
                assertFalse(VoxelShapes.matchesAnywhere(reference, result, BooleanBiFunction.NOT_SAME));
            }
        }
    }
}
