package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Compares real wall placements on glazed roofs with an identical flight on stair supports. */
final class GeorgianWallGlazingChecks {
    private static final List<String> FINISHES = List.of("tinted", "bronze", "silver", "crystal");

    static int verify(ServerWorld world, DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        int layouts = 0;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (StairShape shape : StairShape.values()) {
                Direction side = switch (shape) {
                    case INNER_LEFT, OUTER_LEFT -> facing.rotateYCounterclockwise();
                    case INNER_RIGHT, OUTER_RIGHT -> facing.rotateYClockwise();
                    case STRAIGHT -> facing;
                };
                List<Direction> routes = side == facing ? List.of(facing) : List.of(facing, side);
                for (Direction uphill : routes) {
                    for (boolean shallow : List.of(false, true)) {
                        for (BlockHalf half : BlockHalf.values()) {
                            BlockPos base = new BlockPos(8 + 12 * (layouts % 20), 12, 1100 + 10 * (layouts / 20));
                            verifyFlight(world, wall, base, facing, uphill, shape, half, shallow, layouts, check);
                            layouts++;
                        }
                    }
                }
            }
        }
        return layouts;
    }

    private static void verifyFlight(ServerWorld world, DiagonalWallBlock wall, BlockPos base, Direction facing,
                                     Direction uphill, StairShape shape, BlockHalf half, boolean shallow,
                                     int index, BiConsumer<Boolean, String> check) {
        Map<BlockPos, BlockState> stairs = new LinkedHashMap<>();
        Map<BlockPos, BlockState> glass = new LinkedHashMap<>();
        BlockPos[] expected = GeorgianWallGallery.flight(stairs, base.up(9), uphill, shallow, false);
        BlockPos[] placed = GeorgianWallGallery.flight(glass, base, uphill, shallow, false);
        for (int i = 1; i < placed.length; i++) {
            glass.put(placed[i], pane(shallow, i, FINISHES.get((index + i) % FINISHES.size()),
                    uphill, StairShape.STRAIGHT, half));
        }
        GeorgianWallGallery.addBranches(stairs, expected[0], uphill, true, 2);
        GeorgianWallGallery.addBranches(stairs, expected[3], uphill, false, 2);
        GeorgianWallGallery.addBranches(glass, placed[0], uphill, true, 2);
        GeorgianWallGallery.addBranches(glass, placed[3], uphill, false, 2);
        GeorgianWallGallery.placeLayout(world, wall, stairs, false);
        GeorgianWallGallery.placeLayout(world, wall, glass, (index & 1) == 0);

        // Reproduce saved corner and edited-half states exactly. The outer straight neighbours remain
        // on the real flight axis. Both halves of a shallow flight must accept the selected corner arm.
        for (int i = 1; i <= 2; i++) {
            BlockState support = pane(shallow, i, FINISHES.get((index + i) % FINISHES.size()),
                    facing, shape, half);
            world.setBlockState(placed[i].down(), support, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }

        for (int i = 0; i < placed.length; i++) {
            BlockState control = world.getBlockState(expected[i]);
            BlockState actual = world.getBlockState(placed[i]);
            var stairMode = GeorgianWallSlopeResolver.resolve(world, control, expected[i]);
            var glassMode = GeorgianWallSlopeResolver.resolve(world, actual, placed[i]);
            String label = "glazed " + (shallow ? "shallow" : "45°") + " " + facing + "/" + shape
                    + "/" + half + " climbing " + uphill + " at " + placed[i];
            check.accept(stairMode.isSlope() && stairMode.uphill() == uphill, "stair control incomplete: " + label);
            check.accept(glassMode.equals(stairMode), label + " expected " + stairMode + ", got " + glassMode);
            int expectedArms = GeorgianWallJunction.levelArms(world, expected[i], control, stairMode);
            int actualArms = GeorgianWallJunction.levelArms(world, placed[i], actual, glassMode);
            check.accept(actualArms == expectedArms, label + " level arms: " + actualArms + " vs " + expectedArms);
        }
    }

    private static BlockState pane(boolean shallow, int i, String finish, Direction facing, StairShape shape, BlockHalf half) {
        String suffix = shallow ? "_shallow_slope_" + ((i & 1) == 1 ? "lower" : "upper") : "_slope";
        Block block = Registries.BLOCK.getOrEmpty(new Identifier("erydon", "glazing_framed_" + finish + suffix)).orElseThrow();
        BlockState state = block.getDefaultState().with(Properties.HORIZONTAL_FACING, facing).with(Properties.BLOCK_HALF, half);
        if (shallow) return state.with(GlazingShallowSlopeBlock.SHAPE, GlazingShallowSlopeBlock.SlopeShape.valueOf(shape.name()));
        return state.with(GlazingSlopeBlock.SHAPE, GlazingSlopeBlock.SlopeShape.valueOf(shape.name()));
    }
}
