package com.oliver.erydon.axiom;

import com.oliver.daedalon.block.CapitalPartBlock;
import com.oliver.daedalon.block.FountainBasinPartBlock;
import com.oliver.daedalon.block.entity.FountainBasinBlockEntity;
import com.oliver.daedalon.glaux.GlauxBlock;
import com.oliver.daedalon.item.DaedalonBlockPick;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;

final class DaedalonPickChecks {
    private DaedalonPickChecks() {}

    static int verify(ServerWorld world, RegistryCases cases, AuditAssemblies assembly, Consumer<String> problem) {
        int checked = 0;
        for (var entry : cases.samples.entrySet()) {
            var state = entry.getValue();
            // An isolated itemless helper or upper half has no owner. Check their actual paired cells below.
            if (!DaedalonBlockPick.owns(state) || state.getBlock().asItem() == Items.AIR
                    || state.getBlock() instanceof GlauxBlock && state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER)
                continue;
            check(world,entry.getKey(),state,problem);
            checked++;
        }
        for (var entry : assembly.states.entrySet()) {
            var cell = entry.getKey();
            var state = entry.getValue();
            if (state.getBlock() instanceof CapitalPartBlock) check(world,cell,world.getBlockState(assembly.capital),problem);
            else if (state.getBlock() instanceof FountainBasinPartBlock)
                check(world,cell,world.getBlockState(assembly.fountainOwner(cell)),problem);
            else if (state.getBlock() instanceof GlauxBlock) check(world,cell,world.getBlockState(assembly.glaux),problem);
            else continue;
            checked++;
        }
        var base = assembly.capital.add(32,0,38);
        var clickedCapital = assembly.capital.add(1,1,1);
        var cap = DaedalonBlockPick.pick(world,clickedCapital,world.getBlockState(clickedCapital),true);
        var capital = world.getBlockState(assembly.capital);
        // A capital can overlap construction. Only empty footprint cells get helpers.
        clear(world,base);
        var obstacle = base.add(1,1,1);
        world.setBlockState(obstacle,Blocks.OBSIDIAN.getDefaultState());
        if (!place(world, base, cap) || !matchesCapitalFootprint(world, base, capital, obstacle))
            problem.accept("picked capital did not fill its free helper cells and preserve the occupied cell");
        clear(world,base);
        if (!place(world, base, cap) || !matchesCapitalFootprint(world, base, capital, null))
            problem.accept("picked capital did not place all its helpers from a helper-cell click");
        var owlAt = base.add(4,0,0);
        clear(world,owlAt);
        var owlHit = assembly.glaux.up();
        var owl = DaedalonBlockPick.pick(world,owlHit,world.getBlockState(owlHit),true);
        if (!place(world,owlAt,owl) || world.getBlockState(owlAt) != world.getBlockState(assembly.glaux)
                || world.getBlockState(owlAt.up()) != world.getBlockState(owlHit))
            problem.accept("property-picked Glaux upper half did not place the complete ornament");
        var fountainAt=base.add(9,0,0);
        clear(world,fountainAt);
        var fountain = DaedalonBlockPick.pick(world,assembly.basin,world.getBlockState(assembly.basin),true);
        if (!place(world,fountainAt,fountain) || !(world.getBlockEntity(fountainAt) instanceof FountainBasinBlockEntity entity)
                || entity.plinthState()==null || entity.bowlCount()!=2)
            problem.accept("property-picked fountain lost the plinth or bowl count on placement");
        return checked;
    }

    private static boolean matchesCapitalFootprint(ServerWorld world, BlockPos anchor, BlockState capital, BlockPos obstacle) {
        if (world.getBlockState(anchor) != capital) return false;
        for (var cell : BlockPos.iterate(anchor, anchor.add(1, 1, 1))) {
            if (cell.equals(anchor)) continue;
            var state = world.getBlockState(cell);
            if (cell.equals(obstacle) ? !state.isOf(Blocks.OBSIDIAN) : !CapitalPartBlock.isOwnedBy(state, cell, anchor))
                return false;
        }
        return true;
    }

    private static void clear(ServerWorld world, BlockPos p) {
        for (var cell : BlockPos.iterate(p.add(-2,0,-2),p.add(2,6,2)))
            AxiomRegistryAudit.raw(world,cell,Blocks.AIR.getDefaultState());
        world.setBlockState(p.down(),Blocks.STONE.getDefaultState(),Block.NOTIFY_LISTENERS);
    }

    private static boolean place(ServerWorld world, BlockPos p, ItemStack template) {
        var player = world.getPlayers().get(0);
        var stack = template.copy();
        var hit = new BlockHitResult(Vec3d.ofBottomCenter(p),Direction.UP,p.down(),false);
        return stack.getItem() instanceof BlockItem item &&
                item.place(new ItemPlacementContext(player,Hand.MAIN_HAND,stack,hit)).isAccepted();
    }

    private static void check(ServerWorld world,BlockPos p,BlockState owner,Consumer<String> problem) {
        var hit = world.getBlockState(p);
        var plain = DaedalonBlockPick.pick(world,p,hit,false);
        var configured = DaedalonBlockPick.pick(world,p,hit,true);
        if (plain.getItem() != owner.getBlock().asItem() || plain.hasNbt() || configured.getItem() != plain.getItem()) {
            problem.accept("wrong ordinary/configured pick at " + p.toShortString() + " for " + owner);
            return;
        }
        var tag = configured.getSubNbt("BlockStateTag");
        for (var property : owner.getProperties()) {
            if (property == Properties.DOUBLE_BLOCK_HALF) continue;
            if (tag == null || !tag.getString(property.getName()).equals(value(owner,property)))
                problem.accept("configured pick lost " + property.getName() + " at " + p.toShortString() + " for " + owner);
        }
    }

    private static <T extends Comparable<T>> String value(BlockState state,Property<T> property) {
        return property.name(state.get(property));
    }
}
