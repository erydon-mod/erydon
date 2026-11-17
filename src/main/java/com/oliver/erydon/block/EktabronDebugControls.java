package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** A single visible diameter control; ownership coordinates and end roles stay internal. */
public final class EktabronDebugControls {
    private EktabronDebugControls() { }

    public static boolean use(PlayerEntity player, BlockState state, World world, BlockPos pos,
                              boolean update, ItemStack stick) {
        if (!player.isCreativeLevelTwoOp()) return false;
        int diameter = EktabronLayout.part(state.get(EktabronBlock.PART)).diameter();
        stick.getOrCreateSubNbt("DebugProperty").putString(Registries.BLOCK.getId(state.getBlock()).toString(), "diameter");
        if (update && !world.isClient) {
            int desired = Math.max(1, Math.min(8, diameter + (player.shouldCancelInteraction() ? -1 : 1)));
            var outcome = EktabronPlacement.resize(EktabronPlacement.access(world, player), pos, desired);
            if (outcome.status() == EktabronPlacement.Status.UNLOADED) {
                player.sendMessage(Text.translatable("message.erydon.ektabron.unloaded"), true);
                return true;
            }
            if (outcome.status() == EktabronPlacement.Status.APPLIED) diameter = desired;
        }
        if (!world.isClient) player.sendMessage(Text.translatable("message.erydon.ektabron.diameter", diameter), true);
        return true;
    }
}
