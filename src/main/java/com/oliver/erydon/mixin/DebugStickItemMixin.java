package com.oliver.erydon.mixin;

import com.oliver.erydon.block.*;
import com.oliver.erydon.compat.daedalon.CapitalDebugControls;
import com.oliver.erydon.options.OptionPolicy;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DebugStickItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// The later-applied lower-priority HEAD injection runs before the older companion's handler.
@Mixin(value = DebugStickItem.class, priority = 900)
public abstract class DebugStickItemMixin {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void erydon$controls(PlayerEntity player, BlockState state, WorldAccess world, BlockPos pos,
            boolean update, ItemStack stack, CallbackInfoReturnable<Boolean> callback) {
        if (CapitalDebugControls.handles(state)) {
            callback.setReturnValue(CapitalDebugControls.use(player, state, world, pos, update, stack));
            return;
        }
        var id = Registries.BLOCK.getId(state.getBlock());
        if (!id.getNamespace().equals("erydon")) return;
        callback.setReturnValue(player instanceof ServerPlayerEntity server && player.isCreativeLevelTwoOp()
                && server.getServerWorld() == world && OptionPolicy.editable(server, pos)
                && erydon$edit(server, state, pos, update, stack, id.toString()));
    }

    private static boolean erydon$edit(ServerPlayerEntity player, BlockState state, BlockPos pos,
                                       boolean update, ItemStack stick, String id) {
        var world = player.getServerWorld();
        boolean reverse = player.shouldCancelInteraction();
        var block = state.getBlock();
        if (block instanceof EktabronBlock)
            return EktabronDebugControls.use(player, state, world, pos, update, stick);
        if (block instanceof CorniceAssemblyBlock)
            return CorniceAssemblyDebugControls.use(player, world, pos, update, stick);
        if (block instanceof AlcoveBlock alcove) return alcove.changeWidth(player, pos, update, reverse);
        if (block instanceof ArchRomanesqueBlock arch) return arch.debugWidth(player, pos, update, reverse);
        if (block instanceof DiagonalWallBlock wall) return wall.changeSpacing(player, pos, update, reverse);

        var controls = OptionPolicy.controls(world, pos, state);
        if (controls.isEmpty()) return false;
        var selection = stick.getOrCreateSubNbt("DebugProperty");
        String previous = selection.getString(id);
        if (block instanceof ColumnBlock && ColumnComponents.turnsTogether(state)
                && previous.equals(ColumnBlock.BASE_ORIENTATION.getName()))
            previous = ColumnBlock.CAPITAL_ORIENTATION.getName();
        int index = -1;
        for (int i = 0; i < controls.size(); i++)
            if (controls.get(i).getName().equals(previous)) index = i;
        if (index < 0) index = reverse && !update ? controls.size() - 1 : 0;
        else if (!update) index = Math.floorMod(index + (reverse ? -1 : 1), controls.size());
        var property = controls.get(index);
        selection.putString(id, property.getName());
        if (update) {
            var next = OptionPolicy.cycle(world, pos, state, property, reverse);
            if (!OptionPolicy.apply(player, pos, state, next)) return false;
            state = world.getBlockState(pos);
        }
        player.sendMessage(Text.translatable(update ? "item.minecraft.debug_stick.update"
                : "item.minecraft.debug_stick.select", property.getName(), erydon$value(state, property)), true);
        return true;
    }

    private static <T extends Comparable<T>> String erydon$value(BlockState state, Property<T> property) {
        return property.name(state.get(property));
    }
}
