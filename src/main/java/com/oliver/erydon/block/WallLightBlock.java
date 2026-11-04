package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldView;

import java.util.concurrent.atomic.AtomicReferenceArray;

public final class WallLightBlock extends LightBlock {
    private static final AtomicReferenceArray<VoxelShape> MOUNTED_SHAPES = new AtomicReferenceArray<>(256);

    public WallLightBlock(Settings settings) {
        super(settings.dynamicBounds(), Layout.WALL);
    }

    @Override
    protected boolean usesCompactWallStateSchema() {
        return true;
    }

    @Override
    public boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        BlockState support = world.getBlockState(pos.offset(state.get(FACING)));
        return WallLightSupport.isVerticalLayer(support) || super.canPlaceAt(state, world, pos);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        VoxelShape ordinary = super.getOutlineShape(state, world, pos, context);
        WallLightMount mount = WallLightSupport.offset(world, pos, state);
        if (mount == WallLightMount.NONE) return ordinary;
        int index = state.get(STYLE).ordinal() * 128 + mount.cacheIndex();
        VoxelShape cached = MOUNTED_SHAPES.get(index);
        if (cached != null) return cached;
        MOUNTED_SHAPES.compareAndSet(index, null, ordinary.offset(mount.x(), 0, mount.z()));
        return MOUNTED_SHAPES.get(index);
    }

    @Override
    public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        // A narrow, non-opaque fixture never blocks a whole cell of light.
        // Avoid AbstractBlock's outline-based default on lighting workers.
        return 0;
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return true;
    }
}
