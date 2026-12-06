package com.oliver.erydon.block;

import com.oliver.erydon.ErydonConfig;
import com.oliver.erydon.block.CoverBlock.CoverLight;
import com.oliver.erydon.util.ErydonLightUpdateQueueLaunchChecks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.List;

/** Every brightness change reuses the same registered blockstates, including zero-to-light. */
public final class DynamicLightingLaunchChecks {
    private static final int[] LOW_LEVELS = {0, 1, 2, 3, 3, 4, 5, 6, 7, 8, 9, 10, 10, 11, 12, 13};

    private DynamicLightingLaunchChecks() { }

    private static void verifyFireVessels(BlockState brazier, BlockState burner) {
        var world = EmptyBlockView.INSTANCE;
        var pos = BlockPos.ORIGIN;
        var body = brazier.getCollisionShape(world, pos);
        var outline = brazier.getOutlineShape(world, pos);
        // The north foot supports the vessel. Its four corners are open below the bowl.
        assertPixel(body, 8, .25, 1.5, true);
        assertPixel(body, 1.5, .25, 1.5, false);
        assertPixel(outline, 1.5, .25, 1.5, false);
        for (var state : List.of(brazier, burner)) {
            VoxelShape target = state.getOutlineShape(world, pos);
            // The diagonal flame card crosses (11,11). The space between the cards is empty.
            assertPixel(target, 11, 12, 11, true);
            assertPixel(target, 13, 12, 6, false);
            assertPixel(state.getCollisionShape(world, pos), 11, 12, 11, false);
        }
        double x = 8, z = -4.8;
        for (var facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            var shifted = burner.with(OilBurnerBlock.OFFSET, true).with(OilBurnerBlock.FACING, facing);
            assertPixel(shifted.getOutlineShape(world, pos), x, 7, z, true);
            assertPixel(shifted.getOutlineShape(world, pos), 8, 7, 8, false);
            assertPixel(shifted.getCollisionShape(world, pos), x, 7, z, false);
            double nextX = 16 - z;
            z = x;
            x = nextX;
        }
    }

    private static void assertPixel(VoxelShape shape, double x, double y, double z, boolean expected) {
        double epsilon = .001;
        VoxelShape sample = Block.createCuboidShape(x - epsilon, y - epsilon, z - epsilon,
                x + epsilon, y + epsilon, z + epsilon);
        if (VoxelShapes.matchesAnywhere(shape, sample, BooleanBiFunction.AND) != expected)
            throw new AssertionError("Unexpected fire vessel occupancy at " + x + "," + y + "," + z);
    }

    public static void run() throws ReflectiveOperationException {
        var snapshot = ErydonConfig.serverSettings();
        boolean mirrored = ErydonConfig.hasServerSettingsMirror();
        boolean editable = ErydonConfig.canEditServerSettings();
        var modern = register("modern", new LightBlock(settings().luminance(LightBlock::luminance)));
        if (Boolean.parseBoolean(System.getProperty("erydon.perf.share_light_layer_shapes", "true"))) verifyModernShapes(modern);
        var wall = register("wall", new WallLightBlock(settings().luminance(LightBlock::luminance)));
        var pendant = register("pendant", new LightPendantBlock(settings().luminance(LightPendantBlock::luminance)));
        var halo = register("halo", new LightPendantHaloBlock(settings().luminance(LightPendantHaloBlock::luminance)));
        var brazier = register("brazier", new BrazierBlock(settings().luminance(BrazierBlock::luminance)));
        var burner = register("burner", new OilBurnerBlock(settings().luminance(OilBurnerBlock::luminance)));
        verifyFireVessels(brazier.getDefaultState(), burner.getDefaultState());
        var ceiling = register("ceiling", new CeilingBlock(settings().luminance(CeilingBlock::luminance)));
        var cover = register("cover", new CoverBlock(settings().luminance(CoverBlock::luminance)));
        var assembly = register("assembly", new CorniceAssemblyBlock(settings()));
        List<List<BlockState>> families = List.of(states(modern), states(wall),
                concat(states(pendant), states(halo)), states(brazier), states(burner),
                concat(states(ceiling), states(cover), states(assembly)));
        var enabled = families.stream().map(states -> states.stream().filter(state -> authored(state) > 0).toList()).toList();
        var disabled = families.stream().flatMap(List::stream).filter(state -> authored(state) == 0).toList();
        List<BlockState> unchanged = List.of(Blocks.AIR.getDefaultState(), Blocks.STONE.getDefaultState(),
                Blocks.TORCH.getDefaultState(), Blocks.GLOWSTONE.getDefaultState());
        List<Integer> unchangedLevels = unchanged.stream().map(BlockState::getLuminance).toList();
        int checked = 0;
        try {
            // Deliberately alternate dark/bright, and test every intermediate ceiling/cover maximum.
            for (int maximum : new int[]{15, 0, 7, 1, 14, 2, 13, 3, 12, 4, 11, 5, 10, 6, 9, 8, 0, 15}) {
                // Different family levels detect accidental cross-wiring of config getters as well.
                int[] levels = {(maximum + 1) % 16, (maximum + 3) % 16, (maximum + 5) % 16,
                        (maximum + 7) % 16, (maximum + 9) % 16, maximum};
                var current = snapshot.withModernLightLevel(levels[0]).withWallLightLevel(levels[1])
                        .withPendantLightLevel(levels[2]).withBrazierLightLevel(levels[3])
                        .withOilBurnerLightLevel(levels[4]).withCofferedCeilingLightLevel(levels[5]);
                ErydonConfig.installServerSettingsMirror(current, false);
                for (int family = 0; family < families.size(); family++) {
                    for (BlockState state : families.get(family)) {
                        int authored = authored(state);
                        int expected = authored == 0 ? 0 : family == 5 && authored == 13 ? LOW_LEVELS[maximum] : levels[family];
                        require(state.getLuminance() == expected,
                                "Existing registered state retained stale light at " + maximum + ": " + state);
                        checked++;
                    }
                }
                ErydonLightUpdateQueueLaunchChecks.run(snapshot, enabled, disabled);
                for (CoverLight mode : CoverLight.values()) {
                    var stored = CorniceAssemblyBlock.Light.ofCover(cover.getDefaultState().with(CoverBlock.LIGHT, mode));
                    require(stored.asString().equals(mode.asString()),
                            "Carrier lost saved cover light mode at configured maximum " + maximum);
                }
                require(CorniceAssemblyBlock.Light.ofCover(null) == CorniceAssemblyBlock.Light.OFF,
                        "A carrier without a cover gained light");
                for (int i = 0; i < unchanged.size(); i++) {
                    require(unchanged.get(i).getLuminance() == unchangedLevels.get(i), "Unrelated vanilla light changed");
                }
            }
        } finally {
            if (mirrored) ErydonConfig.installServerSettingsMirror(snapshot, editable);
            else ErydonConfig.clearServerSettingsMirror();
        }
        require(CeilingBlock.CeilingLight.LOW.asString().equals("low")
                        && CoverLight.DIM.asString().equals("low") && CorniceAssemblyBlock.Light.DIM.asString().equals("low"),
                "Published Low state names changed");
        System.out.println("ERYDON_DYNAMIC_LIGHTING_OK sameRegisteredStates=" + checked
                + " families=6 coverCarrier=true lowBright=13/15 vanillaUnchanged=true queueSelection=true");
    }

