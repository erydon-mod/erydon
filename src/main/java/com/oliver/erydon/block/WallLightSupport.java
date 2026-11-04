package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;

/** Single-cuboid vertical layers have one unambiguous mounting plane for every horizontal face. */
public final class WallLightSupport {
    private WallLightSupport() { }

    public static boolean isVerticalLayer(BlockState state) {
        return state.getBlock() instanceof LayerVerticalBlock
                || state.getBlock() instanceof LayerVerticalTranslucentBlock;
    }

    public static WallLightMount offset(BlockView world, BlockPos owner, BlockState light) {
        var facing = light.get(LightBlock.FACING);
        BlockPos supportPos = owner.offset(facing);
        BlockState support;
        if (world instanceof ServerWorld serverWorld) {
            // Lighting workers query dynamic shapes while their chunk is still
            // being prepared. A World#getBlockState read can await that same
            // chunk's lighting future and strand the integrated server.
            if (!serverWorld.getServer().isOnThread()) return WallLightMount.NONE;
            var chunk = serverWorld.getChunkManager().getWorldChunk(
                    supportPos.getX() >> 4, supportPos.getZ() >> 4);
            if (chunk == null) return WallLightMount.NONE;
            support = chunk.getBlockState(supportPos);
        } else {
            // Client chunk snapshots and bounded BlockViews do not load chunks.
            support = world.getBlockState(supportPos);
        }
        if (!isVerticalLayer(support)) return WallLightMount.NONE;
        return WallLightMount.forLayer(facing, support.get(LayerVerticalBlock.FACING), support.get(LayerVerticalBlock.LAYERS));
    }
}
