package com.oliver.erydon.mixin;

import com.oliver.erydon.block.CopingRaycast;
import com.oliver.erydon.block.CorniceRaycast;
import com.oliver.erydon.block.LoadedInteractionView;
import com.oliver.erydon.block.OverhangingPartRaycast;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.RaycastContext;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.block.BlockState;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockView.class)
public interface CopingRaycastMixin {
    @ModifyReturnValue(method="raycastBlock",at=@At("RETURN"))
    default BlockHitResult erydon$targetCoping(BlockHitResult original,Vec3d start,Vec3d end,BlockPos pos,VoxelShape shape,BlockState state) {
        BlockView view = LoadedInteractionView.of((BlockView)this);
        if (view == net.minecraft.world.EmptyBlockView.INSTANCE) return original;
        BlockHitResult cap = CopingRaycast.closest(view,start,end,pos,state,original);
        return CorniceRaycast.closest(view,start,end,pos,state,cap);
    }
    @WrapOperation(method = "method_17743", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/BlockView;raycastBlock(Lnet/minecraft/util/math/Vec3d;Lnet/minecraft/util/math/Vec3d;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/shape/VoxelShape;Lnet/minecraft/block/BlockState;)Lnet/minecraft/util/hit/BlockHitResult;"))
    default BlockHitResult erydon$targetOverhangingParts(BlockView view, Vec3d start, Vec3d end, BlockPos cell,
            VoxelShape shape, BlockState state, Operation<BlockHitResult> original, @Local(argsOnly = true) RaycastContext context) {
        BlockHitResult hit = original.call(view, start, end, cell, shape, state);
        if (shape == VoxelShapes.fullCube() && hit != null && hit.getBlockPos().equals(cell)) return hit;
        return OverhangingPartRaycast.closest(view, context, cell, state, hit);
    }
}
