package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class WallLightBlock extends LightBlock {
    public WallLightBlock(Settings settings) {
        super(settings, Layout.WALL);
    }

    @Override
    protected boolean usesCompactWallStateSchema() {
        return true;
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
        var held = player.getStackInHand(hand);
        var lightItem = asItem();
        if (hand == Hand.MAIN_HAND && held.isEmpty() && player.getStackInHand(Hand.OFF_HAND).isOf(lightItem)) {
            return ActionResult.PASS;
        }
        if (!held.isOf(lightItem)) return super.onUse(state, world, pos, player, hand, hit);
        if (player.shouldCancelInteraction()) return ActionResult.PASS;
        if (!world.isClient) world.setBlockState(pos, state.cycle(STYLE), NOTIFY_ALL);
        return ActionResult.SUCCESS;
    }
}
