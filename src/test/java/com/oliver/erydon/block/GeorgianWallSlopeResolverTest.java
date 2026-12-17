package com.oliver.erydon.block;

import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.block.enums.WallShape;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeorgianWallSlopeResolverTest {
    @Test
    void erydonShallowStairsMapToTheAlternatingTwentySevenDegreeParts() {
        assertEquals(GeorgianWallSlopeResolver.Part.UPPER, GeorgianWallSupport.SHALLOW_LOWER.shallowPart());
        assertEquals(GeorgianWallSlopeResolver.Part.LOWER, GeorgianWallSupport.SHALLOW_UPPER.shallowPart());
        assertEquals(GeorgianWallSlopeResolver.Part.NONE, GeorgianWallSupport.STEEP.shallowPart());
    }

    @Test
    void erydonShallowStairsMustFaceAlongTheIncline() {
        assertTrue(GeorgianWallSlopeResolver.isAlignedShallowStair(
                StairShape.STRAIGHT,
                Direction.EAST,
                Direction.EAST
        ));
        assertFalse(GeorgianWallSlopeResolver.isAlignedShallowStair(
                StairShape.STRAIGHT,
                Direction.NORTH,
                Direction.EAST
        ));
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (StairShape shape : StairShape.values()) {
                for (Direction uphill : Direction.Type.HORIZONTAL) {
                    boolean aligned = facing == uphill
                            || (shape == StairShape.INNER_LEFT || shape == StairShape.OUTER_LEFT)
                            && facing.rotateYCounterclockwise() == uphill
                            || (shape == StairShape.INNER_RIGHT || shape == StairShape.OUTER_RIGHT)
                            && facing.rotateYClockwise() == uphill;
                    assertEquals(aligned, GeorgianWallSlopeResolver.isAlignedShallowStair(shape, facing, uphill));
                }
            }
        }
    }

    @Test
    void solidWedgesPreserveTheirPitchAndOnlyUprightSurfacesEstablishAFlight() {
        for (var pitch : List.of(GeorgianWallSupport.STEEP, GeorgianWallSupport.SHALLOW_LOWER,
                GeorgianWallSupport.SHALLOW_UPPER)) {
            assertEquals(pitch, GeorgianWallSupport.solid(BlockHalf.BOTTOM, pitch));
            assertEquals(GeorgianWallSupport.INVERTED, GeorgianWallSupport.solid(BlockHalf.TOP, pitch));
        }
    }

    @Test
    void onlyFourAndEightLayerSupportsUseTheShallowWallModels() {
        assertEquals(
                GeorgianWallSlopeResolver.Part.UPPER,
                GeorgianWallSlopeResolver.partForLayer(4, false)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForLayer(4, true)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.partForLayer(8, false)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.partForLayer(8, true)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForLayer(3, false)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForLayer(5, false)
        );
    }

    @Test
    void multifaceLayersCountOnlyWhenTheyFormABottomHorizontalSlab() {
        assertEquals(GeorgianWallSlopeResolver.Part.UPPER,
                GeorgianWallSlopeResolver.partForMultifaceLayer(4, false, false, false, false, false, true));
        assertEquals(GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.partForMultifaceLayer(8, false, false, false, false, false, true));

        for (int layers : new int[]{1, 3, 5, 7}) {
            assertEquals(GeorgianWallSlopeResolver.Part.NONE,
                    GeorgianWallSlopeResolver.partForMultifaceLayer(layers, false, false, false, false, false, true));
        }
        for (int extraFace = 0; extraFace < 5; extraFace++) {
            boolean[] faces = new boolean[5];
            faces[extraFace] = true;
            assertEquals(GeorgianWallSlopeResolver.Part.NONE,
                    GeorgianWallSlopeResolver.partForMultifaceLayer(4, faces[0], faces[1], faces[2],
                            faces[3], faces[4], true));
            assertEquals(GeorgianWallSlopeResolver.Part.NONE,
                    GeorgianWallSlopeResolver.partForMultifaceLayer(8, faces[0], faces[1], faces[2],
                            faces[3], faces[4], true));
        }
        assertEquals(GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForMultifaceLayer(4, false, false, false, false, true, false));
        assertEquals(GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForMultifaceLayer(8, false, false, false, false, false, false));
    }

    @Test
    void lowerSlabsRemainSupportedAndUpperSlabsRemainRejected() {
        assertEquals(
                GeorgianWallSlopeResolver.Part.UPPER,
                GeorgianWallSlopeResolver.partForSlab(SlabType.BOTTOM)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.partForSlab(SlabType.DOUBLE)
        );
        assertEquals(
                GeorgianWallSlopeResolver.Part.NONE,
                GeorgianWallSlopeResolver.partForSlab(SlabType.TOP)
        );
    }

    @Test
    void columnEndsRespectDiagonalRunsAndTheSlopeAtBothEnds() {
        for (Direction facing : Direction.Type.HORIZONTAL) {
            int ahead = GeorgianWallJunction.bit(facing);
            int behind = GeorgianWallJunction.bit(facing.getOpposite());
            int right = GeorgianWallJunction.bit(facing.rotateYClockwise());
            int diagonal = GeorgianWallJunction.diagonalBit(facing);
            var crossing = GeorgianWallJunction.withColumnEnds(diagonal, ahead | right | behind);
            assertEquals(behind, crossing.columns());
            assertEquals(diagonal | behind, crossing.rails());
            var columns = GeorgianWallJunction.withColumnEnds(0, ahead | behind);
            for (var profile : List.of(GeorgianWallSlopeResolver.Profile.STEEP_45,
                    GeorgianWallSlopeResolver.Profile.SHALLOW_27)) {
                var lower = GeorgianWallSlopeResolver.Part.LOWER;
                var upper = profile == GeorgianWallSlopeResolver.Profile.STEEP_45
                        ? lower : GeorgianWallSlopeResolver.Part.UPPER;
                var low = new GeorgianWallSlopeResolver.Mode(lower, facing, profile,
                        GeorgianWallSlopeResolver.Variant.ONRAMP);
                var high = new GeorgianWallSlopeResolver.Mode(upper, facing, profile,
                        GeorgianWallSlopeResolver.Variant.OFFRAMP);
                for (boolean pier : List.of(false, true)) {
                    assertEquals(behind, columns.forSlope(low, pier).columns());
                    assertEquals(ahead, columns.forSlope(high, pier).columns());
                    var turned = GeorgianWallJunction.withColumnEnds(behind, right).forSlope(low, pier);
                    assertEquals(right, turned.columns());
                    assertEquals(behind | right, turned.rails());
                }
            }
        }
    }

    @Test
    void shallowTransitionsSelectOnlyTheModelsThatExist() {
        assertEquals(
                GeorgianWallSlopeResolver.Variant.ONRAMP,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        true,
                        false
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.OFFRAMP,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.UPPER,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        false,
                        true
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.REGULAR,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        false,
                        true
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.REGULAR,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.UPPER,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        true,
                        false
                )
        );
    }

    @Test
    void steepLowerPiecesSupportBothTransitions() {
        assertEquals(
                GeorgianWallSlopeResolver.Variant.ONRAMP,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        true,
                        false
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.OFFRAMP,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        false,
                        true
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.REGULAR,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        false,
                        false
                )
        );
    }

    @Test
    void steepOnrampIsAnchoredOnTheLowerFlatGroundBlock() {
        assertEquals(
                GeorgianWallSlopeResolver.Variant.ONRAMP,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        false,
                        false,
                        true
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Variant.REGULAR,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        false,
                        false,
                        false
                )
        );
    }

    @Test
    void cornerEndpointsBecomeTransitionsButMidRunBranchesStayRegular() {
        assertTrue(GeorgianWallSlopeResolver.isLowCornerBoundary(true, true, false));
        assertTrue(GeorgianWallSlopeResolver.isHighCornerBoundary(true, false, true));
        assertFalse(GeorgianWallSlopeResolver.isLowCornerBoundary(true, true, true));
        assertFalse(GeorgianWallSlopeResolver.isHighCornerBoundary(true, true, true));
        assertFalse(GeorgianWallSlopeResolver.isLowCornerBoundary(false, true, false));
        assertFalse(GeorgianWallSlopeResolver.isHighCornerBoundary(false, false, true));
    }

    @Test
    void openShallowEndsUseTransitionCapsWithoutAFlatContinuation() {
        assertTrue(GeorgianWallSlopeResolver.isLowShallowTermination(
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                false
        ));
        assertTrue(GeorgianWallSlopeResolver.isHighShallowTermination(
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                false,
                true
        ));
        assertFalse(GeorgianWallSlopeResolver.isLowShallowTermination(
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                true
        ));
        assertFalse(GeorgianWallSlopeResolver.isHighShallowTermination(
                GeorgianWallSlopeResolver.Profile.STEEP_45,
                false,
                true
        ));
    }

    @Test
    void reportsOnlyFlatConnectionsPerpendicularToTheIncline() {
        assertEquals(
                List.of(Direction.EAST),
                GeorgianWallSlopeResolver.flatCornerDirections(
                        Direction.NORTH,
                        WallShape.LOW,
                        WallShape.LOW,
                        WallShape.NONE,
                        WallShape.NONE
                )
        );
        assertEquals(
                List.of(Direction.NORTH),
                GeorgianWallSlopeResolver.flatCornerDirections(
                        Direction.EAST,
                        WallShape.LOW,
                        WallShape.LOW,
                        WallShape.NONE,
                        WallShape.NONE
                )
        );
    }

    @Test
    void aSinglePieceWithoutACombinedModelStaysRegular() {
        assertEquals(
                GeorgianWallSlopeResolver.Variant.REGULAR,
                GeorgianWallSlopeResolver.transitionVariant(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        true,
                        true
                )
        );
    }

    @Test
    void shallowRunFinishesOnUpperBeforeTheFlatBoundary() {
        assertTrue(GeorgianWallSlopeResolver.isShallowFlatContinuation(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                false
        ));
        assertFalse(GeorgianWallSlopeResolver.isShallowFlatContinuation(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                true
        ));
        assertFalse(GeorgianWallSlopeResolver.isShallowFlatContinuation(
                GeorgianWallSlopeResolver.Part.UPPER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                false
        ));
    }

    @Test
    void upperShallowStairEndpointRemainsPierFree() {
        assertTrue(GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                false,
                true
        ));
        assertFalse(GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                false,
                false
        ));
        assertFalse(GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(
                GeorgianWallSlopeResolver.Part.LOWER,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                true,
                true,
                true
        ));
    }

    @Test
    void rejectsUnsupportedProfileAndTransitionCombinations() {
        assertEquals(
                GeorgianWallSlopeResolver.Mode.NONE,
                GeorgianWallSlopeResolver.modeForSlope(
                        GeorgianWallSlopeResolver.Part.UPPER,
                        Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.STEEP_45,
                        GeorgianWallSlopeResolver.Variant.REGULAR
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Mode.NONE,
                GeorgianWallSlopeResolver.modeForSlope(
                        GeorgianWallSlopeResolver.Part.UPPER,
                        Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        GeorgianWallSlopeResolver.Variant.ONRAMP
                )
        );
        assertEquals(
                GeorgianWallSlopeResolver.Mode.NONE,
                GeorgianWallSlopeResolver.modeForSlope(
                        GeorgianWallSlopeResolver.Part.LOWER,
                        Direction.NORTH,
                        GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                        GeorgianWallSlopeResolver.Variant.OFFRAMP
                )
        );
    }

    @Test
    void validModesRemainSlopeModels() {
        GeorgianWallSlopeResolver.Mode shallow = GeorgianWallSlopeResolver.modeForSlope(
                GeorgianWallSlopeResolver.Part.UPPER,
                Direction.WEST,
                GeorgianWallSlopeResolver.Profile.SHALLOW_27,
                GeorgianWallSlopeResolver.Variant.OFFRAMP
        );
        GeorgianWallSlopeResolver.Mode steep = GeorgianWallSlopeResolver.modeForSlope(
                GeorgianWallSlopeResolver.Part.LOWER,
                Direction.EAST,
                GeorgianWallSlopeResolver.Profile.STEEP_45,
                GeorgianWallSlopeResolver.Variant.ONRAMP
        );

        assertTrue(shallow.isSlope());
        assertEquals(GeorgianWallSlopeResolver.Variant.OFFRAMP, shallow.variant());
        assertTrue(steep.isSlope());
        assertEquals(GeorgianWallSlopeResolver.Variant.ONRAMP, steep.variant());
    }

    @Test
    void sameHeightNeighbourAlongAShallowFlightOnlyCountsWhenTheRailLevelsOut() {
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            int ahead = GeorgianWallJunction.bit(uphill);
            int behind = GeorgianWallJunction.bit(uphill.getOpposite());
            for (var part : List.of(GeorgianWallSlopeResolver.Part.UPPER, GeorgianWallSlopeResolver.Part.LOWER)) {
                boolean low = part == GeorgianWallSlopeResolver.Part.LOWER;
                var level = low ? GeorgianWallSlopeResolver.Variant.ONRAMP : GeorgianWallSlopeResolver.Variant.OFFRAMP;
                var regular = GeorgianWallSlopeResolver.Variant.REGULAR;
                var pitch = GeorgianWallSlopeResolver.Profile.SHALLOW_27;
                assertEquals(0, GeorgianWallJunction.levelArms(ahead | behind,
                        GeorgianWallSlopeResolver.modeForSlope(part, uphill, pitch, regular), true));
                assertEquals(low ? behind : ahead, GeorgianWallJunction.levelArms(ahead | behind,
                        GeorgianWallSlopeResolver.modeForSlope(part, uphill, pitch, level), true));
            }
        }
    }
}
