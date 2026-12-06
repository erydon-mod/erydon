package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

public class CircularPilasterBlock extends ColumnBlock {
    /** Outward normal of the curved front, independent of the two trim orientations. */
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;

    public CircularPilasterBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(FACING);
    }

    @Override
    protected boolean stacksWith(BlockState anchor, BlockState candidate) {
        return candidate.isOf(this) && candidate.get(FACING) == anchor.get(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        BlockPos pos = ctx.getBlockPos();
        BlockState below = ctx.getWorld().getBlockState(pos.down());
        BlockState above = ctx.getWorld().getBlockState(pos.up());
        Direction front = ctx.getSide();
        boolean fromAbove = front == Direction.DOWN;
        if (front.getAxis() == Direction.Axis.Y) {
            BlockState source = fromAbove ? above : below;
            if (!source.isOf(this)) source = fromAbove ? below : above;
            front = source.isOf(this) ? source.get(FACING) : ctx.getHorizontalPlayerFacing().getOpposite();
        }
        return placementBetween(getDefaultState().with(FACING, front), below, above, fromAbove);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return rotate(state, mirror.getRotation(state.get(FACING)));
    }

    // Use the same virtual authoredShape hook as outline, collision and part raycast.
    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return authoredShape(state);
    }
}
