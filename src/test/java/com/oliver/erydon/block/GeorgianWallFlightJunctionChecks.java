package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.StairShape;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** Real flights sharing one centre wall. The second piece confirms the direction where slabs have no facing. */
final class GeorgianWallFlightJunctionChecks {
    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    private enum Arm {
        NONE, FLAT, SHALLOW_UP, STEEP_UP, STEEP_DOWN, SHALLOW_DOWN;
        boolean graded() { return this != NONE && this != FLAT; }
        boolean up() { return this == SHALLOW_UP || this == STEEP_UP; }
        boolean shallow() { return this == SHALLOW_UP || this == SHALLOW_DOWN; }
    }

    static int verify(ServerWorld world, DiagonalWallBlock wall, BiConsumer<Boolean, String> check) {
        int count = 0;
        // The full landing accepts 27/45-degree ascents and 45-degree descents. A half-height
        // landing on a bottom slab accepts shallow descents. Empty and flat sides can be combined.
        for (List<Arm> options : List.of(List.of(Arm.NONE, Arm.FLAT, Arm.SHALLOW_UP, Arm.STEEP_UP, Arm.STEEP_DOWN),
                                         List.of(Arm.NONE, Arm.FLAT, Arm.SHALLOW_DOWN))) {
            for (Arm north : options) for (Arm east : options) for (Arm south : options) for (Arm west : options) {
                Arm[] arms = {north, east, south, west};
                if (List.of(arms).stream().filter(Arm::graded).count() < 2) continue;
                BlockPos hub = new BlockPos(8 + 10 * (count % 32), 9, 628 + 10 * (count / 32));
                Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
                supports.put(hub, (options.contains(Arm.SHALLOW_DOWN) ? Blocks.SMOOTH_STONE_SLAB : Blocks.SMOOTH_STONE).getDefaultState());
                for (int i = 0; i < 4; i++) addArm(supports, hub, SIDES.get(i), arms[i]);
                GeorgianWallGallery.placeLayout(world, wall, supports, (count & 1) == 0);
                verifyHub(world, hub, arms, check);
                    verifyNoDiagonalBridges(world, hub, arms, check);
                    if (north == Arm.STEEP_DOWN && east == Arm.STEEP_UP && south == Arm.SHALLOW_UP && west == Arm.FLAT) {
                        BlockPos tip = hub.north(2).down(2);
                        GeorgianWallObstructionChecks.recalc(world, wall, tip, supports.keySet(), check);
                        verifyHub(world, hub, arms, check);
                    }
                count++;
            }
        }
        int corners = 0;
        for (Direction facing : SIDES) {
            for (StairShape shape : List.of(StairShape.INNER_LEFT, StairShape.INNER_RIGHT, StairShape.OUTER_LEFT, StairShape.OUTER_RIGHT)) {
                for (boolean ascendTurn : List.of(false, true)) {
                    Direction turn = shape == StairShape.INNER_LEFT || shape == StairShape.OUTER_LEFT
                            ? facing.rotateYCounterclockwise() : facing.rotateYClockwise();
                    boolean inner = shape == StairShape.INNER_LEFT || shape == StairShape.INNER_RIGHT;
                    Direction up = ascendTurn ? turn : facing;
                    Direction down = (ascendTurn ? facing : turn).getOpposite();
                    Direction supportSide = inner ? facing.getOpposite() : facing;
                    // A same-height shaping stair cannot share the preceding rail's own cell.
                    if (supportSide == down) continue;
                    BlockPos hub = new BlockPos(8 + 12 * corners++, 9, 840);
                    var arms = new Arm[]{Arm.NONE, Arm.NONE, Arm.NONE, Arm.NONE};
                    arms[SIDES.indexOf(up)] = Arm.STEEP_UP;
                    arms[SIDES.indexOf(down)] = Arm.STEEP_DOWN;
                    BlockPos shaper = hub.down().offset(supportSide);
                    world.removeBlock(shaper, false);
                    Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
                    supports.put(hub, Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, facing));
                    addArm(supports, hub, up, Arm.STEEP_UP);
                    addArm(supports, hub, down, Arm.STEEP_DOWN);
                    GeorgianWallGallery.placeLayout(world, wall, supports, false);
                    world.setBlockState(shaper, Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, turn), Block.NOTIFY_ALL);
                    check.accept(world.getBlockState(hub.down()).get(Properties.STAIR_SHAPE) == shape,
                            "two-flight support did not form " + shape + " at " + hub);
                    verifyHub(world, hub, arms, check);
                }
            }
        }
        // Two nearby bottom slabs at the next elevation do not by themselves establish which way a flight travels.
        BlockPos weak = new BlockPos(8, 9, 856);
        Map<BlockPos, BlockState> incomplete = new LinkedHashMap<>();
        incomplete.put(weak, Blocks.SMOOTH_STONE.getDefaultState());
        incomplete.put(weak.north().up(), Blocks.SMOOTH_STONE_SLAB.getDefaultState());
        incomplete.put(weak.east().up(), Blocks.SMOOTH_STONE_SLAB.getDefaultState());
        GeorgianWallGallery.placeLayout(world, wall, incomplete, false);
        check.accept(!resolve(world, world.getBlockState(weak), weak).isJunction(), "ambiguous slab clutter invented flights at " + weak);
        // Keep a real diagonal at the same stair section which also has the phantom diagonal neighbour.
        int diagonals = 0;
        for (Direction facing : SIDES) {
            for (Arm grade : List.of(Arm.STEEP_UP, Arm.STEEP_DOWN, Arm.SHALLOW_UP, Arm.SHALLOW_DOWN)) {
                BlockPos hub = new BlockPos(8 + 12 * diagonals++, 9, 872);
                Direction right = facing.rotateYClockwise();
                Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
                Block center = grade == Arm.SHALLOW_DOWN ? Blocks.SMOOTH_STONE_SLAB : Blocks.SMOOTH_STONE;
                supports.put(hub, center.getDefaultState());
                addArm(supports, hub, facing, grade);
                addArm(supports, hub, right, grade);
                BlockPos first = hub.offset(facing).up(grade.up() ? 1 : -1);
                BlockPos landing = first.offset(facing.getOpposite()).offset(right.getOpposite());
                supports.put(landing, Blocks.SMOOTH_STONE.getDefaultState());
                GeorgianWallGallery.placeLayout(world, wall, supports, true);
                Direction genuine = firstDiagonal(facing.getOpposite(), right.getOpposite());
                diagonal(world, first, genuine, true, check);
                diagonal(world, landing, genuine.getOpposite(), true, check);
                var arms = new Arm[]{Arm.NONE, Arm.NONE, Arm.NONE, Arm.NONE};
                arms[SIDES.indexOf(facing)] = grade;
                arms[SIDES.indexOf(right)] = grade;
                verifyNoDiagonalBridges(world, hub, arms, check);
            }
        }
        return count + corners + 1 + diagonals;
    }

    private static void verifyNoDiagonalBridges(ServerWorld world, BlockPos hub, Arm[] arms,
                                                BiConsumer<Boolean, String> check) {
        for (int i = 0; i < 4; i++) {
            Direction first = SIDES.get(i);
            Direction next = first.rotateYClockwise();
            Arm a = arms[i];
            Arm b = arms[(i + 1) % 4];
            if (!a.graded() || !b.graded() || a.up() != b.up()) continue;
            int dy = a.up() ? 1 : -1;
            Direction shortcut = firstDiagonal(first.getOpposite(), next);
            diagonal(world, hub.offset(first).up(dy), shortcut, false, check);
            diagonal(world, hub.offset(next).up(dy), shortcut.getOpposite(), false, check);
        }
    }

    private static Direction firstDiagonal(Direction side, Direction other) {
        return side.rotateYClockwise() == other ? side : other;
    }

    private static void diagonal(ServerWorld world, BlockPos pos, Direction side, boolean expected,
                                 BiConsumer<Boolean, String> check) {
        BlockState state = world.getBlockState(pos);
        var property = switch (side) {
            case NORTH -> DiagonalWallBlock.NORTH_EAST;
            case EAST -> DiagonalWallBlock.SOUTH_EAST;
            case SOUTH -> DiagonalWallBlock.SOUTH_WEST;
            case WEST -> DiagonalWallBlock.NORTH_WEST;
            default -> throw new IllegalArgumentException("Expected horizontal diagonal");
        };
        Mode mode = resolve(world, state, pos);
        boolean saved = state.get(property);
        boolean rendered = mode.isSlope()
                ? (GeorgianWallJunction.levelArms(world, pos, state, mode) & GeorgianWallJunction.diagonalBit(side)) != 0
                : saved;
        check.accept(saved == expected && rendered == expected,
                (expected ? "missing genuine " : "spurious corner ") + property.getName()
                        + " at " + pos + ", saved=" + saved + ", rendered=" + rendered);
    }

    private static void addArm(Map<BlockPos, BlockState> supports, BlockPos center, Direction outward, Arm arm) {
        if (arm == Arm.NONE) return;
        if (arm == Arm.FLAT) {
            supports.put(center.offset(outward), Blocks.SMOOTH_STONE.getDefaultState());
        } else {
            for (int step = 1; step <= 2; step++) {
                int height = arm.shallow() ? 1 : step;
                BlockPos pos = center.offset(outward, step).up(arm.up() ? height : -height);
                BlockState support;
                if (arm.shallow()) {
                    boolean halfHeight = arm.up() ? step == 1 : step == 2;
                    support = (halfHeight ? Blocks.SMOOTH_STONE_SLAB : Blocks.SMOOTH_STONE).getDefaultState();
                } else {
                    Direction uphill = arm.up() ? outward : outward.getOpposite();
                    support = Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, uphill);
                }
                supports.put(pos, support);
            }
        }
    }

    private static void verifyHub(ServerWorld world, BlockPos pos, Arm[] arms, BiConsumer<Boolean, String> check) {
        BlockState state = world.getBlockState(pos);
        Mode hub = resolve(world, state, pos);
        int mask = GeorgianWallJunction.levelArms(world, pos, state, hub);
        for (int i = 0; i < arms.length; i++) {
            Direction outward = SIDES.get(i);
            Arm expected = arms[i];
            Mode flight = hub.isJunction() ? hub.flight(outward) : hub;
            boolean normalRun = !hub.isJunction() && flight.isSlope() && outward.getAxis() == flight.uphill().getAxis();
            boolean graded = hub.isJunction() ? flight.isSlope() : normalRun;
            boolean connected = !expected.graded() ? !graded : graded
                    && flight.profile() == (expected.shallow() ? Profile.SHALLOW_27 : Profile.STEEP_45)
                    && flight.uphill() == (expected.up() ? outward : outward.getOpposite());
            check.accept(connected, "shared-cell " + outward + " expected " + expected + " at " + pos
                    + ", arms " + List.of(arms) + ", resolved " + hub);
            check.accept(((mask & GeorgianWallJunction.bit(outward)) != 0) == (expected == Arm.FLAT),
                    "wrong level arm to " + outward + " at shared-cell " + pos);
        }
    }
}
