package com.oliver.erydon.axiom;

import com.oliver.erydon.ModBlocks;
import com.oliver.erydon.block.CorniceAssembly;
import com.oliver.erydon.block.CorniceBlock;
import com.oliver.erydon.client.ErydonBlockPick;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

final class CornicePickFixture {
    private CornicePickFixture() {}

    private static List<BlockState> parts() {
        return List.of(ModBlocks.AGANITE_CORNICE_MODERN.getDefaultState().with(CorniceBlock.FACING, Direction.NORTH),
                ModBlocks.GLACIUM_CORNICE_GEORGIAN.getDefaultState().with(CorniceBlock.FACING, Direction.WEST));
    }

    static void seed(ServerWorld world, BlockPos pos) {
        CorniceAssembly.replace(world, pos, new CorniceAssembly.Contents(parts(), null));
    }

    static void verify(BlockView world, BlockPos pos, BlockRotation rotation, Consumer<String> problem) {
        var expected = parts().stream().map(state -> state.rotate(rotation)).toList();
        var actual = CorniceAssembly.contents(world, pos).parts();
        if (!expected.equals(actual)) {
            problem.accept("Two-cornice assembly at " + pos + " expected " + expected + " got " + actual);
            return;
        }
        var seen = new HashSet<BlockState>();
        for (int x = 1; x < 16; x += 2) for (int z = 1; z < 16; z += 2) {
            Vec3d above = new Vec3d(pos.getX() + x/16.0, pos.getY() + 1.5, pos.getZ() + z/16.0);
            var hit = ErydonBlockPick.cornicePart(world, pos, above, new Vec3d(0, -1, 0));
            if (hit != null) seen.add(hit);
        }
        if (!seen.containsAll(expected)) problem.accept("Could not pick both cornices inside the shared cell at " + pos);
    }
}
