package com.oliver.erydon.block;

import net.minecraft.block.enums.StairShape;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;

import static org.junit.jupiter.api.Assertions.*;

class ShallowStairShapesTest {
    @Test
    void eachSectionMeetsTheNextSectionAtBothFlightJoins() {
        for (boolean upper : new boolean[]{false, true}) {
            double start = upper ? 0 : -8;
            double end = start + 8;
            VoxelShape volume = ShallowStairShapes.get(upper, Direction.NORTH, StairShape.STRAIGHT);
            assertEquals(start, ShallowStairProfile.underside(upper, 0));
            assertEquals(end, ShallowStairProfile.underside(upper, 16));
            assertEquals(8, ShallowStairProfile.tread(upper, 16) - end);
            assertEquals(end, ShallowStairProfile.underside(!upper, 0) + (upper ? 16 : 0));
            for (int x = 0; x < 16; x++) {
                assertEquals(start, hit(volume, x + .5, 15.99, false));
                assertEquals(end, hit(volume, x + .5, .01, false));
            }
        }
    }

    @Test
    void allTreadsAreExactAndTheUndersideRoundsToTheNearestSixteenth() {
        // Check 1,024 columns per orientation independently of the renderer's
        // north-facing profile and the voxel grid's inverse rotations.
        for (boolean upper : new boolean[]{false, true}) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                for (StairShape shape : StairShape.values()) {
                    VoxelShape volume = ShallowStairShapes.get(upper, facing, shape);
                    for (double x = .25; x < 16; x += .5) {
                        for (double z = .25; z < 16; z += .5) {
                            double ahead = uphill(facing, x, z);
                            double left = uphill(facing.rotateYCounterclockwise(), x, z);
                            double distance = switch (shape) {
                                case STRAIGHT -> ahead;
                                case INNER_LEFT -> Math.max(ahead, left);
                                case INNER_RIGHT -> Math.max(ahead, 16 - left);
                                case OUTER_LEFT -> Math.min(ahead, left);
                                case OUTER_RIGHT -> Math.min(ahead, 16 - left);
                            };
                            double top = (upper ? 8 : 0) + (distance < 8 ? 4 : 8);
                            double bottom = (upper ? 0 : -8) + distance / 2;
                            assertEquals(top, hit(volume, x, z, true), 1e-8);
                            assertEquals(bottom, hit(volume, x, z, false), .5);
                        }
                    }
                }
            }
        }
    }

    @Test
    void equivalentCornersShareTheirVolumeAndCachedRaycastBoxes() {
        var volumes = Collections.newSetFromMap(new IdentityHashMap<VoxelShape, Boolean>());
        for (boolean upper : new boolean[]{false, true}) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                for (StairShape shape : StairShape.values()) {
                    VoxelShape volume = ShallowStairShapes.get(upper, facing, shape);
                    assertSame(volume, ShallowStairShapes.get(upper, facing, shape));
                    assertSame(volume.getBoundingBoxes(), volume.getBoundingBoxes());
                    volumes.add(volume);
                }
            }
        }
        assertEquals(24, volumes.size());
    }

    private static double uphill(Direction facing, double x, double z) {
        return 8 + facing.getOffsetX() * (x - 8) + facing.getOffsetZ() * (z - 8);
    }

    private static double hit(VoxelShape volume, double x, double z, boolean fromAbove) {
        var above = new Vec3d(x / 16, 2, z / 16);
        var below = new Vec3d(x / 16, -1, z / 16);
        var result = volume.raycast(fromAbove ? above : below, fromAbove ? below : above, BlockPos.ORIGIN);
        assertNotNull(result);
        return 16 * result.getPos().y;
    }
}
