package com.oliver.erydon.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.item.AutomaticItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.HashMap;

import static net.minecraft.block.StairsBlock.*;

/** Placement, neighbour updates and physical transforms of lower shallow stairs. */
final class LowerShallowStairLaunchChecks {
    private static final BlockPos ORIGIN = BlockPos.ORIGIN;

    static void run() throws Exception {
        var lower = new ShallowStairsBottomBlock(Blocks.STONE.getDefaultState(), AbstractBlock.Settings.copy(Blocks.STONE));
        var upper = new ShallowStairsTopBlock(Blocks.STONE.getDefaultState(), AbstractBlock.Settings.copy(Blocks.STONE));
        var world = DoubleColumnRepairLaunchProbe.allocate(GlazingShallowSlopeLaunchChecks.TestWorld.class);
        world.states = new HashMap<>();
        int placements = checkPlacementAndNeighbourUpdates(lower, upper, world)
                + checkPlacementAndNeighbourUpdates(upper, lower, world);
        int transforms = checkLowerTransforms(lower);
        System.out.println("ERYDON_LOWER_SHALLOW_STAIR_CORNERS_OK: placements=" + placements + " transforms=" + transforms);
    }

    private static int checkPlacementAndNeighbourUpdates(ShallowStairsBlockBase stair, ShallowStairsBlockBase otherSection,
                                                         GlazingShallowSlopeLaunchChecks.TestWorld world) {
        int placements = 0;
        BlockHalf section = stair.getDefaultState().get(HALF);
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (boolean left : new boolean[]{false, true}) {
                Direction turn = left ? facing.rotateYCounterclockwise() : facing.rotateYClockwise();
                for (boolean front : new boolean[]{false, true}) {
                    Direction side = front ? facing : facing.getOpposite();
                    StairShape corner = front ? (left ? StairShape.OUTER_LEFT : StairShape.OUTER_RIGHT)
                            : (left ? StairShape.INNER_LEFT : StairShape.INNER_RIGHT);
                    BlockPos neighbourPos = ORIGIN.offset(side);
                    // A builder tool can leave the stored half out of step with the physical section.
                    BlockState neighbour = stair.getDefaultState().with(FACING, turn).cycle(HALF);
                    world.states.clear();
                    world.states.put(neighbourPos, neighbour);
                    for (Direction clickedFace : Direction.values()) {
                        for (double hitHeight : new double[]{.125, .875}) {
                            for (boolean wet : new boolean[]{false, true}) {
                                world.water = wet;
                                var context = new AutomaticItemPlacementContext(world, ORIGIN, facing, ItemStack.EMPTY, clickedFace) {
                                    @Override public Vec3d getHitPos() { return new Vec3d(.5, hitHeight, .5); }
                                };
                                BlockState placed = stair.getPlacementState(context);
                                require(placed.get(HALF) == section && placed.get(FACING) == facing
                                        && placed.get(SHAPE) == corner && placed.get(WATERLOGGED) == wet,
                                        "Wrong corner on " + clickedFace + " at " + hitHeight + ": " + placed);
                                placements++;
                            }
                        }
                    }

                    BlockState stale = stair.getDefaultState().with(FACING, facing).cycle(HALF).with(WATERLOGGED, true);
                    BlockState updated = update(stale, side, world);
                    require(updated == stale.with(SHAPE, corner), "Neighbour update changed saved properties or missed " + corner);
                    BlockPos continuation = ORIGIN.offset(front ? turn.getOpposite() : turn);
                    world.states.put(continuation, stair.getDefaultState().with(FACING, facing));
                    require(update(updated, side, world) == stale, "Corner cut through a straight continuation");
                    world.states.remove(continuation);
                    world.states.put(neighbourPos, otherSection.getDefaultState().with(FACING, turn).with(HALF, section));
                    require(update(updated, side, world) == stale, "Different physical sections formed a corner");
                    world.states.remove(neighbourPos);
                    require(update(updated, side, world) == stale, "Removing a neighbour left a stale corner");
                    world.states.put(neighbourPos, Blocks.STONE_STAIRS.getDefaultState().with(FACING, turn).with(HALF, section));
                    require(update(stale, side, world) == updated, "Matching vanilla stair stopped connecting");
                }
            }
        }
        return placements;
    }

    private static BlockState update(BlockState state, Direction direction, GlazingShallowSlopeLaunchChecks.TestWorld world) {
        BlockPos neighbour = ORIGIN.offset(direction);
        return state.getStateForNeighborUpdate(direction, world.getBlockState(neighbour), world, ORIGIN, neighbour);
    }

    private static int checkLowerTransforms(ShallowStairsBottomBlock stair) {
        int cases = 0;
        for (StairShape shape : StairShape.values()) {
            int high = switch (shape) { // NW, NE, SW, SE, with the leftmost bit assigned to SE.
                case STRAIGHT -> 0b0011;
                case INNER_LEFT -> 0b0111;
                case INNER_RIGHT -> 0b1011;
                case OUTER_LEFT -> 0b0001;
                case OUTER_RIGHT -> 0b0010;
            };
            int lip = switch (shape) {
                case STRAIGHT -> 0b1100;
                case INNER_LEFT -> 0b1010;
                case INNER_RIGHT -> 0b0101;
                case OUTER_LEFT -> 0b1110;
                case OUTER_RIGHT -> 0b1101;
            };
            BlockState north = stair.getDefaultState().with(FACING, Direction.NORTH).with(SHAPE, shape)
                    .with(HALF, BlockHalf.TOP).with(WATERLOGGED, true);
            for (BlockRotation rotation : BlockRotation.values()) {
                BlockState rotated = north.rotate(rotation);
                require(rotated == north.with(FACING, rotation.rotate(Direction.NORTH)), "Rotation changed more than facing");
                for (BlockMirror mirror : BlockMirror.values()) {
                    BlockState state = rotated.mirror(mirror);
                    require(state.get(FACING) == mirror.apply(rotated.get(FACING)) && state.mirror(mirror) == rotated,
                            "Mirror failed to reflect or round-trip " + rotated + " with " + mirror);
                    require(state.get(HALF) == BlockHalf.TOP && state.get(WATERLOGGED), "Mirror changed saved properties");
                    VoxelShape outline = stair.getOutlineShape(state, null, ORIGIN, null);
                    require(outline == stair.getCollisionShape(state, null, ORIGIN, null), "Collision and selection diverged");
                    assertVolume(outline, high, lip, rotation, mirror, state);
                    cases++;
                }
            }
        }
        return cases;
    }

    private static void assertVolume(VoxelShape shape, int high, int lip, BlockRotation rotation, BlockMirror mirror,
                                     BlockState state) {
        for (int cell = 0; cell < 4; cell++) {
            int x = (cell % 2) * 8 - 4;
            int z = (cell / 2) * 8 - 4;
            BlockPos point = new BlockPos(x, 0, z).rotate(rotation);
            double px = .5 + (mirror == BlockMirror.FRONT_BACK ? -point.getX() : point.getX()) / 16.0;
            double pz = .5 + (mirror == BlockMirror.LEFT_RIGHT ? -point.getZ() : point.getZ()) / 16.0;
            var top = shape.raycast(new Vec3d(px, 2, pz), new Vec3d(px, -1, pz), ORIGIN);
            var bottom = shape.raycast(new Vec3d(px, -1, pz), new Vec3d(px, 2, pz), ORIGIN);
            double topY = (high & (1 << cell)) == 0 ? .25 : .5;
            double bottomY = (lip & (1 << cell)) == 0 ? 0 : -.25;
            require(top != null && bottom != null && top.getPos().y == topY && bottom.getPos().y == bottomY,
                    "Wrong lower-stair tread or lip after " + rotation + " " + mirror + " at " + px + "," + pz + ": " + state);
        }
    }

    private static void require(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
