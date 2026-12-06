package com.oliver.erydon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.block.ArchitecturalPartRaycast;
import com.oliver.erydon.block.OverhangingPartRaycast;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.BlockView;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.CollisionView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Admit only families with actual occupied geometry in the engine's edge or corner cells. */
@Mixin(BlockCollisionSpliterator.class)
abstract class SpiralStairCollisionIteratorMixin {
    @Shadow @Final private Box box;
    @Shadow @Final private BlockPos.Mutable pos;
    @Shadow @Final private CollisionView world;
    @Shadow private BlockView getChunk(int x, int z) { throw new AssertionError(); }

    @ModifyExpressionValue(method = "computeNext", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CuboidBlockIterator;getEdgeCoordinatesCount()I"))
    private int erydon$admitArchitecturalCorner(int axes, @Local(ordinal = 0) int x,
                                         @Local(ordinal = 1) int y, @Local(ordinal = 2) int z) {
        if (axes != 3 || !OverhangingPartRaycast.withinCornerHeight(y, box)) return axes;
        BlockView chunk;
        if (world instanceof ServerWorld server) {
            if (!server.getServer().isOnThread()) return axes;
            // The vanilla iterator's getChunkAsView can wait even with create=false.
            chunk = server.getChunkManager().getWorldChunk(x >> 4, z >> 4);
        } else {
            chunk = getChunk(x, z);
        }
        if (chunk == null || !ArchitecturalPartRaycast.mayCollideAtCorner(chunk.getBlockState(pos.set(x, y, z)))) return axes;
        // The existing two-axis test below then passes only this owner's real collision to vanilla.
        return 2;
    }

    @WrapOperation(method = "computeNext", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockState;isOf(Lnet/minecraft/block/Block;)Z"))
    private boolean erydon$admitOverhangingPart(BlockState state, Block tested, Operation<Boolean> original) {
        return original.call(state, tested) || tested == Blocks.MOVING_PISTON
                && OverhangingPartRaycast.mayCollideDiagonally(state);
    }
}
