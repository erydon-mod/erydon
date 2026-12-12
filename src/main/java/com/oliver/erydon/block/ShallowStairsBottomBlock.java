package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.state.property.Properties;

public class ShallowStairsBottomBlock extends ShallowStairsBlockBase {

    public ShallowStairsBottomBlock(BlockState baseBlockState, Settings settings) {
        super(baseBlockState, settings);
        setDefaultState(getDefaultState()
                .with(Properties.BLOCK_HALF, BlockHalf.BOTTOM)
                .with(Properties.WATERLOGGED, false));
    }

    @Override
    protected boolean isTopHalf() { return false; }
}
