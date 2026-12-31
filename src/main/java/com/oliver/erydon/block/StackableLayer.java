package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.Waterloggable;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** Layer blocks apply copied properties on fresh placement and preserve the target when stacking. */
public interface StackableLayer extends Waterloggable {
    static @Nullable Direction singleVerticalFace(BlockState state) {
        var block = state.getBlock();
        if (block instanceof LayerVerticalBlock || block instanceof LayerVerticalTranslucentBlock) {
            return state.get(LayerVerticalBlock.FACING);
        }
        return block instanceof LayerMultifaceBlock ? LayerMultifaceBlock.singleVerticalFace(state) : null;
    }

    /** The multiface variant reserves sneak for its only way to thicken all faces. */
    static boolean placeSeparately(ItemPlacementContext context) {
        return context.getPlayer() != null && context.getPlayer().isSneaking();
    }

    static boolean canThickenClickedLayer(BlockState state, ItemPlacementContext context) {
        // The placement context also queries the adjacent cell when the original hit cannot be replaced.
        return context.canReplaceExisting() && context.getStack().isOf(state.getBlock().asItem())
                && state.get(Properties.LAYERS) < 8;
    }
}
