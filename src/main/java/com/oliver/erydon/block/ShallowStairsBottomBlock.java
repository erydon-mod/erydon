package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

public class ShallowStairsBottomBlock extends ShallowStairsBlockBase {

    public ShallowStairsBottomBlock(BlockState baseBlockState, Settings settings) {
        super(baseBlockState, settings);
        setDefaultState(getDefaultState()
                .with(Properties.BLOCK_HALF, BlockHalf.BOTTOM)
                .with(Properties.WATERLOGGED, false));
    }

    @Override
    protected boolean isTopHalf() { return false; }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getOutlineShape(state, world, pos, context);
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        // Both horizontal reflections reverse handedness, even if the facing stays the same.
        StairShape shape = switch (state.get(SHAPE)) {
            case INNER_LEFT -> StairShape.INNER_RIGHT;
            case INNER_RIGHT -> StairShape.INNER_LEFT;
            case OUTER_LEFT -> StairShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairShape.OUTER_LEFT;
            case STRAIGHT -> StairShape.STRAIGHT;
        };
        return state.with(FACING, mirror.apply(state.get(FACING))).with(SHAPE, shape);
    }
}
