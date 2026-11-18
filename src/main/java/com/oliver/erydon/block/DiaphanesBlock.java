package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.Direction;

/** Keeps the existing stone-glass behaviour while removing hidden same-material cube faces. */
public final class DiaphanesBlock extends Block {
    public DiaphanesBlock(Settings settings) {
        super(settings);
    }

    @Override
    public boolean isSideInvisible(BlockState state, BlockState neighborState, Direction direction) {
        return neighborState.isOf(this) || super.isSideInvisible(state, neighborState, direction);
    }
}
