package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.render.model.ModelRotation;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;

import java.util.function.BiConsumer;

final class StoneLightOcclusionLaunchChecks {
    private static final BlockPos LAMP = new BlockPos(8, 66, 8);
    private static final BlockState AIR = Blocks.AIR.getDefaultState();

    private StoneLightOcclusionLaunchChecks() {
    }

    static void run() {
        var slab = register("stone_slab", new SlabBlock(settings()));
        var diaphanes = register("white_diaphanes_slab", new SlabBlock(settings()));
        var layer = register("stone_layer", new LayerBlock(settings()));
        var multiface = register("stone_multiface", new LayerMultifaceBlock(settings()));
        var vertical = register("stone_vertical_layer", new LayerVerticalBlock(settings()));
        var slice = register("stone_slice", new HorizontalSliceBlock(settings()));
        var post = register("stone_post", new PostBlock(settings()));
        var ceiling = register("stone_ceiling", new CeilingBlock(settings()));
        var slope = register("stone_slope", new SlopeBlock(settings()));
        var shallow = register("stone_shallow", new ShallowSlopeBlock(settings(), ShallowSlopeBlock.Variant.LOWER));
        var steep = register("stone_steep", new SlopeSteepBlock(settings(), SlopeSteepBlock.Variant.LOWER));
        var ektabron = register("stone_ektabron", new EktabronBlock(settings()));

        check(AIR, Direction.UP, 13);
        check(slab.with(SlabBlock.TYPE, SlabType.TOP), Direction.UP, 0);
        check(slab.with(SlabBlock.TYPE, SlabType.BOTTOM).with(Properties.WATERLOGGED, true), Direction.DOWN, 0);
        check(diaphanes.with(SlabBlock.TYPE, SlabType.DOUBLE), Direction.UP, 13);
        check(layer.with(LayerBlock.TOP, true), Direction.UP, 0);
        check(layer.with(Properties.WATERLOGGED, true), Direction.UP, 0);
        check(multiface, Direction.EAST, 13);
        check(multiface.with(LayerMultifaceBlock.EAST, true), Direction.EAST, 0);
        check(multiface.with(LayerMultifaceBlock.EAST, true).with(LayerMultifaceBlock.WEST, true)
                .with(Properties.LAYERS, 4), Direction.UP, 0);
        check(vertical.with(LayerVerticalBlock.FACING, Direction.WEST), Direction.EAST, 0);
        check(slice, Direction.UP, 13);
        check(slice.with(Properties.LAYERS, 8), Direction.UP, 0);
        check(post, Direction.SOUTH, 13);
        check(post.with(Properties.LAYERS, 8), Direction.SOUTH, 0);
        check(ceiling, Direction.UP, 0);
        check(shallow, Direction.UP, 0);
        check(steep, Direction.UP, 13);
        check(ektabron.with(EktabronBlock.PART, EktabronLayout.partIndex(3, 0, 0)), Direction.UP, 0);
        check(ektabron.with(EktabronBlock.PART, EktabronLayout.partIndex(3, 1, 1)), Direction.UP, 13);

        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (BlockHalf half : BlockHalf.values()) {
                for (SlopeBlock.SlopeShape shape : SlopeBlock.SlopeShape.values()) {
                    var state = slope.with(SlopeBlock.FACING, facing).with(SlopeBlock.HALF, half)
                            .with(SlopeBlock.SHAPE, shape);
                    check(state, Direction.UP, 0);
                    var rotation = ModelRotation.get(half == BlockHalf.TOP ? 180 : 0,
                            SlopeOrientation.standard(facing, half, shape));
                    var faces = rotation.getDirectionTransformation();
                    int expected = StoneLightOcclusion.bit(faces.map(Direction.DOWN));
                    if (shape == SlopeBlock.SlopeShape.STRAIGHT || shape.name().startsWith("INNER")) {
                        expected |= StoneLightOcclusion.bit(faces.map(Direction.WEST));
                    }
                    if (shape.name().startsWith("INNER")) expected |= StoneLightOcclusion.bit(faces.map(Direction.SOUTH));
                    if (StoneLightOcclusion.blockedFaces(state) != expected) {
                        throw new AssertionError("Light faces differ from model rotation for " + state);
                    }
                }
            }
        }

        // Both states have the same vanilla opacity, but one closes the vertical light path.
        var tunnel = new Tunnel(slice, Direction.UP);
        expect(tunnel.sample(), 13, slice);
        var closed = slice.with(Properties.LAYERS, 8);
        closed.initShapeCache();
        if (!ChunkLightProvider.needsLightUpdate(tunnel, tunnel.barrierPos, slice, closed)) {
            throw new AssertionError("Changing only the stone boundaries did not invalidate lighting");
        }
        tunnel.change(closed);
        expect(tunnel.sample(), 0, closed);
        tunnel.change(slice);
        expect(tunnel.sample(), 13, slice);
    }

    private static Block.Settings settings() {
        return Block.Settings.copy(Blocks.STONE).nonOpaque();
    }

    private static BlockState register(String path, Block block) {
        StoneLightOcclusion.register(path, block);
        Registry.register(Registries.BLOCK, new Identifier("erydon_lighting_probe", path), block);
        return block.getDefaultState();
    }

    private static void check(BlockState state, Direction travel, int level) {
        state.initShapeCache();
        expect(new Tunnel(state, travel).sample(), level, state);
    }

    private static void expect(int actual, int expected, BlockState state) {
        if (actual != expected) throw new AssertionError(state + " transmitted " + actual + ", expected " + expected);
    }

    private static final class Tunnel implements ChunkProvider, LightSourceView {
        private final BlockPos barrierPos;
        private final BlockPos receiver;
        private final LightingProvider light = new LightingProvider(this, true, false);
        private BlockState barrier;

        Tunnel(BlockState barrier, Direction travel) {
            this.barrier = barrier;
            barrierPos = LAMP.offset(travel);
            receiver = barrierPos.offset(travel);
            light.setSectionStatus(ChunkSectionPos.from(LAMP), false);
            light.propagateLight(new ChunkPos(LAMP));
        }

        void change(BlockState state) {
            barrier = state;
            light.checkBlock(barrierPos);
        }

        int sample() {
            for (int steps = 0; light.hasUpdates(); steps++) {
                if (steps == 1_000) throw new AssertionError("Light updates did not settle");
                light.doLightUpdates();
            }
            var view = light.get(LightType.BLOCK);
            if (view.getLightLevel(LAMP) != 15) throw new AssertionError("Lamp did not light the tunnel");
            return view.getLightLevel(receiver);
        }

        @Override public BlockView getWorld() { return this; }
        @Override public LightSourceView getChunk(int x, int z) { return x == 0 && z == 0 ? this : null; }
        @Override public int getHeight() { return 384; }
        @Override public int getBottomY() { return -64; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public ChunkSkyLight getChunkSkyLight() { throw new UnsupportedOperationException("Block light only"); }
        @Override public void forEachLightSource(BiConsumer<BlockPos, BlockState> out) {
            out.accept(LAMP, Blocks.GLOWSTONE.getDefaultState());
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            if (pos.equals(LAMP)) return Blocks.GLOWSTONE.getDefaultState();
            if (pos.equals(barrierPos)) return barrier;
            if (pos.equals(receiver)) return AIR;
            return Blocks.BEDROCK.getDefaultState();
        }
    }
}
