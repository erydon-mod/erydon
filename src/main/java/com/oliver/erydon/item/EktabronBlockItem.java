package com.oliver.erydon.item;

import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronPlacement;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.event.GameEvent;

/** A top/bottom click assembles a whole fitted layer; sneaking starts an independent seed. */
public final class EktabronBlockItem extends ErydonBlockItem {
    public EktabronBlockItem(Block block, Settings settings) { super(block, settings); }

    @Override public ActionResult useOnBlock(ItemUsageContext context) {
        var world = context.getWorld();
        BlockPos hit = context.getBlockPos();
        PlayerEntity player = context.getPlayer();
        BlockState selected = world.getBlockState(hit);
        if (!selected.isOf(getBlock()) || context.getSide().getAxis() != Direction.Axis.Y
                || (player != null && player.isSneaking())) return super.useOnBlock(context);
        if (world.isClient) return ActionResult.SUCCESS;
        var access = EktabronPlacement.access(world, player);
        var plan = EktabronPlacement.planAddLayer(access, hit, context.getSide());
        if (plan.status() == EktabronPlacement.Status.UNLOADED) {
            if (player != null) player.sendMessage(Text.translatable("message.erydon.ektabron.unloaded"), true);
            return ActionResult.FAIL;
        }
        if (plan.created() == 0 || plan.status() != EktabronPlacement.Status.APPLIED) return ActionResult.CONSUME;
        ItemStack held = context.getStack();
        boolean creative = player != null && player.getAbilities().creativeMode;
        if (!creative && available(player, held) < plan.created()) {
            if (player != null) player.sendMessage(Text.translatable("message.erydon.ektabron.items", plan.created()), true);
            return ActionResult.FAIL;
        }
        var outcome = plan.apply(access);
        if (!outcome.success()) return ActionResult.FAIL;
        BlockPos placed = plan.changes().stream().filter(c -> !c.before().isOf(getBlock()) && c.after().isOf(getBlock()))
                .findFirst().orElseThrow().pos();
        if (player instanceof ServerPlayerEntity serverPlayer) Criteria.PLACED_BLOCK.trigger(serverPlayer, placed, held);
        if (!creative) consume(player, held, plan.created());
        if (player != null) player.incrementStat(Stats.USED.getOrCreateStat(this));
        var sound = getBlock().getDefaultState().getSoundGroup();
        world.playSound(null, placed, sound.getPlaceSound(), SoundCategory.BLOCKS,
                (sound.getVolume() + 1) / 2, sound.getPitch() * .8f);
        world.emitGameEvent(GameEvent.BLOCK_PLACE, placed, GameEvent.Emitter.of(player, world.getBlockState(placed)));
        return ActionResult.CONSUME;
    }

    private int available(PlayerEntity player, ItemStack held) {
        int count = held.getCount();
        if (player != null) for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack != held && stack.isOf(this)) count += stack.getCount();
        }
        return count;
    }

    private void consume(PlayerEntity player, ItemStack held, int count) {
        int fromHand = Math.min(count, held.getCount());
        held.decrement(fromHand);
        count -= fromHand;
        if (player != null) for (int i = 0; i < player.getInventory().size() && count > 0; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack == held || !stack.isOf(this)) continue;
            int take = Math.min(count, stack.getCount());
            stack.decrement(take);
            count -= take;
        }
        if (count != 0) throw new IllegalStateException("Ektabron placement inventory changed during synchronous edit");
    }
}
