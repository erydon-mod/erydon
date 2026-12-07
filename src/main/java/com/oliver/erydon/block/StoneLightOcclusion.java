package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Full stone boundaries for the light grid. Partial boundaries still use the light engine's
 * usual rules. The mask is based on the placed geometry, independent of water and visual culling.
 */
public final class StoneLightOcclusion {
    static final int ALL_FACES = (1 << 6) - 1;
    private static final int DOWN = bit(Direction.DOWN);
    private static final int UP = bit(Direction.UP);
    private static final int NORTH = bit(Direction.NORTH);
    private static final int SOUTH = bit(Direction.SOUTH);
    private static final int WEST = bit(Direction.WEST);
    // Registered once per block, never once per saved state or light sample.
    private static final Map<Block, Geometry> STONE_GEOMETRY = new IdentityHashMap<>();

    private StoneLightOcclusion() {
    }

    public static void register(String path, Block block) {
        Geometry geometry = geometry(path, block);
        if (geometry != null) STONE_GEOMETRY.put(block, geometry);
    }

    private static Geometry geometry(String path, Block block) {
        // These two shapes share classes with translucent Diaphanes variants.
        if (block instanceof SlabBlock) return path.contains("_diaphanes_") ? null : Geometry.SLAB;
        if (block instanceof LayerBlock) return path.contains("_diaphanes_") ? null : Geometry.LAYER;
        if (block instanceof LayerVerticalBlock) return Geometry.VERTICAL_LAYER;
        if (block instanceof LayerMultifaceBlock) return Geometry.MULTIFACE;
        if (block instanceof HorizontalSliceBlock || block instanceof VerticalSliceBlock || block instanceof PostBlock) {
            return Geometry.SLICE_OR_POST;
        }
        if (block instanceof CeilingBlock || block instanceof ShallowStairsTopBlock) return Geometry.TOP_PLANE;
        if (block instanceof ShallowStairsBottomBlock) return Geometry.BOTTOM_PLANE;
        if (block instanceof AlcoveBlock) return Geometry.ALCOVE;
        if (block instanceof EktabronBlock) return Geometry.EKTABRON;
        if (block instanceof SlopeBlock) return Geometry.SLOPE;
        if (block instanceof ShallowSlopeBlock) return Geometry.SHALLOW_SLOPE;
        if (block instanceof SlopeSteepBlock) return Geometry.STEEP_SLOPE;
        if (block instanceof SlopeVerticalBlock) return Geometry.VERTICAL_SLOPE;
        if (block instanceof SlopeVerticalShallowBroadBlock) return Geometry.VERTICAL_SHALLOW_BROAD;
        if (block instanceof SlopeVerticalShallowNarrowBlock) return Geometry.VERTICAL_SHALLOW_NARROW;
        if (block instanceof SlopeVerticalLayerBlock) return Geometry.VERTICAL_WEDGES;
        return null;
    }

    public static int blockedFaces(BlockState state) {
        if (state.isAir()) return 0;
        Geometry geometry = STONE_GEOMETRY.get(state.getBlock());
        if (geometry == null) return 0;
        return switch (geometry) {
            case SLAB -> switch (state.get(SlabBlock.TYPE)) {
                case BOTTOM -> DOWN;
                case TOP -> UP;
                case DOUBLE -> ALL_FACES;
            };
            case LAYER -> state.get(LayerBlock.LAYERS) == 8 ? ALL_FACES : state.get(LayerBlock.TOP) ? UP : DOWN;
            case VERTICAL_LAYER -> state.get(LayerVerticalBlock.LAYERS) == 8 ? ALL_FACES
                    : bit(state.get(LayerVerticalBlock.FACING));
            case MULTIFACE -> LayerMultifaceBlock.lightBlockedFaces(state);
            case SLICE_OR_POST -> state.get(Properties.LAYERS) == 8 ? ALL_FACES : 0;
            // Coffered panels and shallow stair treads cover the horizontal footprint.
            case TOP_PLANE -> UP;
            case BOTTOM_PLANE -> DOWN;
            case ALCOVE -> bit(state.get(AlcoveBlock.FACING).getOpposite());
            case EKTABRON -> EktabronShapes.lightBlockedFaces(state.get(EktabronBlock.PART), state.get(EktabronBlock.SECTION));
            case SLOPE -> standardSlope(state);
            case SHALLOW_SLOPE -> shallowSlope(state, (ShallowSlopeBlock) state.getBlock());
            case STEEP_SLOPE -> steepSlope(state, (SlopeSteepBlock) state.getBlock());
            case VERTICAL_SLOPE -> verticalSlopeFaces(state.get(SlopeVerticalBlock.FACING), NORTH | WEST);
            case VERTICAL_SHALLOW_BROAD -> verticalShallowBroad(state);
            case VERTICAL_SHALLOW_NARROW -> verticalSlopeFaces(state.get(SlopeVerticalShallowNarrowBlock.FACING), WEST);
            case VERTICAL_WEDGES -> verticalWedges(state);
        };
    }

