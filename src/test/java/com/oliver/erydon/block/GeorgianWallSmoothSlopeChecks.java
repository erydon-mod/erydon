package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.WallShape;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiConsumer;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** Equivalence to placed stairs, with a separate physical-height oracle for smooth corner handedness. */
final class GeorgianWallSmoothSlopeChecks {
    private static final List<Direction> FACINGS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    private static final List<String> SHAPES = List.of("STRAIGHT", "INNER_LEFT", "INNER_RIGHT", "OUTER_LEFT", "OUTER_RIGHT");

    static BlockState ramp(boolean shallow, int section, Direction uphill) {
        String id = !shallow ? "aganite_slope" : (section & 1) == 0 ? "aganite_slope_shallow_upper" : "aganite_slope_shallow_lower";
        return Registries.BLOCK.getOrEmpty(new Identifier("erydon", id)).orElseThrow()
                .getDefaultState().with(Properties.HORIZONTAL_FACING, uphill.getOpposite());
    }

    static int verify(ServerWorld world, DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        int placed = 0;
        int corners = 0;
        for (boolean shallow : List.of(true, false)) {
            for (Direction uphill : FACINGS) {
                for (int mask = 1; mask < 8; mask++) {
                    var base = new BlockPos(12 + 12 * (mask - 1), 8, 916 + 12 * (FACINGS.indexOf(uphill) + (shallow ? 0 : 4)));
                    flight(world, wall, base, uphill, shallow, mask, check);
                    placed++;
                }
                for (String shape : SHAPES.subList(1, SHAPES.size())) {
                    for (boolean turned : List.of(false, true)) {
                        var center = new BlockPos(120 + 10 * (corners % 16), 8, 916 + 12 * (corners / 16));
                        corner(world, wall, center, uphill, shallow, shape, turned, check);
                        corners++;
                    }
                }
            }
        }
        controls(world, wall, check);
        directionMatrix(wall, check);
        return placed + corners + 12 + mixedGradeHubs(world, wall, check);
    }