    private static void verifyModernShapes(LightBlock modern) throws ReflectiveOperationException {
        var authored = LightBlock.class.getDeclaredMethod("makeModernShape",
                Direction.class, LightBlock.Part.class, LightBlock.Bracket.class);
        authored.setAccessible(true);
        for (BlockState state : modern.getStateManager().getStates()) {
            var expected = (VoxelShape) authored.invoke(null, state.get(LightBlock.FACING),
                    state.get(LightBlock.PART), state.get(LightBlock.BRACKET));
            VoxelShape actual = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            require(!VoxelShapes.matchesAnywhere(expected, actual, BooleanBiFunction.NOT_SAME),
                    "A Modern light outline changed: " + state);
            var other = state.cycle(LightBlock.STYLE).cycle(LightBlock.LIT).cycle(LightBlock.FRAME);
            require(actual == other.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN),
                    "A Modern light rebuilt identical geometry");
            require(actual == state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN),
                    "A Modern light's registered collision and outline differ");
        }
        System.out.println("ERYDON_MODERN_LIGHT_SHAPES_OK states=" + modern.getStateManager().getStates().size());
    }

    private static int authored(BlockState state) {
        if (state.getBlock() instanceof LightBlock) return state.get(LightBlock.LIT) ? 15 : 0;
        if (state.getBlock() instanceof LightPendantBlock) {
            var part = state.get(LightPendantBlock.PART);
            return state.get(LightPendantBlock.LIT)
                    && (part == LightPendantBlock.Part.SINGLE || part == LightPendantBlock.Part.BOTTOM) ? 15 : 0;
        }
        if (state.getBlock() instanceof LightPendantHaloBlock) return state.get(LightPendantHaloBlock.LIT) ? 15 : 0;
        if (state.getBlock() instanceof CeilingBlock) return state.get(CeilingBlock.LIGHT).level;
        if (state.getBlock() instanceof CoverBlock) return state.get(CoverBlock.LIGHT).level;
        if (state.getBlock() instanceof CorniceAssemblyBlock) return state.get(CorniceAssemblyBlock.LIGHT).level;
        return 15;
    }

    private static Block.Settings settings() { return Block.Settings.copy(Blocks.STONE).nonOpaque(); }
    private static <T extends Block> T register(String id, T block) {
        return Registry.register(Registries.BLOCK, new Identifier("erydon_lighting_probe", id), block);
    }
    private static List<BlockState> states(Block block) { return List.copyOf(block.getStateManager().getStates()); }
    @SafeVarargs private static List<BlockState> concat(List<BlockState>... groups) {
        List<BlockState> result = new ArrayList<>();
        for (var group : groups) result.addAll(group);
        return List.copyOf(result);
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
