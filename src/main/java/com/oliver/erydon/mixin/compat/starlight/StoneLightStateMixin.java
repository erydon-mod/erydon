package com.oliver.erydon.mixin.compat.starlight;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oliver.erydon.block.StoneLightOcclusion;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractBlock.AbstractBlockState.class)
abstract class StoneLightStateMixin {
    @Dynamic("Added by Starlight")
    @ModifyReturnValue(method = "isConditionallyFullOpaque", at = @At("RETURN"), remap = false)
    private boolean erydon$testDirectionalOpacity(boolean original) {
        return original || StoneLightOcclusion.canOcclude((BlockState) (Object) this);
    }

    @Dynamic("Added by Starlight")
    @ModifyReturnValue(method = "getOpacityIfCached", at = @At("RETURN"), remap = false)
    private int erydon$keepDirectionalState(int original) {
        return original >= 0 && StoneLightOcclusion.canOcclude((BlockState) (Object) this) ? -1 : original;
    }
}
