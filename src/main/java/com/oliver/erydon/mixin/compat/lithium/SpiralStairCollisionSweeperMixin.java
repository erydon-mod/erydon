package com.oliver.erydon.mixin.compat.lithium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.block.ArchitecturalPartRaycast;
import com.oliver.erydon.block.OverhangingPartRaycast;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.Box;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Mirror the narrowly scoped vanilla edge/corner exceptions in Lithium's section sweeper. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper", remap = false)
abstract class SpiralStairCollisionSweeperMixin {
    @Shadow(remap = false) @Final private Box box;

    // Lithium skips three-axis candidates before it reads their block. Only inspect a
    // corner when a stock crest or arch could overlap the query at this exact height.
    @ModifyConstant(method = "computeNext", constant = @Constant(intValue = 3), remap = false, require = 1, allow = 1)
    private int erydon$allowArchitecturalCornerLookup(int limit, @Local(ordinal = 1) int y, @Local(ordinal = 3) int axes) {
        return axes == 3 && OverhangingPartRaycast.withinCornerHeight(y, box) ? 4 : limit;
    }

    @ModifyReturnValue(method = "canInteractWithBlock", at = @At("RETURN"), remap = false)
    private static boolean erydon$admitOverhangingPart(boolean accepted, BlockState state, int outsideAxes) {
        if (outsideAxes == 3) return ArchitecturalPartRaycast.mayCollideAtCorner(state);
        return accepted || outsideAxes == 2
                && OverhangingPartRaycast.mayCollideDiagonally(state);
    }
}
