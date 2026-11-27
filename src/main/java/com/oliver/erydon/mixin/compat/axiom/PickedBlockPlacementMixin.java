package com.oliver.erydon.mixin.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.packets.AxiomServerboundSetBlock", remap = false)
abstract class PickedBlockPlacementMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/block/Block;onPlaced(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;)V"))
    private void erydon$restorePlacedProperties(Block block, World world, BlockPos pos, BlockState state,
                                               LivingEntity player, ItemStack stack, Operation<Void> original) {
        original.call(block, world, pos, state, player, stack);
        if (world instanceof ServerWorld server) PickedBlockProperties.restoreSettings(server, pos, stack);
    }
}
