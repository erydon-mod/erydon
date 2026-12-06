package com.oliver.erydon.block;

import com.oliver.erydon.ErydonConfig;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

public final class BrazierBlock extends Block implements ConfigurableLuminance {

    private static final FireVesselShapes SHAPES = FireVesselShapes.load("brazier");
    private static final VoxelShape CULLING = Block.createCuboidShape(.5, 0, .5, 15.5, 18.5, 15.5);

    public BrazierBlock(Settings settings) {
        super(settings);
    }

    public static int luminance(BlockState state) {
        return ErydonConfig.brazierLightLevel();
    }

    @Override
    public int configuredLuminance(BlockState state) {
        return luminance(state);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES.outline();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES.body();
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return CULLING;
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }
}