    private static int mixedGradeHubs(ServerWorld world, DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        int count = 0;
        for (Direction side : FACINGS) {
            for (Direction shallowSide : List.of(side.rotateYClockwise(), side.rotateYCounterclockwise(), side.getOpposite())) {
                for (boolean steepRises : List.of(true, false)) {
                    BlockPos hub = new BlockPos(120 + 12 * (count % 12), 9, 1016 + 12 * (count / 12));
                    var supports = new LinkedHashMap<BlockPos, BlockState>();
                    BlockPos[] shallow = GeorgianWallGallery.flight(supports, hub, shallowSide, true, false);
                    Direction steepUphill = steepRises ? side : side.getOpposite();
                    BlockState stair = Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, steepUphill);
                    BlockPos steep = hub.offset(side).up(steepRises ? 1 : -1);
                    supports.put(steep, stair);
                    supports.put(steep.offset(side).up(steepRises ? 1 : -1), stair);
                    for (Direction flat : FACINGS) {
                        if (flat != side && flat != shallowSide) supports.put(hub.offset(flat), Blocks.SMOOTH_STONE.getDefaultState());
                    }
                    boolean reverse = (count & 1) == 0;
                    GeorgianWallGallery.placeLayout(world, wall, supports, reverse);
                    var expected = route(world, supports.keySet());
                    GeorgianWallObstructionChecks.recalc(world, wall, shallow[3], supports.keySet(), check);
                    var repaired = route(world, supports.keySet());
                    supports.put(steep, ramp(false, 1, steepUphill));
                    supports.put(shallow[1], ramp(true, 1, shallowSide));
                    supports.put(shallow[2], ramp(true, 2, shallowSide));
                    GeorgianWallGallery.placeLayout(world, wall, supports, reverse);
                    Mode joined = resolve(world, world.getBlockState(hub), hub);
                    check.accept(joined.isJunction() && joined.flight(side).profile() == Profile.STEEP_45
                                    && joined.flight(side).uphill() == steepUphill
                                    && joined.flight(shallowSide).profile() == Profile.SHALLOW_27
                                    && joined.flight(shallowSide).uphill() == shallowSide,
                            "smooth shared landing lost one of its two pitches at " + hub);
                    compare(world, supports.keySet(), expected, "smooth shared landing", check);
                    GeorgianWallObstructionChecks.recalc(world, wall, shallow[3], supports.keySet(), check);
                    compare(world, supports.keySet(), repaired, "recalculated smooth shared landing", check);
                    count++;
                }
            }
        }
        return count;
    }

    private record Rail(Mode mode, int arms, BlockState savedArms, boolean pierFree) {}

    private static List<Rail> route(ServerWorld world, Iterable<BlockPos> positions) {
        var result = new ArrayList<Rail>();
        for (BlockPos pos : positions) {
            BlockState state = world.getBlockState(pos);
            Mode mode = resolve(world, state, pos);
            result.add(new Rail(mode, GeorgianWallJunction.levelArms(world, pos, state, mode),
                    state.with(Properties.WATERLOGGED, false),
                    isPierFreeShallowStairEndpoint(world, state, pos)));
        }
        return result;
    }

    private static void compare(ServerWorld world, Iterable<BlockPos> positions, List<Rail> expected,
                                String label, BiConsumer<Boolean, String> check) {
        List<Rail> actual = route(world, positions);
        int i = 0;
        for (BlockPos pos : positions) {
            if (!actual.get(i).equals(expected.get(i))) {
                check.accept(false, label + " differs from stairs at " + pos + ": expected " + expected.get(i) + ", got " + actual.get(i));
                return;
            }
            i++;
        }
        check.accept(true, label);
    }

    private static void flight(ServerWorld world, DiagonalWallBlock wall, BlockPos base, Direction uphill,
                               boolean shallow, int mask, BiConsumer<Boolean, String> check) {
        var supports = new LinkedHashMap<BlockPos, BlockState>();
        BlockPos[] run = GeorgianWallGallery.flight(supports, base, uphill, shallow, false);
        // Keep both landings, including side and diagonal returns, in the comparison.
        int low = switch (mask % 4) { case 0 -> 8; case 1 -> 1; case 2 -> 3; default -> 7; };
        int high = switch (mask % 4) { case 0 -> 2; case 1 -> 4; case 2 -> 1; default -> 7; };
        GeorgianWallGallery.addBranches(supports, run[0], uphill, true, low);
        GeorgianWallGallery.addBranches(supports, run[3], uphill, false, high);
        BlockPos upperLanding = run[3].offset(uphill);
        if (shallow && (high & 1) != 0) supports.put(upperLanding, supports.get(run[2]));
        // Both runs start at the same end so the player's first pier is preserved by the same policy.
        boolean reverse = (mask & 1) != 0;
        GeorgianWallGallery.placeLayout(world, wall, supports, reverse);
        var expected = route(world, supports.keySet());
        GeorgianWallObstructionChecks.recalc(world, wall, run[3], supports.keySet(), check);
        var repaired = route(world, supports.keySet());
        for (int i = 1; i < run.length; i++) {
            if ((mask & (1 << (i - 1))) != 0) supports.put(run[i], ramp(shallow, i, uphill));
        }
        if (shallow && (high & 1) != 0) supports.put(upperLanding, ramp(true, 4, uphill));
        GeorgianWallGallery.placeLayout(world, wall, supports, reverse);
        compare(world, supports.keySet(), expected, "smooth flight", check);
        // Emulate an old saved route whose rendered arms predate support for these ramp blocks.
        var stale = world.getBlockState(run[0]).with(Properties.WATERLOGGED, true)
                .with(Properties.EAST_WALL_SHAPE, WallShape.TALL).with(DiagonalWallBlock.NORTH_WEST, true);
        world.setBlockState(run[0], stale, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        GeorgianWallObstructionChecks.recalc(world, wall, run[3], supports.keySet(), check);
        check.accept(world.getBlockState(run[0]).get(Properties.WATERLOGGED), "smooth flight lost saved water at " + base);
        compare(world, supports.keySet(), repaired, "recalculated smooth flight", check);
        if (shallow && (high & 1) != 0) {
            check.accept(isPierFreeShallowStairEndpoint(world, world.getBlockState(upperLanding), upperLanding),
                    "smooth high handoff lost stair pier policy at " + upperLanding);
        }
        world.setBlockState(run[0], world.getBlockState(run[0]).with(Properties.WATERLOGGED, false), Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
    }

    private static void corner(ServerWorld world, DiagonalWallBlock wall, BlockPos center, Direction baseUphill,
                               boolean shallow, String shape, boolean turn, BiConsumer<Boolean, String> check) {
        Direction facing = baseUphill.getOpposite();
        Direction neighbourFacing = shape.endsWith("LEFT") ? facing.rotateYCounterclockwise() : facing.rotateYClockwise();
        Direction shaperSide = shape.startsWith("INNER") ? facing : facing.getOpposite();
        Direction uphill = turn ? neighbourFacing.getOpposite() : baseUphill;
        boolean rising = shaperSide == uphill.getOpposite();
        BlockPos neighbour = center.offset(rising ? uphill : uphill.getOpposite()).up(rising ? 1 : -1);
        BlockPos shaper = center.down().offset(shaperSide);
        for (var pos : List.of(center, neighbour, shaper)) world.removeBlock(pos, false);
        BlockState support = ramp(shallow, rising ? 2 : 1, baseUphill);
        world.setBlockState(center.down(), support, Block.NOTIFY_ALL);
        world.setBlockState(neighbour.down(), ramp(shallow, rising ? 1 : 2, uphill), Block.NOTIFY_ALL);
        world.setBlockState(shaper, support.with(Properties.HORIZONTAL_FACING, neighbourFacing), Block.NOTIFY_ALL);
        BlockState formed = world.getBlockState(center.down());
        check.accept(shape(formed).equals(shape), "smooth corner did not form " + shape + " at " + center);
        GeorgianWallGallery.place(world, wall, center);
        check.accept(!resolve(world, world.getBlockState(center), center).isSlope(), "isolated smooth corner tilted at " + center);
        GeorgianWallGallery.place(world, wall, neighbour);
        Mode mode = resolve(world, world.getBlockState(center), center);
        check.accept(mode.uphill() == uphill && mode.profile() == (shallow ? Profile.SHALLOW_27 : Profile.STEEP_45),
                "placed " + shape + " toward " + uphill + " chose " + mode + " at " + center);
    }

    private static String shape(BlockState state) {
        return state.getBlock() instanceof SlopeBlock ? state.get(SlopeBlock.SHAPE).name() : state.get(ShallowSlopeBlock.SHAPE).name();
    }

    private static void directionMatrix(DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        for (int kind = 0; kind < 3; kind++) {
            boolean shallow = kind != 0;
            boolean rising = kind != 1;
            for (Direction facing : FACINGS) for (String shape : SHAPES) {
                BlockState straight = ramp(shallow, rising ? 2 : 1, facing.getOpposite());
                BlockState corner = shallow ? straight.with(ShallowSlopeBlock.SHAPE, ShallowSlopeBlock.SlopeShape.valueOf(shape))
                        : straight.with(SlopeBlock.SHAPE, SlopeBlock.SlopeShape.valueOf(shape));
                for (BlockHalf half : BlockHalf.values()) for (Direction uphill : FACINGS) {
                    var view = new GeorgianWallConnectionMatrix.View();
                    BlockPos center = BlockPos.ORIGIN;
                    BlockPos neighbour = center.offset(rising ? uphill : uphill.getOpposite()).up(rising ? 1 : -1);
                    BlockState support = corner.with(Properties.BLOCK_HALF, half);
                    view.origin = center;
                    view.states.put(center, wall.getDefaultState());
                    view.states.put(center.down(), support);
                    view.states.put(neighbour, wall.getDefaultState());
                    view.states.put(neighbour.down(), ramp(shallow, rising ? 1 : 2, uphill).with(Properties.BLOCK_HALF, half));
                    var surface = support.getOutlineShape(view, center.down());
                    // Measure opposite edges of the real support, independently of both facing conventions.
                    boolean climbs = surfaceHeight(surface, uphill) - surfaceHeight(surface, uphill.getOpposite()) > .05;
                    var mode = resolve(view, wall.getDefaultState(), center);
                    check.accept(climbs ? mode.uphill() == uphill && mode.profile() == (shallow ? Profile.SHALLOW_27 : Profile.STEEP_45)
                                    : !mode.isSlope(),
                            "edge-height oracle: " + support + " toward " + uphill + " expected " + climbs + " got " + mode);
                }
            }
        }
    }

    private static double surfaceHeight(net.minecraft.util.shape.VoxelShape shape, Direction edge) {
        double x = .5 + edge.getOffsetX() * .375;
        double z = .5 + edge.getOffsetZ() * .375;
        var hit = shape.raycast(new Vec3d(x, 2, z), new Vec3d(x, -1, z), BlockPos.ORIGIN);
        return hit == null ? 0 : hit.getPos().y;
    }

    private static void controls(ServerWorld world, DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        for (int kind = 0; kind < 3; kind++) for (Direction uphill : FACINGS) {
            boolean shallow = kind != 0;
            var center = new BlockPos(12 + 10 * FACINGS.indexOf(uphill), 9, 1020 + 10 * kind);
            var neighbour = center.offset(uphill).up();
            for (BlockPos pos : List.of(center, neighbour)) world.removeBlock(pos, false);
            world.setBlockState(center.down(), ramp(shallow, kind, uphill), Block.NOTIFY_ALL);
            world.setBlockState(neighbour, Blocks.STONE_BRICKS.getDefaultState(), Block.NOTIFY_ALL);
            GeorgianWallGallery.place(world, wall, center);
            check.accept(!resolve(world, world.getBlockState(center), center).isSlope(), "smooth ramp and masonry invented flight at " + center);
            world.removeBlock(neighbour, false);
            world.removeBlock(center.down(), false);
            world.setBlockState(neighbour.down(), ramp(shallow, 1, uphill), Block.NOTIFY_ALL);
            GeorgianWallGallery.place(world, wall, neighbour);
            check.accept(!resolve(world, world.getBlockState(center), center).isSlope(), "floating wall acquired smooth flight at " + center);
        }
    }
}
