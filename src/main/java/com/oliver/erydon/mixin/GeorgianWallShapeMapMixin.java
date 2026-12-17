package com.oliver.erydon.mixin;

import com.oliver.erydon.block.DiagonalWallBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.WallBlock;
import net.minecraft.util.shape.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

@Mixin(WallBlock.class)
public abstract class GeorgianWallShapeMapMixin {
    // The only readers of these two maps are WallBlock's outline and collision
    // methods. Georgian walls override both to account for slopes and diagonals.
    @Inject(method = "getShapeMap", at = @At("HEAD"), cancellable = true, require = 0)
    private void erydon$skipUnusedWallShapes(CallbackInfoReturnable<Map<BlockState, VoxelShape>> callback) {
        if (((Object) this).getClass() == DiagonalWallBlock.class) {
            callback.setReturnValue(Map.of());
        }
    }
}