    private static int standardSlope(BlockState state) {
        Direction facing = state.get(SlopeBlock.FACING);
        BlockHalf half = state.get(SlopeBlock.HALF);
        var shape = state.get(SlopeBlock.SHAPE);
        int nativeFaces = switch (shape) {
            case STRAIGHT -> DOWN | WEST;
            case INNER_LEFT, INNER_RIGHT -> DOWN | WEST | SOUTH;
            case OUTER_LEFT, OUTER_RIGHT -> DOWN;
        };
        return rotateSlopeFaces(nativeFaces, half, SlopeOrientation.standard(facing, half, shape));
    }

    private static int shallowSlope(BlockState state, ShallowSlopeBlock block) {
        Direction facing = state.get(ShallowSlopeBlock.FACING);
        BlockHalf half = state.get(ShallowSlopeBlock.HALF);
        var shape = state.get(ShallowSlopeBlock.SHAPE);
        int nativeFaces = DOWN;
        if (block.variant() == ShallowSlopeBlock.Variant.UPPER) {
            nativeFaces |= switch (shape) {
                case STRAIGHT -> WEST;
                case INNER_LEFT, INNER_RIGHT -> WEST | SOUTH;
                case OUTER_LEFT, OUTER_RIGHT -> 0;
            };
        }
        return rotateSlopeFaces(nativeFaces, half, SlopeOrientation.shallow(facing, half, shape));
    }

    private static int steepSlope(BlockState state, SlopeSteepBlock block) {
        Direction facing = state.get(SlopeSteepBlock.FACING);
        BlockHalf half = state.get(SlopeSteepBlock.HALF);
        var shape = state.get(SlopeSteepBlock.SHAPE);
        // The lower steep form has a partial footprint. Its full-height risers still seal a join.
        int nativeFaces = block.variant() == SlopeSteepBlock.Variant.UPPER ? DOWN : 0;
        nativeFaces |= switch (shape) {
            case STRAIGHT -> WEST;
            case INNER_LEFT, INNER_RIGHT -> WEST | SOUTH;
            case OUTER_LEFT, OUTER_RIGHT -> 0;
        };
        return rotateSlopeFaces(nativeFaces, half, SlopeOrientation.steep(facing, half, shape));
    }

    private static int verticalShallowBroad(BlockState state) {
        int northOrSouth = state.get(SlopeVerticalShallowBroadBlock.HAND) == SlopeVerticalShallowBroadBlock.Handedness.LEFT
                ? SOUTH : NORTH;
        return verticalSlopeFaces(state.get(SlopeVerticalShallowBroadBlock.FACING), northOrSouth | WEST);
    }

    private static int verticalWedges(BlockState state) {
        int first = state.get(SlopeVerticalLayerBlock.FIRST_LAYERS);
        int second = state.get(SlopeVerticalLayerBlock.SECOND_LAYERS);
        if (first == 8 && second == 8) return ALL_FACES;
        int mask = first > 0 && second > 0 ? DOWN : 0;
        Direction corner = state.get(SlopeVerticalLayerBlock.DIAGONAL).first();
        if (first == 8) mask |= bit(corner) | bit(corner.rotateYCounterclockwise());
        if (second == 8) {
            Direction opposite = corner.getOpposite();
            mask |= bit(opposite) | bit(opposite.rotateYCounterclockwise());
        }
        return mask;
    }

    public static boolean canOcclude(BlockState state) {
        return blockedFaces(state) != 0;
    }

    public static boolean blocksFace(BlockState state, Direction face) {
        return (blockedFaces(state) & bit(face)) != 0;
    }

    public static boolean blocksPassage(BlockState from, BlockState to, Direction travel) {
        return blocksFace(from, travel) || blocksFace(to, travel.getOpposite());
    }

    private static int verticalSlopeFaces(Direction facing, int nativeFaces) {
        return rotateSlopeFaces(nativeFaces, BlockHalf.BOTTOM, switch (facing) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        });
    }

    private static int rotateSlopeFaces(int nativeFaces, BlockHalf half, int yaw) {
        int result = (nativeFaces & DOWN) == 0 ? 0 : half == BlockHalf.TOP ? UP : DOWN;
        int turns = Math.floorMod(yaw / 90, 4);
        if ((nativeFaces & WEST) != 0) result |= bit(rotateY(Direction.WEST, turns));
        if ((nativeFaces & SOUTH) != 0) {
            result |= bit(rotateY(half == BlockHalf.TOP ? Direction.NORTH : Direction.SOUTH, turns));
        }
        if ((nativeFaces & NORTH) != 0) {
            result |= bit(rotateY(half == BlockHalf.TOP ? Direction.SOUTH : Direction.NORTH, turns));
        }
        return result;
    }

    private static Direction rotateY(Direction face, int turns) {
        return switch (turns) {
            case 1 -> face.rotateYClockwise();
            case 2 -> face.getOpposite();
            case 3 -> face.rotateYCounterclockwise();
            default -> face;
        };
    }

    static int bit(Direction direction) {
        return 1 << direction.ordinal();
    }

    private enum Geometry {
        SLAB, LAYER, VERTICAL_LAYER, MULTIFACE, SLICE_OR_POST, TOP_PLANE, BOTTOM_PLANE, ALCOVE, EKTABRON,
        SLOPE, SHALLOW_SLOPE, STEEP_SLOPE, VERTICAL_SLOPE, VERTICAL_SHALLOW_BROAD, VERTICAL_SHALLOW_NARROW,
        VERTICAL_WEDGES
    }
}
