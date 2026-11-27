package com.oliver.erydon.mixin.compat.lithium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import net.minecraft.block.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Matches the vanilla spiral pivot exception in Lithium's movement collision path. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper", remap = false)
abstract class SpiralStairCollisionSweeperMixin {
    @ModifyReturnValue(method = "canInteractWithBlock", at = @At("RETURN"), remap = false)
    private static boolean erydon$admitSpiralPivot(boolean accepted, BlockState state, int outsideAxes) {
        return accepted || outsideAxes == 2
                && state.getBlock() instanceof StairsSpiralLargeBlock
                && state.get(StairsSpiralLargeBlock.PART) == StairsSpiralLargeBlock.Part.B;
    }
}
