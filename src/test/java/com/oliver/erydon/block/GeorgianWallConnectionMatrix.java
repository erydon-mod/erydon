package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.WallShape;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** All pairs of legal upper and lower landing connections, using the same layout as the saved gallery. */
final class GeorgianWallConnectionMatrix {
    private enum Support { SLABS, SHALLOW_STAIRS, STEEP_STAIRS, SHALLOW_SLOPES, STANDARD_SLOPES }

    static boolean distinctMask(int mask) {
        int hiddenDiagonals = ((mask & 1) != 0 ? 9 : 0) | ((mask & 2) != 0 ? 3 : 0) | ((mask & 4) != 0 ? 12 : 0);
        return ((mask >> 3) & hiddenDiagonals) == 0;
    }

    static int verify(DiagonalWallBlock wall) {
        int layouts = 0;
        for (Support support : Support.values()) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                for (int low = 0; low < 128; low++) {
                    if (!distinctMask(low)) continue;
                    for (int high = 0; high < 128; high++) {
                        if (!distinctMask(high)) continue;
                        verifyLayout(wall, support, facing, low, high);
                        layouts++;
                    }
                }
            }
        }
        if (layouts != 5 * 4 * 34 * 34) throw new AssertionError("Unexpected number of wall layouts " + layouts);
        verifyGlaciumAndColumns();
        return layouts;
    }

    // Use registered blocks here. A predicate-only test cannot catch a different registration or material.
    private static void verifyGlaciumAndColumns() {
        for (String finish : List.of("glacium", "glacium_aged")) {
            BlockState slab = registered(finish + "_slab");
            BlockState wall = registered(finish + "_wall_georgian");
            View surface = new View();
            surface.origin = BlockPos.ORIGIN;
            for (SlabType type : SlabType.values()) {
                surface.states.put(surface.origin, slab.with(Properties.SLAB_TYPE, type));
                Part expected = switch (type) {
                    case BOTTOM -> Part.UPPER;
                    case DOUBLE -> Part.LOWER;
                    case TOP -> Part.NONE;
                };
                if (partForSupport(surface, surface.origin) != expected) throw new AssertionError(finish + " " + type);
            }
            for (Direction uphill : Direction.Type.HORIZONTAL) {
                for (boolean steep : List.of(false, true)) {
                    View view = new View();
                    var run = new BlockPos[4];
                    for (int i = 0; i < run.length; i++) {
                        run[i] = BlockPos.ORIGIN.offset(uphill, i).up(steep ? i : (i + 1) / 2);
                        view.states.put(run[i], wall);
                        BlockState support = steep && i > 0 ? supportState(Support.STEEP_STAIRS, uphill, i)
                                : slab.with(Properties.SLAB_TYPE, (i & 1) == 0 ? SlabType.DOUBLE : SlabType.BOTTOM);
                        view.states.put(run[i].down(), support);
                    }
                    for (int end : new int[]{0, 3}) {
                        BlockPos pos = view.origin = run[end];
                        boolean low = end == 0;
                        Direction straight = low ? uphill.getOpposite() : uphill;
                        Mode expected = new Mode(steep || low ? Part.LOWER : Part.UPPER, uphill,
                                steep ? Profile.STEEP_45 : Profile.SHALLOW_27, low ? Variant.ONRAMP : Variant.OFFRAMP);
                        for (Direction side : List.of(straight, straight.rotateYClockwise(), straight.rotateYCounterclockwise())) {
                            for (String family : List.of("square", "circular", "gothic")) {
                                view.states.put(pos.offset(side), registered(finish + "_column_" + family));
                                Mode mode = resolve(view, wall, pos);
                                var arms = GeorgianWallJunction.slopeArms(view, pos, wall, mode);
                                if (!mode.equals(expected) || arms.rails() != GeorgianWallJunction.bit(side)
                                        || arms.columns() != arms.rails()) {
                                    throw new AssertionError(finish + " " + family + " " + expected + " to " + side
                                            + " got " + mode + " " + arms);
                                }
                                view.states.remove(pos.offset(side));
                                if (GeorgianWallJunction.railConnections(view, pos) != 0) {
                                    throw new AssertionError("Stale column arm at " + pos);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static BlockState registered(String id) {
        return Registries.BLOCK.getOrEmpty(new Identifier("erydon", id)).orElseThrow().getDefaultState();
    }

    private static void verifyLayout(DiagonalWallBlock wall, Support support, Direction facing, int low, int high) {
        boolean steep = support == Support.STEEP_STAIRS || support == Support.STANDARD_SLOPES;
        Map<BlockPos, BlockState> supports = new HashMap<>();
        BlockPos[] run = new BlockPos[4];
        for (int i = 0; i < run.length; i++) {
            run[i] = BlockPos.ORIGIN.offset(facing, i).up(steep ? i : (i + 1) / 2);
            supports.put(run[i], supportState(support, facing, i));
        }
        GeorgianWallGallery.addBranches(supports, run[0], facing, true, low);
        GeorgianWallGallery.addBranches(supports, run[3], facing, false, high);
        View view = new View();
        supports.forEach((pos, base) -> {
            BlockState state = wall.getDefaultState();
            for (Direction side : Direction.Type.HORIZONTAL) {
                Direction next = side.rotateYClockwise();
                boolean cardinal = supports.containsKey(pos.offset(side));
                boolean diagonal = !cardinal && !supports.containsKey(pos.offset(next))
                        && supports.containsKey(pos.offset(side).offset(next));
                state = switch (side) {
                    case NORTH -> state.with(Properties.NORTH_WALL_SHAPE, cardinal ? WallShape.LOW : WallShape.NONE)
                            .with(DiagonalWallBlock.NORTH_EAST, diagonal);
                    case EAST -> state.with(Properties.EAST_WALL_SHAPE, cardinal ? WallShape.LOW : WallShape.NONE)
                            .with(DiagonalWallBlock.SOUTH_EAST, diagonal);
                    case SOUTH -> state.with(Properties.SOUTH_WALL_SHAPE, cardinal ? WallShape.LOW : WallShape.NONE)
                            .with(DiagonalWallBlock.SOUTH_WEST, diagonal);
                    case WEST -> state.with(Properties.WEST_WALL_SHAPE, cardinal ? WallShape.LOW : WallShape.NONE)
                            .with(DiagonalWallBlock.NORTH_WEST, diagonal);
                    default -> throw new AssertionError(side);
                };
            }
            view.states.put(pos, state);
            view.states.put(pos.down(), base);
        });
        List<BlockPos> flight = List.of(run);
        for (BlockPos pos : supports.keySet()) {
            int i = flight.indexOf(pos);
            Mode expected = Mode.NONE;
            if (i >= 0) {
                Part part = !steep && (i & 1) == 1 ? Part.UPPER : Part.LOWER;
                Variant variant = i == 0 ? Variant.ONRAMP : i == 3 && (!steep || high != 0)
                        ? Variant.OFFRAMP : Variant.REGULAR;
                expected = new Mode(part, facing, steep ? Profile.STEEP_45 : Profile.SHALLOW_27, variant);
            }
            view.origin = pos;
            Mode actual = resolve(view, view.getBlockState(pos), pos);
            if (!expected.equals(actual)) {
                throw new AssertionError(support + " " + facing + " low=" + low + " high=" + high
                        + " at " + pos + " expected " + expected + " got " + actual);
            }
        }
    }

    private static BlockState supportState(Support support, Direction facing, int i) {
        if (i == 0) return Blocks.SMOOTH_STONE.getDefaultState();
        if (support == Support.SHALLOW_SLOPES || support == Support.STANDARD_SLOPES) {
            return GeorgianWallSmoothSlopeChecks.ramp(support == Support.SHALLOW_SLOPES, i, facing);
        }
        if (support == Support.SLABS) {
            return ((i & 1) == 1 ? Blocks.SMOOTH_STONE_SLAB : Blocks.SMOOTH_STONE).getDefaultState();
        }
        if (support == Support.STEEP_STAIRS) {
            return Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, facing);
        }
        String id = (i & 1) == 1 ? "aganite_stairs_shallow_bottom" : "aganite_stairs_shallow_top";
        return Registries.BLOCK.getOrEmpty(new Identifier("erydon", id)).orElseThrow()
                .getDefaultState().with(Properties.HORIZONTAL_FACING, facing);
    }

    static final class View implements BlockView {
        final Map<BlockPos, BlockState> states = new HashMap<>();
        BlockPos origin;

        @Override public BlockState getBlockState(BlockPos pos) {
            if (Math.abs(pos.getX() - origin.getX()) > 2 || Math.abs(pos.getY() - origin.getY()) > 2
                    || Math.abs(pos.getZ() - origin.getZ()) > 2) {
                throw new AssertionError("Resolver read outside the Sodium 0.5.13 slice: " + pos + " from " + origin);
            }
            return states.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getBottomY() { return -64; }
    }
}
