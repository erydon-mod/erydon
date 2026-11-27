package com.oliver.erydon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.client.ErydonBlockPick;
import com.oliver.erydon.client.ErydonPropertyPickGesture;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftClient.class)
public abstract class CorniceAssemblyPickMixin {
    @WrapOperation(method = "doItemPick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/Block;getPickStack(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Lnet/minecraft/item/ItemStack;"))
    private ItemStack erydon$pickOriginalPart(Block block, BlockView world, BlockPos pos, BlockState state,
                                              Operation<ItemStack> original) {
        return PickedBlockProperties.owns(state) ? ErydonBlockPick.pick(world, pos, state, ErydonPropertyPickGesture.isCopying())
                : original.call(block, world, pos, state);
    }

    @WrapOperation(method = "doItemPick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/world/ClientWorld;getBlockEntity(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/entity/BlockEntity;"))
    private BlockEntity erydon$avoidCarrierNbtOnPartItem(ClientWorld world, BlockPos pos, Operation<BlockEntity> original) {
        return world.getBlockState(pos).getBlock() instanceof CorniceAssemblyBlock ? null : original.call(world, pos);
    }
}
