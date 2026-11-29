package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.AutomaticItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.List;

final class CeilingPerimeterLaunchChecks {
    private static final BlockPos CENTRE = new BlockPos(15, 8, 15);
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    static void run() throws Exception {
        var world = DoubleColumnRepairLaunchProbe.allocate(WideArchLaunchProbe.TestWorld.class);
        world.states = new HashMap<>();
        List<CeilingBlock> ceilings = List.of(
                ceiling("glacium_ceiling_coffered_georgian_white_small"),
                ceiling("aganite_ceiling_coffered_byzantine_black_small"),
                ceiling("ceiling_coffered_modern_white_small"));
        var centreBlock = ceilings.get(0);
        var placement = new AutomaticItemPlacementContext(world, CENTRE, Direction.NORTH, new ItemStack(Items.STONE), Direction.DOWN);
        require(centreBlock.getPlacementState(placement) == null, "Ceiling accepted placement without overhead support");
        world.states.put(CENTRE.up(), Blocks.STONE.getDefaultState());
        for (int footprint = 0; footprint < 256; footprint++) {
            for (Block surrounding : List.of(Blocks.AIR, Blocks.STONE)) {
                for (int side = 0; side < SIDES.length; side++) {
                    var adjacent = CENTRE.offset(SIDES[side]);
                    world.states.put(adjacent, ((footprint & (1 << side)) != 0
                            ? ceilings.get(side % ceilings.size()) : surrounding).getDefaultState());
                    world.states.put(adjacent.offset(SIDES[(side + 1) % 4]), ((footprint & (16 << side)) != 0
                            ? ceilings.get((side + 1) % ceilings.size()) : surrounding).getDefaultState());
                }
                assertMask(centreBlock.getPlacementState(placement), expectedMask(footprint), "placement footprint " + footprint);
            }
        }

        world.states.clear();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            var pos = CENTRE.add(x, 0, z);
            world.states.put(pos.up(), Blocks.STONE.getDefaultState());
            replace(world, pos, centreBlock.getDefaultState());
        }
        assertMask(world.getBlockState(CENTRE), 0, "interior of filled ceiling");
        assertMask(world.getBlockState(CENTRE.east()), 2, "east exposed edge");
        assertMask(world.getBlockState(CENTRE.north().east()), 3, "outside corner of the cluster");
        var decorated = world.getBlockState(CENTRE).with(CeilingBlock.LIGHT, CeilingBlock.CeilingLight.BRIGHT)
                .with(CeilingBlock.FINISH, CeilingBlock.CeilingFinish.GLOSS).with(CeilingBlock.WATERLOGGED, true);
        world.states.put(CENTRE, decorated);
        var diagonal = CENTRE.north().east();
        replace(world, diagonal, Blocks.AIR.getDefaultState());
        assertMask(world.getBlockState(CENTRE), 16, "diagonal removal leaves a re-entrant corner");
        replace(world, diagonal, Blocks.STONE.getDefaultState());
        assertMask(world.getBlockState(CENTRE), 16, "solid diagonal inside cutout");
        replace(world, diagonal, ceilings.get(1).getDefaultState());
        assertMask(world.getBlockState(CENTRE), 0, "diagonal /setblock with another ceiling style closes cutout");
        replace(world, CENTRE.east(), ceilings.get(2).getDefaultState());
        assertMask(world.getBlockState(CENTRE.east()), 2, "swapping edge ceiling style preserves its perimeter");
        require(world.getBlockState(CENTRE) == decorated, "Neighbour refresh lost ceiling finish, light or waterlogging");

        replace(world, CENTRE, Blocks.AIR.getDefaultState());
        assertMask(world.getBlockState(CENTRE.north()), 5, "north edge of the new hole");
        assertMask(world.getBlockState(diagonal), 3 | 64, "diagonal at a hole has one matching corner return");
        var restored = centreBlock.getPlacementState(placement);
        assertMask(restored, 0, "ordinary placement inside hole");
        replace(world, CENTRE, restored);
        centreBlock.onPlaced(world, CENTRE, restored, null, ItemStack.EMPTY);
        assertMask(world.getBlockState(diagonal), 3, "filling hole removes diagonal return");
        var edge = CENTRE.west();
        world.states.put(edge, centreBlock.getDefaultState()); // A wall-free pre-change save stored mask zero.
        world.states.put(CENTRE.east(), ceilings.get(2).getDefaultState());
        var separate = CENTRE.add(2, 0, 2);
        world.states.put(separate.up(), Blocks.STONE.getDefaultState());
        world.states.put(separate, centreBlock.getDefaultState());
        require(centreBlock.recalcCluster(world, edge).recalculated(), "Saved ceiling cluster refused recalc");
        assertMask(world.getBlockState(edge), 8, "recalc restored an old open perimeter");
        assertMask(world.getBlockState(CENTRE.east()), 2, "recalc crossed a material and style boundary");
        assertMask(world.getBlockState(separate), 0, "recalc left a diagonally touching island alone");
        world.states.remove(CENTRE.up());
        require(centreBlock.getStateForNeighborUpdate(restored, Direction.UP, Blocks.AIR.getDefaultState(),
                world, CENTRE, CENTRE.up()).isAir(), "Removing overhead support left a suspended ceiling");
        System.out.println("ERYDON_CEILING_PERIMETER_OK footprints=256 air+wall mixedStyles placement+removal+diagonal+hole+recalc");
    }

    private static CeilingBlock ceiling(String path) {
        return Registry.register(Registries.BLOCK, new Identifier("erydon", path),
                new CeilingBlock(Block.Settings.copy(Blocks.WHITE_CONCRETE).nonOpaque()));
    }

    private static int expectedMask(int footprint) {
        int mask = ~footprint & 15;
        for (int side = 0; side < 4; side++) {
            int adjacent = (1 << side) | (1 << ((side + 1) % 4));
            int diagonal = 16 << side;
            if ((footprint & adjacent) == adjacent && (footprint & diagonal) == 0) mask |= diagonal;
        }
        return mask;
    }

    private static void replace(WideArchLaunchProbe.TestWorld world, BlockPos pos, BlockState replacement) {
        var previous = world.getBlockState(pos);
        world.setBlockState(pos, replacement, Block.NOTIFY_ALL);
        if (previous.getBlock() instanceof CeilingBlock old)
            old.onStateReplaced(previous, world, pos, replacement, false);
        if (replacement.getBlock() instanceof CeilingBlock added)
            added.onBlockAdded(replacement, world, pos, previous, false);
    }

    private static void assertMask(BlockState state, int expected, String scene) {
        if (state == null || state.get(CeilingBlock.UNUSED).mask() != expected)
            throw new AssertionError(scene + ": expected " + Integer.toHexString(expected) + ", got " + state);
    }

    private static void require(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }
}
