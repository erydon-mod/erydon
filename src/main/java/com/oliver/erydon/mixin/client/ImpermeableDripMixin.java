package com.oliver.erydon.mixin.client;

import com.oliver.erydon.util.ErydonBlockTags;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla's impermeable check skips partial and empty collision shapes. */
@Mixin(ClientWorld.class)
public abstract class ImpermeableDripMixin {
    @Inject(method = "addParticle(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/particle/ParticleEffect;Z)V",
            at = @At("HEAD"), cancellable = true)
    private void erydon$suppressImpermeableDrips(BlockPos pos, BlockState state, ParticleEffect particle,
                                                boolean upperFullSquare, CallbackInfo ci) {
        if (state.isIn(ErydonBlockTags.IMPERMEABLE)) ci.cancel();
    }
}
