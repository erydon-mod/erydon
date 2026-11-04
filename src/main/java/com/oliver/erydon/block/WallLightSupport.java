package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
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
        BlockState support = world.getBlockState(owner.offset(facing));
        if (!isVerticalLayer(support)) return WallLightMount.NONE;
        return WallLightMount.forLayer(facing, support.get(LayerVerticalBlock.FACING), support.get(LayerVerticalBlock.LAYERS));
    }
}
