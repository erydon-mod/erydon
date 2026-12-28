package com.oliver.erydon.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

public class StoneFaceCullingTest {
    /** Run after Fabric has bootstrapped the actual Minecraft block states. */
    @SuppressWarnings("deprecation")
    public static void verifyPlacedStates() {
        List<BlockState> states = new ArrayList<>();
        for (Block block : List.of(new LayerBlock(AbstractBlock.Settings.create()),
                new LayerVerticalBlock(AbstractBlock.Settings.create()), new PostBlock(AbstractBlock.Settings.create()),
                new VerticalSliceBlock(AbstractBlock.Settings.create()), new HorizontalSliceBlock(AbstractBlock.Settings.create()))) {
            states.addAll(block.getStateManager().getStates());
        }
        boolean enabled = Boolean.parseBoolean(System.getProperty("erydon.perf.stoneFaceCulling", "true"));
        BlockState glass = new DiaphanesBlock.Layer(AbstractBlock.Settings.create(), Blocks.GLASS)
                .getDefaultState().with(LayerBlock.LAYERS, 8);
        int joins = 0;
        for (BlockState from : states) {
            VoxelShape shape = from.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            for (Direction side : Direction.values()) {
                assertFalse(from.getBlock().isSideInvisible(from, glass, side));
                for (BlockState to : states) {
                    VoxelShape other = to.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                    assertEquals(enabled && VoxelShapes.isSideCovered(shape, other, side),
                            from.getBlock().isSideInvisible(from, to, side),
                            () -> from + " facing " + side + " against " + to);
                    joins++;
                }
            }
        }
        System.out.println("ERYDON_STONE_JOINS_OK states=" + states.size() + " joins=" + joins + " enabled=" + enabled);
    }

    @Test
    void everyCuboidJoinMatchesMinecraftFaceCoverage() {
        List<VoxelShape> shapes = new ArrayList<>();
        for (int depth = 1; depth <= 8; depth++) {
            double d = depth / 8.0;
            double inset = (1 - d) / 2;
            // All three post axes.
            shapes.add(VoxelShapes.cuboid(inset, 0, inset, 1-inset, 1, 1-inset));
            shapes.add(VoxelShapes.cuboid(0, inset, inset, 1, 1-inset, 1-inset));
            shapes.add(VoxelShapes.cuboid(inset, inset, 0, 1-inset, 1-inset, 1));
            for (double x : new double[]{0, 1-d}) {
                // Horizontal and vertical layers (including half slabs).
                shapes.add(VoxelShapes.cuboid(x, 0, 0, x+d, 1, 1));
                shapes.add(VoxelShapes.cuboid(0, x, 0, 1, x+d, 1));
                shapes.add(VoxelShapes.cuboid(0, 0, x, 1, 1, x+d));
                for (double z : new double[]{0, 1-d}) {
                    // Vertical and horizontal slices at each corner.
                    shapes.add(VoxelShapes.cuboid(x, 0, z, x+d, 1, z+d));
                    shapes.add(VoxelShapes.cuboid(x, z, 0, x+d, z+d, 1));
                    shapes.add(VoxelShapes.cuboid(0, x, z, 1, x+d, z+d));
                }
            }
        }
        for (VoxelShape from : shapes) {
            for (VoxelShape to : shapes) {
                for (Direction side : Direction.values()) {
                    assertEquals(VoxelShapes.isSideCovered(from, to, side),
                            StoneFaceCulling.covered(from, to, side),
                            () -> from + " facing " + side + " against " + to);
                }
            }
        }
    }
}
