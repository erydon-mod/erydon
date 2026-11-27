package com.oliver.erydon.mixin.client.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.client.ErydonBlockPick;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.GeneralGameFeatures", remap = false)
abstract class PropertyPickMixin {
    @WrapOperation(method = "tryAxiomPickBlock", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/block/Block;getPickStack(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Lnet/minecraft/item/ItemStack;"))
    private static ItemStack erydon$pickStack(Block block, BlockView world, BlockPos pos, BlockState state,
                                              Operation<ItemStack> original, @Local(argsOnly = true, ordinal = 2) boolean copy) {
        return PickedBlockProperties.owns(state) ? ErydonBlockPick.pick(world, pos, state, copy)
                : original.call(block, world, pos, state);
    }

    // Both Axiom 5 and 6 test this argument after creating the stack. The carrier
    // and footprint coordinates must not overwrite the constituent's authored state.
    @ModifyVariable(method = "tryAxiomPickBlock", at = @At("LOAD"), index = 5, argsOnly = true)
    private static boolean erydon$copyRemainingProperties(boolean copy, @Local(index = 6) BlockState state) {
        return copy && !PickedBlockProperties.owns(state);
    }

    @WrapOperation(method = "tryAxiomPickBlock", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/World;getBlockEntity(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/entity/BlockEntity;"))
    private static BlockEntity erydon$skipCarrierData(World world, BlockPos pos, Operation<BlockEntity> original) {
        return world.getBlockState(pos).getBlock() instanceof CorniceAssemblyBlock ? null : original.call(world, pos);
    }
}
