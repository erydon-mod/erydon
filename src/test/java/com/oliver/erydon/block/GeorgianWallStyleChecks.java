package com.oliver.erydon.block;

import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import static com.oliver.erydon.block.GeorgianWallGallery.place;
import static com.oliver.erydon.block.GeorgianWallJunction.bit;
import static com.oliver.erydon.block.GeorgianWallJunction.diagonalBit;

/** Exercise actual placement, neighbour callbacks and the player pier control across a style boundary. */
final class GeorgianWallStyleChecks {
    private GeorgianWallStyleChecks() {}

    static int verify(ServerWorld world, DiagonalWallBlock georgian, DiagonalWallBlock gothic,
                      BiConsumer<Boolean, String> check) {
        int count = 0;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            for (boolean gothicFirst : List.of(false, true)) {
                var seam = new BlockPos(32 + 64 * direction.getHorizontal(), 10, gothicFirst ? 1648 : 1584);
                var first = gothicFirst ? gothic : georgian;
                var second = gothicFirst ? georgian : gothic;
                var a = new ArrayList<BlockPos>();
                var b = new ArrayList<BlockPos>();
                // Twenty cells give exactly four or five piers regardless of which end anchors the run.
                for (int i = 0; i < 20; i++) {
                    a.add(seam.offset(direction, i - 19));
                    b.add(seam.offset(direction, i + 1));
                }
                var corner = seam.offset(direction.rotateYClockwise(), 6);
                var diagonal = corner.offset(direction).offset(direction.rotateYClockwise());
                for (var row : List.of(a, b, List.of(corner, diagonal))) {
                    GeorgianWallObstructionChecks.loadNeighbours(world, Set.copyOf(row));
                    for (BlockPos pos : row) {
                        world.removeBlock(pos, false);
                        world.setBlockState(pos.down(), Blocks.SMOOTH_STONE.getDefaultState());
                    }
                }

                for (BlockPos pos : a) place(world, first, pos);
                GeorgianWallSlopePierChecks.click(world, first, seam, check); // Every five.
                for (BlockPos pos : b) place(world, second, pos);
                BlockPos next = b.get(0);
                ends(world, seam, direction, check);
                run(world, first, seam, a, 4, check);
                run(world, second, next, b, 5, check); // Must not inherit the other style's spacing.
                ends(world, seam, direction, check);

                GeorgianWallSlopePierChecks.click(world, second, next, check);
                GeorgianWallSlopePierChecks.click(world, second, next, check); // Joints only.
                run(world, first, seam, a, 4, check);
                run(world, second, next, b, 0, check);

                // Move the seam one cell and back. The vacant cell must join its new
                // neighbours and pick up their spacing, even after a same-tick edit.
                world.removeBlock(next, false);
                place(world, first, next);
                ends(world, next, direction, check);
                world.removeBlock(next, false);
                place(world, second, next);
                ends(world, seam, direction, check);
                run(world, first, seam, a, 4, check);
                run(world, second, next, b, 0, check);

                place(world, first, corner);
                place(world, second, diagonal);
                arms(world, corner, 0, check);
                arms(world, diagonal, 0, check);
                world.removeBlock(diagonal, false);
                place(world, first, diagonal);
                arms(world, corner, diagonalBit(direction), check);
                arms(world, diagonal, diagonalBit(direction.getOpposite()), check);
                world.removeBlock(diagonal, false);
                place(world, second, diagonal);
                arms(world, corner, 0, check);
                arms(world, diagonal, 0, check);
                count++;
            }
        }
        return count;
    }

    private static void ends(ServerWorld world, BlockPos seam, Direction direction,
                             BiConsumer<Boolean, String> check) {
        arms(world, seam, bit(direction.getOpposite()), check);
        arms(world, seam.offset(direction), bit(direction), check);
    }

    private static void arms(ServerWorld world, BlockPos pos, int expected, BiConsumer<Boolean, String> check) {
        var state = world.getBlockState(pos);
        check.accept(GeorgianWallJunction.flatArms(state) == expected
                        && GeorgianWallJunction.railConnections(world, pos) == expected,
                "incorrect arms at a Georgian/Gothic boundary at " + pos);
    }

    private static void run(ServerWorld world, DiagonalWallBlock wall, BlockPos seed, List<BlockPos> members,
                            int expectedPiers, BiConsumer<Boolean, String> check) {
        var result = ClusterRecalcSafety.run(world, () -> wall.recalcCluster(world, seed));
        check.accept(result.recalculated() && result.positions().equals(Set.copyOf(members)),
                "recalculation did not stay within its wall style at " + seed);
        long piers = members.stream().map(world::getBlockState).filter(DiagonalWallBlock::isPierSection).count();
        check.accept(piers == expectedPiers, "wrong pier spacing at " + seed + " expected " + expectedPiers + " got " + piers);
    }
}
