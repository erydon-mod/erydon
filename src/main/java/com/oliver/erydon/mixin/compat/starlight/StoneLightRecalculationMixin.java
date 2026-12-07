package com.oliver.erydon.mixin.compat.starlight;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.block.StoneLightOcclusion;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = {"ca.spottedleaf.starlight.common.light.BlockStarLightEngine",
        "ca.spottedleaf.starlight.common.light.SkyStarLightEngine"}, remap = false)
abstract class StoneLightRecalculationMixin {
    @WrapOperation(method = "calculateLightValue", require = 2,
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/block/BlockState;getCullingFace(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/math/Direction;)Lnet/minecraft/util/shape/VoxelShape;"))
    private VoxelShape erydon$directionalShape(BlockState state, BlockView world, BlockPos pos,
                                                Direction face, Operation<VoxelShape> original) {
        return StoneLightOcclusion.blocksFace(state, face) ? VoxelShapes.fullCube()
                : original.call(state, world, pos, face);
    }

    // During recalculation a transparent neighbour can still meet a blocked face of the centre cell.
    @ModifyExpressionValue(method = "calculateLightValue", remap = false,
            at = @At(value = "INVOKE", ordinal = 1,
                    target = "Lca/spottedleaf/starlight/common/blockstate/ExtendedAbstractBlockState;isConditionallyFullOpaque()Z"))
    private boolean erydon$checkCentreFace(boolean original, @Local(index = 9) BlockState centre) {
        return original || (centre != null && StoneLightOcclusion.canOcclude(centre));
    }
}
