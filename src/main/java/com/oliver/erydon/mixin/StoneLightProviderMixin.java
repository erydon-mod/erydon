package com.oliver.erydon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oliver.erydon.block.StoneLightOcclusion;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkLightProvider.class)
abstract class StoneLightProviderMixin {
    @ModifyReturnValue(method = "needsLightUpdate", at = @At("RETURN"))
    private static boolean erydon$checkChangedFaces(boolean original, BlockView world, BlockPos pos,
                                                    BlockState previous, BlockState next) {
        return original || (previous != next
                && StoneLightOcclusion.blockedFaces(previous) != StoneLightOcclusion.blockedFaces(next));
    }

    @ModifyReturnValue(method = "isTrivialForLighting", at = @At("RETURN"))
    private static boolean erydon$keepDirectionalState(boolean trivial, BlockState state) {
        return trivial && !StoneLightOcclusion.canOcclude(state);
    }

    @Inject(method = "getOpaqueShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/util/math/Direction;)Lnet/minecraft/util/shape/VoxelShape;",
            at = @At("HEAD"), cancellable = true)
    private static void erydon$directionalShape(BlockView world, BlockPos pos, BlockState state,
                                                Direction face, CallbackInfoReturnable<VoxelShape> result) {
        if (StoneLightOcclusion.blocksFace(state, face)) {
            result.setReturnValue(VoxelShapes.fullCube());
        }
    }

    @Inject(method = "getRealisticOpacity", at = @At("HEAD"), cancellable = true)
    private static void erydon$directionalOpacity(BlockView world, BlockState fromState, BlockPos fromPos,
                                                  BlockState toState, BlockPos toPos, Direction direction,
                                                  int opacity, CallbackInfoReturnable<Integer> result) {
        if (StoneLightOcclusion.blocksPassage(fromState, toState, direction)) {
            result.setReturnValue(16);
        }
    }
}
