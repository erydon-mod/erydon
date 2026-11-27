package com.oliver.erydon.mixin.client;

import com.oliver.erydon.block.DiagonalWallBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientWorld.class)
public abstract class GeorgianWallRedrawMixin {
    @Shadow @Final private WorldRenderer worldRenderer;

    @Inject(method = "scheduleBlockRerenderIfNeeded", at = @At("TAIL"))
    private void erydon$refreshNearbyGeorgianFlight(BlockPos pos, BlockState oldState, BlockState newState,
                                                   CallbackInfo callback) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (!erydon$extraSection(x) && !erydon$extraSection(y) && !erydon$extraSection(z)) return;
        ClientWorld world = (ClientWorld) (Object) this;
        if (!(oldState.getBlock() instanceof DiagonalWallBlock) && !(newState.getBlock() instanceof DiagonalWallBlock)
                && !(world.getBlockState(pos.up()).getBlock() instanceof DiagonalWallBlock)) return;

        // Vanilla already redraws every section touching the immediate neighbours.
        // Only schedule additional sections that can read this wall/support two cells away.
        for (int cx = (x - 2) >> 4; cx <= (x + 2) >> 4; cx++) {
            for (int cy = (y - 2) >> 4; cy <= (y + 2) >> 4; cy++) {
                for (int cz = (z - 2) >> 4; cz <= (z + 2) >> 4; cz++) {
                    if (cx < (x - 1) >> 4 || cx > (x + 1) >> 4
                            || cy < (y - 1) >> 4 || cy > (y + 1) >> 4
                            || cz < (z - 1) >> 4 || cz > (z + 1) >> 4) {
                        worldRenderer.scheduleBlockRender(cx, cy, cz);
                    }
                }
            }
        }
    }

    @Unique
    private static boolean erydon$extraSection(int coordinate) {
        int local = coordinate & 15;
        return local == 1 || local == 14;
    }
}
