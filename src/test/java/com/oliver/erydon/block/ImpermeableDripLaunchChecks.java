package com.oliver.erydon.block;

import com.oliver.erydon.util.ErydonBlockTags;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.GlassBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.fluid.FluidState;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Calls the actual mixed-in client drip method without a client, world save or renderer. */
public final class ImpermeableDripLaunchChecks {
    private ImpermeableDripLaunchChecks() { }

    public static void run() throws Exception {
        Block stone = fixture("stone", new Block(Block.Settings.copy(Blocks.STONE)));
        Block glass = fixture("glass", new GlassBlock(Block.Settings.copy(Blocks.GLASS)));
        LayerBlock layer = fixture("layer", new LayerBlock(Block.Settings.copy(Blocks.STONE)));
        SlabBlock slab = fixture("slab", new SlabBlock(Block.Settings.copy(Blocks.STONE)));
        CoverBlock cover = fixture("cover", new CoverBlock(Block.Settings.copy(Blocks.STONE).nonOpaque()));
        LayerVerticalTranslucentBlock glazing = fixture("glazing",
                new LayerVerticalTranslucentBlock(Block.Settings.copy(Blocks.GLASS)));
        Block rock = fixture("rock", new Block(Block.Settings.copy(Blocks.STONE)));
        SlabBlock rockSlab = fixture("rock_slab", new SlabBlock(Block.Settings.copy(Blocks.STONE)));
        SlabBlock foreign = fixture("foreign_slab", new SlabBlock(Block.Settings.copy(Blocks.STONE)));

        List<DripCase> cases = List.of(
                new DripCase("full stone", stone.getDefaultState(), 1, 1),
                new DripCase("full glazing", glass.getDefaultState(), 1, 1),
                new DripCase("bottom layer", layer.getDefaultState(), 0, 1),
                new DripCase("top layer", layer.getDefaultState().with(LayerBlock.TOP, true), 1, 1),
                new DripCase("bottom slab", slab.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM), 0, 1),
                new DripCase("top slab", slab.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP), 1, 1),
                new DripCase("empty-collision cover", cover.getDefaultState(), 0, 1),
                new DripCase("thin glazing", glazing.getDefaultState(), 1, 1));
        for (DripCase test : cases) test.state().initShapeCache();
        rock.getDefaultState().initShapeCache();
        foreign.getStateManager().getStates().forEach(BlockState::initShapeCache);
        rockSlab.getStateManager().getStates().forEach(BlockState::initShapeCache);

        TestClientWorld world = DoubleColumnRepairLaunchProbe.allocate(TestClientWorld.class);
        world.particles = new ArrayList<>();
        Field random = World.class.getDeclaredField("random");
        random.setAccessible(true);
        random.set(world, Random.create(0));
        Method drip = ClientWorld.class.getDeclaredMethod("addParticle", BlockPos.class,
                BlockState.class, ParticleEffect.class, boolean.class);
        drip.setAccessible(true);
        Method bindTags = RegistryEntry.Reference.class.getDeclaredMethod("setTags", Collection.class);
        bindTags.setAccessible(true);
        Map<RegistryEntry.Reference<Block>, List<TagKey<Block>>> originalTags = new IdentityHashMap<>();

        int checks = 0;
        try {
            for (ParticleEffect effect : List.of(ParticleTypes.DRIPPING_WATER, ParticleTypes.DRIPPING_LAVA)) {
                for (DripCase test : cases) for (boolean solidUnderside : new boolean[]{false, true}) {
                    check(world, drip, test.state(), effect, solidUnderside,
                            solidUnderside ? test.solidBaseline() : test.openBaseline(),
                            "untagged baseline " + test.name());
                    checks++;
                }
            }
            for (Block block : List.of(stone, glass, layer, slab, cover, glazing)) {
                setTags(bindTags, originalTags, block, List.of(ErydonBlockTags.IMPERMEABLE));
            }
            // The vanilla tag alone does not suppress an air-gap drip above a bottom slab.
            // A foreign tagged partial block must retain that native behaviour.
            setTags(bindTags, originalTags, foreign, List.of(BlockTags.IMPERMEABLE));
            for (ParticleEffect effect : List.of(ParticleTypes.DRIPPING_WATER, ParticleTypes.DRIPPING_LAVA)) {
                for (boolean solidUnderside : new boolean[]{false, true}) {
                    for (DripCase test : cases) {
                        check(world, drip, test.state(), effect, solidUnderside, 0, "impermeable " + test.name());
                        checks++;
                    }
                    check(world, drip, rock.getDefaultState(), effect, solidUnderside, 1, "permeable Rock");
                    check(world, drip, foreign.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM),
                            effect, solidUnderside, solidUnderside ? 1 : 0, "foreign bottom slab");
                    check(world, drip, foreign.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP),
                            effect, solidUnderside, 0, "foreign impermeable top slab");
                    check(world, drip, foreign.getDefaultState().with(SlabBlock.WATERLOGGED, true),
                            effect, solidUnderside, 0, "foreign waterlogged slab");
                    check(world, drip, slab.getDefaultState().with(SlabBlock.WATERLOGGED, true),
                            effect, solidUnderside, 0, "impermeable waterlogged slab");
                    checks += 5;
                }
            }
            // The fluid lives IN the upper slab; the helper receives AIR below
            // it. This is the path missed by tests that pass a wet slab as state.
            List<BlockState> wetSources = List.of(
                    slab.getDefaultState().with(SlabBlock.WATERLOGGED, true),
                    slab.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP).with(SlabBlock.WATERLOGGED, true),
                    layer.getDefaultState().with(LayerBlock.WATERLOGGED, true),
                    layer.getDefaultState().with(LayerBlock.TOP, true).with(LayerBlock.WATERLOGGED, true),
                    cover.getDefaultState().with(CoverBlock.WATERLOGGED, true),
                    glazing.getDefaultState().with(LayerVerticalTranslucentBlock.WATERLOGGED, true));
            for (ParticleEffect effect : List.of(ParticleTypes.DRIPPING_WATER, ParticleTypes.DRIPPING_LAVA)) {
                for (BlockState source : wetSources) {
                    source.initShapeCache();
                    for (BlockState below : List.of(Blocks.AIR.getDefaultState(),
                            rock.getDefaultState(), foreign.getDefaultState())) {
                        checkFromSource(world, drip, source, below, effect,
                                source.isSideSolidFullSquare(world, BlockPos.ORIGIN.up(), Direction.DOWN),
                                0, "impermeable wet source over " + below);
                        checks++;
                    }
                }
                for (SlabBlock sourceBlock : List.of(foreign, rockSlab)) {
                    for (SlabType type : List.of(SlabType.BOTTOM, SlabType.TOP)) {
                        BlockState source = sourceBlock.getDefaultState().with(SlabBlock.TYPE, type)
                                .with(SlabBlock.WATERLOGGED, true);
                        checkFromSource(world, drip, source, Blocks.AIR.getDefaultState(), effect,
                                source.isSideSolidFullSquare(world, BlockPos.ORIGIN.up(), Direction.DOWN),
                                type == SlabType.BOTTOM ? 1 : 0, "permeable wet " + source);
                        checks++;
                    }
                }
            }
        } finally {
            for (var entry : originalTags.entrySet()) bindTags.invoke(entry.getKey(), entry.getValue());
        }
        require(checks == 128, "Incomplete drip matrix: " + checks);
        System.out.println("ERYDON_IMPERMEABLE_DRIP_OK: cases=" + checks
                + " actualClientWorldMethod=true full+partial+emptyCollision+glazing=true"
                + " rock+foreign+waterlogging=preserved wetSource+airGap=true"
                + " particles=water+lava tagBindings=restored");
    }

    private static void setTags(Method method,
            Map<RegistryEntry.Reference<Block>, List<TagKey<Block>>> originals,
            Block block, List<TagKey<Block>> tags) throws Exception {
        RegistryEntry.Reference<Block> entry = block.getRegistryEntry();
        originals.putIfAbsent(entry, entry.streamTags().toList());
        method.invoke(entry, tags);
    }

    private static void check(TestClientWorld world, Method drip, BlockState state,
            ParticleEffect effect, boolean solidUnderside, int expected, String label) throws Exception {
        checkFromSource(world, drip, Blocks.WATER.getDefaultState(), state, effect,
                solidUnderside, expected, label);
    }

    private static void checkFromSource(TestClientWorld world, Method drip, BlockState source, BlockState state,
            ParticleEffect effect, boolean solidUnderside, int expected, String label) throws Exception {
        world.particles.clear();
        world.source = source;
        FluidState fluid = state.getFluidState();
        FluidState sourceFluid = source.getFluidState();
        drip.invoke(world, BlockPos.ORIGIN, state, effect, solidUnderside);
        require(world.particles.size() == expected, label + " solidUnderside=" + solidUnderside
                + " expected=" + expected + " actual=" + world.particles.size());
        require(state.getFluidState().equals(fluid), "Drip suppression changed waterlogging: " + label);
        require(source.getFluidState().equals(sourceFluid), "Drip suppression changed source waterlogging: " + label);
        require(world.particles.stream().allMatch(particle -> particle == effect), "Particle type changed: " + label);
    }

    private static <T extends Block> T fixture(String name, T block) {
        return Registry.register(Registries.BLOCK, new Identifier("erydon_drip_probe", name), block);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private record DripCase(String name, BlockState state, int openBaseline, int solidBaseline) { }

    /** Unsafe bypasses construction; only these non-rendering operations are used. */
    private static final class TestClientWorld extends ClientWorld {
        List<ParticleEffect> particles;
        BlockState source;
        private TestClientWorld() { super(null, null, null, null, 0, 0, null, null, false, 0); }
        @Override public BlockState getBlockState(BlockPos pos) {
            return BlockPos.ORIGIN.up().equals(pos) ? source : Blocks.AIR.getDefaultState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return Blocks.AIR.getDefaultState().getFluidState(); }
        @Override public void addParticle(ParticleEffect particle, double x, double y, double z,
                double velocityX, double velocityY, double velocityZ) { particles.add(particle); }
        @Override public void addParticle(ParticleEffect particle, boolean force, double x, double y, double z,
                double velocityX, double velocityY, double velocityZ) { particles.add(particle); }
    }
}
