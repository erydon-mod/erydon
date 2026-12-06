package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.Block;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;

/** Single-cuboid vertical layers have one unambiguous mounting plane for every horizontal face. */
public final class WallLightSupport {
    private WallLightSupport() { }

    static boolean isLayer(Block block) {
        return block instanceof LayerVerticalBlock || block instanceof LayerVerticalTranslucentBlock
                || block instanceof LayerMultifaceBlock;
    }

    public static WallLightMount offset(BlockView world, BlockPos owner, BlockState light) {
        if (world == EmptyBlockView.INSTANCE) return WallLightMount.NONE;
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
        Direction layerFacing = StackableLayer.singleVerticalFace(support);
        return layerFacing == null ? WallLightMount.NONE
                : WallLightMount.forLayer(facing, layerFacing, support.get(LayerVerticalBlock.LAYERS));
    }
}
