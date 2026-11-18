package com.oliver.erydon.block;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Actual Minecraft face-visibility checks; exits before client/window/world initialization. */
public final class DiaphanesJoinLaunchProbe implements PreLaunchEntrypoint {
    private static final List<String> MATERIALS = List.of("borealis", "gelastrum", "mielonyx", "selenephos");

    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run() throws Exception {
        Path source = Path.of(System.getProperty("erydon.diaphanes.sourceRoot"));
        String registrations = Files.readString(source.resolve("src/main/java/com/oliver/erydon/ModBlocks.java"));
        List<Block> cubes = new ArrayList<>();
        List<BlockState> controls = new ArrayList<>(List.of(Blocks.AIR.getDefaultState(),
                Blocks.GLASS.getDefaultState(), Blocks.STONE.getDefaultState()));
        for (String material : MATERIALS) {
            String name = material + "_diaphanes";
            Pattern registration = Pattern.compile("registerBlock\\(\"" + name + "_block\",\\s*"
                    + "new DiaphanesBlock\\(AbstractBlock.Settings.copy\\("
                    + name.toUpperCase(java.util.Locale.ROOT) + "\\)\\)\\)");
            require(registration.matcher(registrations).find(), "Production registration lost Diaphanes culling: " + name);
            cubes.add(register(name + "_block", new DiaphanesBlock(Block.Settings.copy(Blocks.GLASS_PANE))));
            controls.addAll(register(name, new PaneBlock(Block.Settings.copy(Blocks.GLASS_PANE)))
                    .getStateManager().getStates());
            controls.addAll(register(name + "_slab", new SlabBlock(Block.Settings.copy(Blocks.GLASS_PANE)))
                    .getStateManager().getStates());
            controls.addAll(register(name + "_layer", new LayerBlock(Block.Settings.copy(Blocks.GLASS_PANE)))
                    .getStateManager().getStates());
            controls.addAll(register(name + "_layer_vertical", new LayerVerticalTranslucentBlock(Block.Settings.copy(Blocks.GLASS_PANE)))
                    .getStateManager().getStates());
        }
        Block baseline = register("generic_control", new Block(Block.Settings.copy(Blocks.GLASS_PANE)));
        View view = new View();
        int hidden = 0, retained = 0, thinControls = 0;
        for (Block cube : cubes) {
            BlockState state = cube.getDefaultState();
            for (BlockPos pos : List.of(new BlockPos(15, 64, 15), new BlockPos(-16, 64, -16))) {
                for (Direction direction : Direction.values()) {
                    view.states.clear(); view.states.put(pos, state); view.states.put(pos.offset(direction), state);
                    require(!Block.shouldDrawSide(state, view, pos, direction, pos.offset(direction)),
                            "Shared Diaphanes face remained: " + cube + " " + direction);
                    require(!Block.shouldDrawSide(state, view, pos.offset(direction), direction.getOpposite(), pos),
                            "Reverse shared Diaphanes face remained");
                    hidden += 2;
                    for (Block other : cubes) if (other != cube) {
                        view.states.put(pos.offset(direction), other.getDefaultState());
                        require(Block.shouldDrawSide(state, view, pos, direction, pos.offset(direction)),
                                "Different Diaphanes materials became invisible");
                        retained++;
                    }
                    for (BlockState neighbor : controls) {
                        view.states.put(pos.offset(direction), neighbor);
                        boolean expected = Block.shouldDrawSide(baseline.getDefaultState(), view, pos,
                                direction, pos.offset(direction));
                        require(Block.shouldDrawSide(state, view, pos, direction, pos.offset(direction)) == expected,
                                "Thin/foreign interface changed: " + neighbor + " " + direction);
                        thinControls++;
                    }
                }
                require(state.getCollisionShape(view, pos).getBoundingBoxes().equals(
                                baseline.getDefaultState().getCollisionShape(view, pos).getBoundingBoxes())
                                && state.getCameraCollisionShape(view, pos, ShapeContext.absent()).getBoundingBoxes().equals(
                                baseline.getDefaultState().getCameraCollisionShape(view, pos, ShapeContext.absent()).getBoundingBoxes()),
                        "Diaphanes collision/camera behaviour changed");
                require(state.isTransparent(view, pos) == baseline.getDefaultState().isTransparent(view, pos)
                                && cube.getAmbientOcclusionLightLevel(state, view, pos)
                                == baseline.getAmbientOcclusionLightLevel(baseline.getDefaultState(), view, pos),
                        "Diaphanes light propagation/AO policy changed");
            }
            panel(view, state, 30);
            panel(view, baseline.getDefaultState(), 54);
        }
        System.out.println("ERYDON_DIAPHANES_JOINS_OK: " + hidden + " hidden reciprocal faces, " + retained
                + " retained material boundaries, " + thinControls + " thin/foreign controls;"
                + " 3x3 panels: 54 -> 30 visible cube faces, unchanged outer geometry/camera/AO/transparency");
    }

    private static Block register(String path, Block block) {
        Registry.register(Registries.BLOCK, new Identifier("erydon_diaphanes_probe", path), block);
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return block;
    }

    private static void panel(View view, BlockState state, int expected) {
        view.states.clear();
        for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) {
            view.states.put(new BlockPos(x + 14, y + 64, 15), state);
        }
        int faces = 0;
        for (BlockPos pos : List.copyOf(view.states.keySet())) for (Direction side : Direction.values()) {
            if (Block.shouldDrawSide(state, view, pos, side, pos.offset(side))) faces++;
        }
        require(faces == expected, "3x3 panel face budget: expected " + expected + ", got " + faces);
    }

    private static final class View implements BlockView {
        final Map<BlockPos, BlockState> states = new HashMap<>();
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getBottomY() { return -64; }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
