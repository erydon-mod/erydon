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

/** Cover both the block below a fluid and the waterlogged block holding it. */
@Mixin(ClientWorld.class)
public abstract class ImpermeableDripMixin {
    @Inject(method = "addParticle(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/particle/ParticleEffect;Z)V",
            at = @At("HEAD"), cancellable = true)
    private void erydon$suppressImpermeableDrips(BlockPos pos, BlockState state, ParticleEffect particle,
                                                boolean upperFullSquare, CallbackInfo ci) {
        // Vanilla passes the block BELOW the fluid to this helper. For a
        // waterlogged slab that can be air, so checking only state allows a
        // particle to escape directly from the impermeable slab's underside.
        if (state.isIn(ErydonBlockTags.IMPERMEABLE)
                || ((ClientWorld) (Object) this).getBlockState(pos.up()).isIn(ErydonBlockTags.IMPERMEABLE)) {
            ci.cancel();
        }
    }
}
