package com.oliver.erydon.mixin.client.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.client.compat.axiom.AxiomRegionSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.block.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.utils.RegionHelper")
abstract class AuthoredRegionMixin {
    @WrapOperation(method = {"lambda$pushBlockRegionChangeWithNBT$14", "lambda$pushPositionSetRegionChangeWithNBT$20"},
            remap = false, at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/block/BlockState;hasBlockEntity()Z"))
    private static boolean erydon$includeCustomData(BlockState state, Operation<Boolean> original) {
        return original.call(state) || AxiomRegionSettings.captures(state.getBlock());
    }

    @WrapOperation(method = "lambda$pushPositionSetRegionChange$17", remap = false,
            at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/block/BlockState;hasBlockEntity()Z"))
    private static boolean erydon$rememberFilledControls(BlockState old, Operation<Boolean> original,
            @Local(argsOnly = true) Long2ObjectMap<List<Object>> requests,
            @Local(name = "wcx") int wcx, @Local(name = "wcy") int wcy, @Local(name = "wcz") int wcz,
            @Local(name = "x") int x, @Local(name = "y") int y, @Local(name = "z") int z) {
        if (original.call(old)) return true;
        if (AxiomRegionSettings.captures(old.getBlock())) {
            AxiomRegionSettings.queueUndo(requests, wcx + x, wcy + y, wcz + z);
        }
        return false;
    }
}
