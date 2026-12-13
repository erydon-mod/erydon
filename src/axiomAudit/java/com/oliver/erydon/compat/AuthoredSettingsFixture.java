package com.oliver.erydon.compat;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.state.ClusterManualLockState;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;

/** Independent oracles for the saved fields that normal blockstate equality cannot inspect. */
public final class AuthoredSettingsFixture {
    private record Cell(String id, String scope, boolean lock, int value, int span) {
        BlockState state() {
            Block block = Registries.BLOCK.getOrEmpty(new Identifier("erydon", "aganite_" + id)).orElseThrow();
            BlockState state = block.getDefaultState();
            return state.getBlock() instanceof AlcoveBlock ? state.with(AlcoveBlock.SPAN, AlcoveBlock.AlcoveSpan.LEFT) : state;
        }
    }

    private static final Cell[] COPIED = {
            new Cell("column_square", "column", true, 1, 0),
            new Cell("surround_georgian", "surround", true, 1, 0),
            new Cell("window_arch", "window_arch", true, 1, 0),
            new Cell("window_french_georgian", "window_french_georgian", true, 1, 0),
            new Cell("arch_romanesque", "romanesque_arch_width", false, 3, 0),
            new Cell("wall_georgian", "georgian_wall_corner_spacing", false, 5, 0),
            new Cell("alcove_georgian", "alcove_width", false, 2, 2),
            new Cell("wall_georgian", "georgian_wall_corner_spacing", false, 0, 0)
    };

    private static final Cell[] PRIOR = {
            new Cell("column_square", "column", true, 0, 0),
            new Cell("wall_georgian", "georgian_wall_corner_spacing", false, 1, 0),
            new Cell("window_arch", "window_arch", true, 0, 0),
            new Cell("window_french_georgian", "window_french_georgian", true, 0, 0),
            new Cell("arch_romanesque", "romanesque_arch_width", false, 4, 0),
            new Cell("wall_georgian", "georgian_wall_corner_spacing", false, 2, 0),
            new Cell("alcove_georgian", "alcove_width", false, 0, 3),
            new Cell("wall_georgian", "georgian_wall_corner_spacing", false, 4, 0)
    };

    private AuthoredSettingsFixture() {}

    public static Map<BlockPos, BlockState> fixture() {
        var cells = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < COPIED.length; i++) cells.put(new BlockPos(i, 0, 0), COPIED[i].state());
        return cells;
    }

    public static void seed(ServerWorld world, BlockPos origin) {
        seed(world, origin, BlockRotation.NONE, COPIED);
    }

    public static void seedPrior(ServerWorld world, BlockPos origin, BlockRotation rotation) {
        seed(world, origin, rotation, PRIOR);
    }

    private static void seed(ServerWorld world, BlockPos origin, BlockRotation rotation, Cell[] cells) {
        for (int i = 0; i < cells.length; i++) {
            Cell cell = cells[i];
            BlockPos pos = origin.add(new BlockPos(i, 0, 0).rotate(rotation));
            world.setBlockState(pos, cell.state().rotate(rotation), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            if (cell.lock) ClusterManualLockState.setLocked(world, cell.scope, pos, cell.value != 0);
            else ClusterManualLockState.setInt(world, cell.scope, pos, cell.value);
            if (cell.id.startsWith("alcove")) ClusterManualLockState.setInt(world, "alcove_span", pos, cell.span);
        }
    }

    public static void verify(ServerWorld world, BlockPos origin, BlockRotation rotation) {
        verify(world, origin, rotation, COPIED, true);
    }

    public static void verifyPrior(ServerWorld world, BlockPos origin, BlockRotation rotation) {
        verify(world, origin, rotation, PRIOR, true);
    }

    public static void verifyRestoredWithoutControls(ServerWorld world, BlockPos origin) {
        verify(world, origin, BlockRotation.NONE, COPIED, false);
    }

    private static void verify(ServerWorld world, BlockPos origin, BlockRotation rotation, Cell[] cells, boolean expectControls) {
        for (int i = 0; i < cells.length; i++) {
            Cell expected = cells[i];
            BlockPos pos = origin.add(new BlockPos(i, 0, 0).rotate(rotation));
            if (!world.getBlockState(pos).isOf(expected.state().getBlock())) throw new AssertionError("Wrong authored block at " + pos);
            verifySavedScopes(world, pos, expectControls ? expected : null);
        }
    }

    public static void verifyCleared(ServerWorld world, BlockPos origin) {
        for (int i = 0; i < COPIED.length; i++) verifySavedScopes(world, origin.add(i, 0, 0), null);
    }

    private static void verifySavedScopes(ServerWorld world, BlockPos pos, Cell expected) {
        // Include controls belonging to a former occupant of this position.
        for (Cell type : COPIED) {
            int value = type.lock ? (ClusterManualLockState.isLocked(world, type.scope, pos) ? 1 : 0)
                    : ClusterManualLockState.getInt(world, type.scope, pos);
            int wanted = expected != null && type.scope.equals(expected.scope) ? expected.value : 0;
            if (value != wanted) throw new AssertionError(type.scope + " at " + pos + ": expected " + wanted + ", got " + value);
        }
        int span = ClusterManualLockState.getInt(world, "alcove_span", pos);
        int wanted = expected == null ? 0 : expected.span;
        if (span != wanted) throw new AssertionError("Alcove span at " + pos + ": expected " + wanted + ", got " + span);
    }
}
