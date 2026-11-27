package com.oliver.erydon.mixin.client.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.state.AuthoredBlockSettings;
import net.minecraft.block.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.clipboard.Placement")
abstract class AuthoredPlacementMixin {
    @WrapOperation(method = "startPlacement(Lnet/minecraft/util/math/BlockPos;Lcom/moulberry/axiom/world_modification/BlockBuffer;Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockState;hasBlockEntity()Z"))
    private boolean erydon$keepCustomSettings(BlockState state, Operation<Boolean> original) {
        return original.call(state) || AuthoredBlockSettings.supports(state.getBlock());
    }
}
