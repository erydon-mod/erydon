package com.oliver.erydon.block;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeorgianWallInteractionShapesTest {
    private static final double EPSILON = 0.000001D;

    @Test
    void throughWallsSkipObliqueLookupsAndNearerConnectionsWinTheirQuadrant() {
        for (int through : new int[]{5, 10}) {
            assertEquals(0, GeorgianWallOblique.candidates(through, 0, false));
            assertEquals(0, GeorgianWallOblique.candidates(through, 0, true));
            assertEquals(0, GeorgianWallOblique.candidates(0, through, false));
        }
        for (var arm : GeorgianWallOblique.values()) {
            int bit = 1 << arm.ordinal();
            int x = arm.dx > 0 ? 2 : 8, z = arm.dz > 0 ? 4 : 1;
            int diagonal = arm.dx > 0 ? (arm.dz > 0 ? 2 : 1) : (arm.dz > 0 ? 4 : 8);
            for (int sides = 0; sides < 16; sides++) {
                for (int corners = 0; corners < 16; corners++) {
                    boolean allowed = (sides & (x | z)) == 0 && (corners & diagonal) == 0;
                    assertEquals(allowed, (GeorgianWallOblique.candidates(sides, corners, true) & bit) != 0);
                }
            }
            var shape = GeorgianWallFlatShapes.get(false, true, 0, 0, bit);
            assertSame(shape, GeorgianWallFlatShapes.get(false, true, 0, 0, bit));
            assertTrue(CollisionShapeBudget.limit(shape).getBoundingBoxes().size() <= 50);
            for (var other : GeorgianWallOblique.values()) {
                boolean turn = arm != other && (arm.dx != -other.dx || arm.dz != -other.dz);
                assertEquals(turn, GeorgianWallOblique.turns(bit | (1 << other.ordinal())));
            }
        }
    }

    @Test
    void columnEndsExtendTheRailCoursesWithoutFillingTheGapBetweenThem() {
        for (Direction facing : Direction.Type.HORIZONTAL) {
            int end = GeorgianWallJunction.bit(facing);
            int flatSide = 1 << (facing.getHorizontal() ^ 2);
            var flat = GeorgianWallFlatShapes.get(false, true, flatSide, 0);
            var joined = GeorgianWallInteractionShapes.withColumnEnds(flat, end);
            assertSame(flat, GeorgianWallInteractionShapes.withColumnEnds(flat, 0));
            assertSame(joined, GeorgianWallInteractionShapes.withColumnEnds(flat, end));
            var mode = mode(GeorgianWallSlopeResolver.Part.UPPER, facing,
                    GeorgianWallSlopeResolver.Profile.SHALLOW_27, GeorgianWallSlopeResolver.Variant.OFFRAMP);
            var slope = GeorgianWallInteractionShapes.shapeFor(mode, end, end, false, GeorgianWallPierFooting.FLAT);
            for (var shape : java.util.List.of(joined, slope)) {
                double x = .5 + facing.getOffsetX() * (12.9 / 16);
                double z = .5 + facing.getOffsetZ() * (12.9 / 16);
                for (double y : new double[]{.75, 13.75, 14.25, 14.75}) {
                    assertTrue(shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x, y / 16, z)));
                }
                assertFalse(shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x, .5, z)));
                // In particular, the shallow handoff must not leave a full landing under a column.
                assertFalse(shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x, -.25, z)));
            }
        }
    }

    @Test
    void everyAuthoredSlopeSelectionHasAUsableShapeInEveryDirection() {
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            for (GeorgianWallSlopeResolver.Part part : new GeorgianWallSlopeResolver.Part[]{
                    GeorgianWallSlopeResolver.Part.LOWER,
                    GeorgianWallSlopeResolver.Part.UPPER
            }) {
                VoxelShape regular = GeorgianWallInteractionShapes.shapeFor(
                        mode(part, uphill, GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                                GeorgianWallSlopeResolver.Variant.REGULAR),
                        0
                );
                assertFalse(regular.isEmpty());
            }

            assertFalse(GeorgianWallInteractionShapes.shapeFor(
                    mode(GeorgianWallSlopeResolver.Part.LOWER, uphill,
                            GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                            GeorgianWallSlopeResolver.Variant.ONRAMP),
                    0
            ).isEmpty());
            assertFalse(GeorgianWallInteractionShapes.shapeFor(
                    mode(GeorgianWallSlopeResolver.Part.UPPER, uphill,
                            GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                            GeorgianWallSlopeResolver.Variant.OFFRAMP),
                    0
            ).isEmpty());

            for (GeorgianWallSlopeResolver.Variant variant : GeorgianWallSlopeResolver.Variant.values()) {
                assertFalse(GeorgianWallInteractionShapes.shapeFor(
                        mode(GeorgianWallSlopeResolver.Part.LOWER, uphill,
                                GeorgianWallSlopeResolver.Profile.STEEP_45, variant),
                        0
                ).isEmpty());
            }
        }
    }

    @Test
    void modelRotationMatchesTheRuntimeNorthEastSouthWestRotation() {
        GeorgianWallSlopeResolver.Mode northMode = mode(
                GeorgianWallSlopeResolver.Part.LOWER,
                Direction.NORTH,
                GeorgianWallSlopeResolver.Profile.STEEP_45,
                GeorgianWallSlopeResolver.Variant.REGULAR
        );
        GeorgianWallSlopeResolver.Mode eastMode = mode(
                GeorgianWallSlopeResolver.Part.LOWER,
                Direction.EAST,
                GeorgianWallSlopeResolver.Profile.STEEP_45,
                GeorgianWallSlopeResolver.Variant.REGULAR
        );
        Box north = GeorgianWallInteractionShapes.shapeFor(northMode, 0).getBoundingBox();
        Box east = GeorgianWallInteractionShapes.shapeFor(eastMode, 0).getBoundingBox();

        assertEquals(1.0D - north.maxZ, east.minX, EPSILON);
        assertEquals(1.0D - north.minZ, east.maxX, EPSILON);
        assertEquals(north.minX, east.minZ, EPSILON);
        assertEquals(north.maxX, east.maxZ, EPSILON);
        assertEquals(north.minY, east.minY, EPSILON);
        assertEquals(north.maxY, east.maxY, EPSILON);
    }

    @Test
    void transitionShapesIncludeTheirOutOfBlockHandoffs() {
        Box shallowOnramp = GeorgianWallInteractionShapes.shapeFor(
                mode(GeorgianWallSlopeResolver.Part.LOWER, Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        GeorgianWallSlopeResolver.Variant.ONRAMP),
                0
        ).getBoundingBox();
        Box shallowOfframp = GeorgianWallInteractionShapes.shapeFor(
                mode(GeorgianWallSlopeResolver.Part.UPPER, Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        GeorgianWallSlopeResolver.Variant.OFFRAMP),
                0
        ).getBoundingBox();
        Box steepOnramp = GeorgianWallInteractionShapes.shapeFor(
                mode(GeorgianWallSlopeResolver.Part.LOWER, Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        GeorgianWallSlopeResolver.Variant.ONRAMP),
                0
        ).getBoundingBox();
        Box steepOfframp = GeorgianWallInteractionShapes.shapeFor(
                mode(GeorgianWallSlopeResolver.Part.LOWER, Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        GeorgianWallSlopeResolver.Variant.OFFRAMP),
                0
        ).getBoundingBox();

        assertTrue(shallowOnramp.maxZ >= 19.25D / 16.0D - EPSILON);
        assertTrue(shallowOfframp.minZ <= -15.82177D / 16.0D + EPSILON);
        assertTrue(steepOnramp.maxZ >= 19.25D / 16.0D - EPSILON);
        assertTrue(steepOfframp.minZ <= -3.25D / 16.0D + EPSILON);
    }

    @Test
    void aFlatCornerArmAddsOnlyItsRequestedWorldSideAndIsCached() {
        GeorgianWallSlopeResolver.Mode mode = mode(
                GeorgianWallSlopeResolver.Part.UPPER,
                Direction.NORTH,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                GeorgianWallSlopeResolver.Variant.REGULAR
        );
        VoxelShape withoutArm = GeorgianWallInteractionShapes.shapeFor(mode, 0);
        int eastArm = GeorgianWallJunction.bit(Direction.EAST);
        VoxelShape withArm = GeorgianWallInteractionShapes.shapeFor(mode, eastArm);

        assertTrue(withoutArm.getBoundingBox().maxX < 1.0D);
        assertEquals(1.0D, withArm.getBoundingBox().maxX, EPSILON);
        assertSame(withArm, GeorgianWallInteractionShapes.shapeFor(mode, eastArm));
    }

    @Test
    void cornerEndsStopAtThePostUnlessTheLevelRunContinues() {
        for (GeorgianWallSlopeResolver.Profile profile : new GeorgianWallSlopeResolver.Profile[]{
                GeorgianWallSlopeResolver.Profile.SHALLOW_27, GeorgianWallSlopeResolver.Profile.STEEP_45}) {
            for (boolean begins : new boolean[]{true, false}) {
                var part = profile == GeorgianWallSlopeResolver.Profile.SHALLOW_27 && !begins
                        ? GeorgianWallSlopeResolver.Part.UPPER : GeorgianWallSlopeResolver.Part.LOWER;
                var mode = mode(part, Direction.NORTH, profile, begins
                        ? GeorgianWallSlopeResolver.Variant.ONRAMP : GeorgianWallSlopeResolver.Variant.OFFRAMP);
                int east = GeorgianWallJunction.bit(Direction.EAST);
                var corner = GeorgianWallInteractionShapes.shapeFor(mode, east).getBoundingBox();
                if (begins) assertTrue(corner.maxZ < 0.875);
                else assertTrue(corner.minZ > 0.125);
                int through = GeorgianWallJunction.bit(begins ? Direction.SOUTH : Direction.NORTH);
                var tee = GeorgianWallInteractionShapes.shapeFor(mode, east | through);
                double height = 14.75 / 16;
                assertTrue(tee.getBoundingBoxes().stream().anyMatch(box -> box.minY <= height
                        && box.maxY >= height && (begins ? box.maxZ >= 1 : box.minZ <= 0)));
            }
        }
    }

    @Test
    void aSharedPostHasCollisionAtEachActualFlightHeight() {
        for (Direction first : Direction.Type.HORIZONTAL) {
            Direction second = first.rotateYClockwise();
            for (int a = 1; a <= 4; a++) {
                for (int b = 1; b <= 4; b++) {
                    int flights = (a << (3 * first.getHorizontal())) | (b << (3 * second.getHorizontal()));
                    var mode = new GeorgianWallSlopeResolver.Mode(GeorgianWallSlopeResolver.Part.NONE,
                            Direction.NORTH, GeorgianWallSlopeResolver.Profile.NONE,
                            GeorgianWallSlopeResolver.Variant.REGULAR, flights);
                    VoxelShape shape = GeorgianWallInteractionShapes.shapeFor(mode, 0);
                    assertTrue(borderPostAt(shape, first, a));
                    assertTrue(borderPostAt(shape, second, b));
                    assertFalse(borderPostAt(shape, first.getOpposite(), 1));
                    assertFalse(borderPostAt(shape, first.getOpposite(), 2));
                }
            }
        }
    }

    @Test
    void flatRailAperturesCapsPiersAndDiagonalArmsFollowTheMultipartSelection() {
        for (int turn = 0; turn < 4; turn++) {
            int bit = 1 << turn;
            VoxelShape side = GeorgianWallFlatShapes.get(false, false, bit, 0);
            assertFalse(ray(side, turn, -2, 8, 4, 18, 8, 4), "open gap between upright balusters");
            assertTrue(ray(side, turn, -2, 14.75, 4, 18, 14.75, 4), "thin handrail above the old box");
            assertTrue(ray(side, turn, -2, .75, 4, 18, .75, 4), "bottom rail");
            assertTrue(ray(side, turn, -2, 8, 8, 18, 8, 8), "centre baluster");
            VoxelShape diagonal = GeorgianWallFlatShapes.get(false, false, 0, bit);
            assertFalse(ray(diagonal, turn, 7, 8, -1, 17, 8, 9), "diagonal open gap");
            assertTrue(ray(diagonal, turn, 7, 14.75, -1, 17, 14.75, 9), "diagonal handrail");
            VoxelShape joined = GeorgianWallFlatShapes.get(false, true, bit, bit);
            assertTrue(ray(joined, turn, 7, 14.75, -1, 17, 14.75, 9));
            assertTrue(ray(joined, turn, -2, 8, 8, 18, 8, 8));
            VoxelShape pier = GeorgianWallFlatShapes.get(true, false, bit, 0);
            assertTrue(ray(pier, turn, -2, 8, 8, 18, 8, 8), "pier shaft");
            assertFalse(ray(pier, turn, 2.25, 8, -2, 2.25, 8, 18), "air outside the fluted shaft");
            assertSame(pier, GeorgianWallFlatShapes.get(true, false, bit, 0));
        }
    }

    private static boolean ray(VoxelShape shape, int quarter, double x0, double y0, double z0,
                               double x1, double y1, double z1) {
        return shape.raycast(turn(quarter, x0, y0, z0), turn(quarter, x1, y1, z1), BlockPos.ORIGIN) != null;
    }

    private static Vec3d turn(int quarter, double x, double y, double z) {
        for (int i = 0; i < quarter; i++) {
            double next = 16 - z;
            z = x;
            x = next;
        }
        return new Vec3d(x / 16, y / 16, z / 16);
    }


    private static boolean borderPostAt(VoxelShape shape, Direction direction, int grade) {
        double x = 0.5 + 0.47 * direction.getOffsetX();
        double z = 0.5 + 0.47 * direction.getOffsetZ();
        double y = grade == 1 || grade == 3 ? 1.2 : -0.25;
        return shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x, y, z));
    }

    private static GeorgianWallSlopeResolver.Mode mode(
            GeorgianWallSlopeResolver.Part part,
            Direction uphill,
            GeorgianWallSlopeResolver.Profile profile,
            GeorgianWallSlopeResolver.Variant variant) {
        return new GeorgianWallSlopeResolver.Mode(part, uphill, profile, variant);
    }
}
