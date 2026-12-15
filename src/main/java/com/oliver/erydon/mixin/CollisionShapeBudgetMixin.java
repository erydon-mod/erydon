package com.oliver.erydon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.CollisionShapeBudget;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractBlock.AbstractBlockState.class)
abstract class CollisionShapeBudgetMixin {
    // The two-argument overload can return vanilla's cached shape directly.
    @ModifyReturnValue(method = {
            "getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/util/shape/VoxelShape;",
            "getCollisionShape(Lnet/minecraft/world/BlockView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/ShapeContext;)Lnet/minecraft/util/shape/VoxelShape;"
    }, at = @At("RETURN"))
    private VoxelShape erydon$limitCollision(VoxelShape shape) {
        if (shape == VoxelShapes.empty() || shape == VoxelShapes.fullCube()) return shape;
        BlockState state = (BlockState) (Object) this;
        if (!Erydon.MOD_ID.equals(Registries.BLOCK.getId(state.getBlock()).getNamespace())) return shape;
        return CollisionShapeBudget.limit(shape);
    }
}
