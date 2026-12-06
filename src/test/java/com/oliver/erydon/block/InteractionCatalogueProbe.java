package com.oliver.erydon.block;

import com.oliver.erydon.ModBlocks;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.StreamSupport;

/** Standalone headless sweep. Multi-cell behaviour is tested using the individual family fixtures. */
public final class InteractionCatalogueProbe implements PreLaunchEntrypoint {
    private static final BlockPos ORIGIN = new BlockPos(0, 64, 0);
    private static final class IsolatedCell implements BlockView {
        BlockState state;
        public BlockState getBlockState(BlockPos pos) { return ORIGIN.equals(pos) ? state : Blocks.AIR.getDefaultState(); }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public int getHeight() { return 384; }
        public int getBottomY() { return -64; }
    }

    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            ModBlocks.registerModBlocks();
            sweep();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void sweep() throws Exception {
        IsolatedCell view = new IsolatedCell();
        ShapeContext context = ShapeContext.absent();
        var blocks = StreamSupport.stream(Registries.BLOCK.spliterator(), false)
                .filter(block -> Registries.BLOCK.getId(block).getNamespace().equals("erydon"))
                .sorted(Comparator.comparing(Registries.BLOCK::getId)).toList();
        if (blocks.isEmpty()) throw new AssertionError("Empty ERYDON block registry");
        long total = 0;
        Path output = Path.of("interaction-catalogue.tsv");
        try (BufferedWriter report = Files.newBufferedWriter(output)) {
            report.write("block\timplementation\tstates\tempty_outline\tempty_collision\tempty_side_override\toutline_beyond_cell\n");
            for (Block block : blocks) {
                Identifier id = Registries.BLOCK.getId(block);
                int emptyOutline = 0, emptyCollision = 0, emptySideOverride = 0, outside = 0;
                var states = block.getStateManager().getStates();
                for (BlockState state : states) {
                    view.state = state;
                    try {
                        Box outline = bounds(state.getOutlineShape(view, ORIGIN, context));
                        if (outline == null) emptyOutline++;
                        else if (extendsOutside(outline)) outside++;
                        if (bounds(state.getCollisionShape(view, ORIGIN, context)) == null) emptyCollision++;
                        if (bounds(state.getRaycastShape(view, ORIGIN)) == null) emptySideOverride++;
                    } catch (RuntimeException | AssertionError failure) {
                        throw new AssertionError("Invalid shape in " + state, failure);
                    }
                }
                report.write(id + "\t" + block.getClass().getName() + "\t" + states.size() + "\t" + emptyOutline
                        + "\t" + emptyCollision + "\t" + emptySideOverride + "\t" + outside + "\n");
                total += states.size();
            }
        }
        System.out.println("ERYDON_INTERACTION_CATALOGUE_OK blocks=" + blocks.size() + " states=" + total
                + " report=" + output.toAbsolutePath());
    }

    private static Box bounds(VoxelShape shape) {
        if (shape.isEmpty()) return null;
        Box b = shape.getBoundingBox();
        if (!Double.isFinite(b.minX) || !Double.isFinite(b.minY) || !Double.isFinite(b.minZ)
                || !Double.isFinite(b.maxX) || !Double.isFinite(b.maxY) || !Double.isFinite(b.maxZ)
                || b.minX >= b.maxX || b.minY >= b.maxY || b.minZ >= b.maxZ)
            throw new AssertionError("Invalid non-empty bounds " + b);
        return b;
    }

    private static boolean extendsOutside(Box b) {
        return b.minX < -1e-6 || b.minY < -1e-6 || b.minZ < -1e-6
                || b.maxX > 1 + 1e-6 || b.maxY > 1 + 1e-6 || b.maxZ > 1 + 1e-6;
    }
}
