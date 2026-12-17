package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.util.math.Direction;

/** Adjacent forms share the cube instance as their material key. */
public final class DiaphanesBlock extends Block {
    public DiaphanesBlock(Settings settings) {
        super(settings);
    }

    @Override
    public boolean isSideInvisible(BlockState state, BlockState neighborState, Direction direction) {
        return hidden(this, state, neighborState, direction);
    }

    public static final class Slab extends SlabBlock {
        private final Block material;

        public Slab(Settings settings, Block material) {
            super(settings);
            this.material = material;
        }

        @Override
        public boolean isSideInvisible(BlockState state, BlockState neighbor, Direction side) {
            return hidden(material, state, neighbor, side);
        }
    }

    public static final class Layer extends LayerBlock {
        private final Block material;

        public Layer(Settings settings, Block material) {
            super(settings);
            this.material = material;
        }

        @Override
        public boolean isSideInvisible(BlockState state, BlockState neighbor, Direction side) {
            return hidden(material, state, neighbor, side);
        }
    }

    public static final class Vertical extends LayerVerticalTranslucentBlock {
        private final Block material;

        public Vertical(Settings settings, Block material) {
            super(settings);
            this.material = material;
        }

        @Override
        public boolean isSideInvisible(BlockState state, BlockState neighbor, Direction side) {
            return hidden(material, state, neighbor, side);
        }
    }

    private static boolean hidden(Block material, BlockState state, BlockState neighbor, Direction side) {
        Block other = neighbor.getBlock();
        if (other != material && !(other instanceof Slab slab && slab.material == material)
                && !(other instanceof Layer layer && layer.material == material)
                && !(other instanceof Vertical vertical && vertical.material == material)) {
            return false;
        }
        return Join.covered(anchor(state), depth(state), anchor(neighbor), depth(neighbor), side);
    }

    private static Direction anchor(BlockState state) {
        if (state.getBlock() instanceof Vertical) return state.get(Vertical.FACING);
        if (state.getBlock() instanceof Layer) return state.get(Layer.TOP) ? Direction.UP : Direction.DOWN;
        if (state.getBlock() instanceof Slab && state.get(Slab.TYPE) == SlabType.TOP) return Direction.UP;
        return Direction.DOWN;
    }

    private static int depth(BlockState state) {
        if (state.getBlock() instanceof Vertical) return state.get(Vertical.LAYERS);
        if (state.getBlock() instanceof Layer) return state.get(Layer.LAYERS);
        if (state.getBlock() instanceof Slab && state.get(Slab.TYPE) != SlabType.DOUBLE) return 4;
        return 8;
    }

    static final class Join {
        // Depth is in eighths. First require contact, then full coverage of the source face.
        static boolean covered(Direction anchor, int depth, Direction otherAnchor, int otherDepth, Direction side) {
            if (depth < 8 && anchor == side.getOpposite()) return false;
            if (otherDepth < 8 && otherAnchor == side) return false;
            if (otherDepth == 8 || otherAnchor == side.getOpposite()) return true;
            return anchor == otherAnchor && depth <= otherDepth;
        }
    }
}
