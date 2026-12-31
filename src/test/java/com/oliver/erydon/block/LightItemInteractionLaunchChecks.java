package com.oliver.erydon.block;

import com.oliver.erydon.ModBlocks;
import com.oliver.erydon.item.ErydonBlockItem;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Exercises the real block interactions with registered items and the pendant halo. */
final class LightItemInteractionLaunchChecks {
    private static final String NAMESPACE = "erydon_light_use_probe";
    private static final List<LightPendantBlock.Part> PENDANT_PARTS = List.of(
            LightPendantBlock.Part.BOTTOM, LightPendantBlock.Part.ROD, LightPendantBlock.Part.TOP);

    private LightItemInteractionLaunchChecks() { }

    static void run() throws Exception {
        var world = CorniceAssemblyLaunchChecks.world();
        ProbePlayer player = DoubleColumnRepairLaunchProbe.allocate(ProbePlayer.class);
        player.world = world;
        wall(world, player);
        world.states.clear();
        world.writes.clear();
        Block savedHalo = ModBlocks.LIGHT_PENDANT_HALO;
        if (savedHalo == null) {
            ModBlocks.LIGHT_PENDANT_HALO = registerBlock("light_pendant_halo",
                    new LightPendantHaloBlock(Block.Settings.copy(Blocks.LIGHT).nonOpaque().noCollision()
                            .dropsNothing().luminance(LightPendantHaloBlock::luminance)));
        }
        try {
            pendant(world, player);
        } finally {
            ModBlocks.LIGHT_PENDANT_HALO = savedHalo;
        }
        System.out.println("ERYDON_LIGHT_ITEM_INTERACTION_OK wall=local+offset pendant=cluster+sixFaces"
                + " preservation=state+stack controls=power+sneak+debug+offhandPrecedence clearance=bottom halos=litOnly");
    }

    private static void wall(CorniceAssemblyLaunchChecks.MemoryWorld world, ProbePlayer player) {
        var wall = registerFixture("first_light_wall", new WallLightBlock(settings()));
        var otherWall = registerFixture("second_light_wall", new WallLightBlock(settings()));
        var layer = registerBlock("layer_vertical", new LayerVerticalBlock(settings()));
        var owner = new BlockPos(15, 6, 15);
        var next = owner.up();
        var initial = wall.getDefaultState().with(LightBlock.FRAME, LightBlock.Frame.SILVER)
                .with(LightBlock.FACING, Direction.EAST).with(LightBlock.LIT, false);
        world.states.put(owner, initial);
        world.states.put(next, initial);
        world.states.put(owner.east(), layer.getDefaultState().with(LayerVerticalBlock.FACING, Direction.EAST)
                .with(LayerVerticalBlock.LAYERS, 3));
        world.states.put(next.east(), Blocks.STONE.getDefaultState());
        var mount = WallLightSupport.offset(world, owner, initial);
        require(mount != WallLightMount.NONE && initial.canPlaceAt(world, owner),
                "The wall fixture must be valid and visibly offset into the layer cell");

        var matching = new ItemStack(wall.asItem(), 4);
        var rayStart = Vec3d.of(owner).add(.5, .625, .5);
        var rayEnd = rayStart.add(1.5, 0, 0);
        var mountedHit = initial.getOutlineShape(world, owner).raycast(rayStart, rayEnd, owner);
        require(mountedHit != null && mountedHit.getPos().x > owner.getX() + 1,
                "The interaction hit did not land on the shifted fixture in the neighbouring cell");
        require(use(world, player, mountedHit, Hand.MAIN_HAND, matching, false).isAccepted(),
                "Matching Wall Light item did not change shade style");
        var doubleShade = initial.with(LightBlock.STYLE, LightBlock.Style.DOUBLE);
        require(world.getBlockState(owner) == doubleShade && world.getBlockState(next) == initial
                        && WallLightSupport.offset(world, owner, doubleShade) == mount
                        && world.writes.equals(Set.of(owner)) && matching.getCount() == 4,
                "Wall style change altered power, neighbour, mounting, facing, frame or held stack");
        world.writes.clear();
        require(use(world, player, owner, Direction.WEST, Hand.MAIN_HAND, matching, true) == ActionResult.PASS
                        && use(world, player, owner, Direction.WEST, Hand.MAIN_HAND, Items.DEBUG_STICK.getDefaultStack(), false)
                        == ActionResult.PASS && world.writes.isEmpty(),
                "Wall interaction swallowed ordinary sneak placement or the Debug Stick");
        require(useOffHandAfterEmptyMain(world, player, owner, Direction.WEST, matching).isAccepted()
                        && world.getBlockState(owner) == initial && world.writes.equals(Set.of(owner))
                        && world.getBlockState(next) == initial && matching.getCount() == 4,
                "Matching Wall Light did not wrap from Double back to Single on the clicked block");

        require(use(world, player, owner, Direction.WEST, Hand.MAIN_HAND, ItemStack.EMPTY, false).isAccepted()
                        && world.getBlockState(owner) == initial.with(LightBlock.LIT, true)
                        && world.getBlockState(next) == initial.with(LightBlock.LIT, true),
                "Ordinary wall interaction stopped powering its existing fixture run");
        var mismatched = new ItemStack(otherWall.asItem(), 3);
        require(use(world, player, owner, Direction.WEST, Hand.MAIN_HAND, mismatched, false).isAccepted()
                        && world.getBlockState(owner) == initial && world.getBlockState(next) == initial
                        && mismatched.getCount() == 3,
                "A different Wall Light material changed style instead of using the old power control");
    }

    private static void pendant(CorniceAssemblyLaunchChecks.MemoryWorld world, ProbePlayer player) {
        var pendant = registerFixture("first_light_pendant", new LightPendantBlock(settings()));
        var bottom = new BlockPos(22, 6, 22);
        var middle = bottom.up();
        var top = bottom.up(2);
        var initial = pendant.getDefaultState().with(LightPendantBlock.FRAME, LightBlock.Frame.SILVER);
        for (int i = 0; i < PENDANT_PARTS.size(); i++) {
            world.states.put(bottom.up(i), initial.with(LightPendantBlock.PART, PENDANT_PARTS.get(i)));
        }
        world.states.put(top.up(), Blocks.STONE.getDefaultState());
        var matching = new ItemStack(pendant.asItem(), 4);
        var large = initial.with(LightPendantBlock.BODY, LightPendantBlock.Body.LARGE);
        for (Direction face : Direction.values()) {
            require(use(world, player, middle, face, Hand.MAIN_HAND, matching, false).isAccepted(),
                    "Matching Pendant item did not enlarge on " + face);
            assertPendant(world, bottom, large, true);
            require(use(world, player, top, face, Hand.OFF_HAND, matching, false).isAccepted(),
                    "Matching Pendant item did not shrink on " + face);
            assertPendant(world, bottom, initial, false);
            require(matching.getCount() == 4, "Pendant size changes consumed the matching item");
        }

        var obstruction = bottom.add(1, 0, 1);
        world.states.put(obstruction, Blocks.STONE.getDefaultState());
        var beforeBlocked = Map.copyOf(world.states);
        world.writes.clear();
        require(use(world, player, top, Direction.EAST, Hand.MAIN_HAND, matching, true) == ActionResult.PASS
                        && use(world, player, top, Direction.EAST, Hand.MAIN_HAND, Items.DEBUG_STICK.getDefaultStack(), false)
                        == ActionResult.PASS && world.writes.isEmpty(),
                "Pendant interaction swallowed ordinary sneak placement or the Debug Stick");
        require(use(world, player, top, Direction.EAST, Hand.MAIN_HAND, matching, false).isAccepted()
                        && world.writes.isEmpty() && world.states.equals(beforeBlocked) && matching.getCount() == 4,
                "Obstruction at the bottom of the lamp changed the body, power, world or item");
        world.states.remove(obstruction);

        require(use(world, player, middle, Direction.EAST, Hand.MAIN_HAND, ItemStack.EMPTY, false).isAccepted(),
                "Empty-hand side click did not power down the pendant");
        var unlit = initial.with(LightPendantBlock.LIT, false);
        assertPendant(world, bottom, unlit, false);
        require(useOffHandAfterEmptyMain(world, player, top, Direction.EAST, matching).isAccepted(),
                "Matching offhand item could not enlarge the switched-off pendant");
        var unlitLarge = large.with(LightPendantBlock.LIT, false);
        assertPendant(world, bottom, unlitLarge, false);

        world.writes.clear();
        for (Direction vertical : List.of(Direction.UP, Direction.DOWN)) {
            require(use(world, player, bottom, vertical, Hand.MAIN_HAND, ItemStack.EMPTY, false) == ActionResult.PASS
                            && world.writes.isEmpty(),
                    "Empty-hand vertical click intercepted placement or changed pendant state");
        }
        require(use(world, player, top, Direction.NORTH, Hand.MAIN_HAND, ItemStack.EMPTY, false).isAccepted(),
                "Ordinary side click did not turn the enlarged pendant back on");
        assertPendant(world, bottom, large, true);
        require(matching.getCount() == 4, "Pendant control changed the held item count");
    }

    private static void assertPendant(CorniceAssemblyLaunchChecks.MemoryWorld world, BlockPos bottom,
                                      BlockState expected, boolean hasHalo) {
        for (int i = 0; i < PENDANT_PARTS.size(); i++) {
            BlockPos center = bottom.up(i);
            require(world.getBlockState(center) == expected.with(LightPendantBlock.PART, PENDANT_PARTS.get(i)),
                    "Pendant size changed the frame, power or part at " + center);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                var state = world.getBlockState(center.add(dx, 0, dz));
                require((i == 0 && hasHalo) ? state.isOf(ModBlocks.LIGHT_PENDANT_HALO) && state.get(LightPendantHaloBlock.LIT)
                                : state.isAir(), "Incorrect halo around " + center);
            }
        }
    }

    private static ActionResult use(CorniceAssemblyLaunchChecks.MemoryWorld world, ProbePlayer player,
                                    BlockPos pos, Direction face, Hand hand, ItemStack held, boolean sneaking) {
        return use(world, player, hit(pos, face), hand, held, sneaking);
    }

    private static ActionResult use(CorniceAssemblyLaunchChecks.MemoryWorld world, ProbePlayer player,
                                    BlockHitResult hit, Hand hand, ItemStack held, boolean sneaking) {
        player.sneaking = sneaking;
        player.mainHand = hand == Hand.MAIN_HAND ? held : ItemStack.EMPTY;
        player.offHand = hand == Hand.OFF_HAND ? held : ItemStack.EMPTY;
        return world.getBlockState(hit.getBlockPos()).onUse(world, player, hand, hit);
    }

    private static ActionResult useOffHandAfterEmptyMain(CorniceAssemblyLaunchChecks.MemoryWorld world,
                                                        ProbePlayer player, BlockPos pos, Direction face, ItemStack matching) {
        player.sneaking = false;
        player.mainHand = ItemStack.EMPTY;
        player.offHand = matching;
        BlockHitResult hit = hit(pos, face);
        var before = Map.copyOf(world.states);
        int count = matching.getCount();
        world.writes.clear();
        require(world.getBlockState(pos).onUse(world, player, Hand.MAIN_HAND, hit) == ActionResult.PASS
                        && world.writes.isEmpty() && world.states.equals(before) && matching.getCount() == count,
                "The empty main hand changed the fixture or blocked the matching offhand item");
        return world.getBlockState(pos).onUse(world, player, Hand.OFF_HAND, hit);
    }

    private static BlockHitResult hit(BlockPos pos, Direction face) {
        var point = Vec3d.ofCenter(pos).add(Vec3d.of(face.getVector()).multiply(.5));
        return new BlockHitResult(point, face, pos, false);
    }

    private static <T extends Block> T registerFixture(String name, T block) {
        registerBlock(name, block);
        Registry.register(Registries.ITEM, new Identifier(NAMESPACE, name), new ErydonBlockItem(block, new Item.Settings()));
        return block;
    }

    private static <T extends Block> T registerBlock(String name, T block) {
        Registry.register(Registries.BLOCK, new Identifier(NAMESPACE, name), block);
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return block;
    }

    private static Block.Settings settings() { return Block.Settings.copy(Blocks.STONE).nonOpaque(); }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class ProbePlayer extends net.minecraft.server.network.ServerPlayerEntity {
        World world;
        ItemStack mainHand;
        ItemStack offHand;
        boolean sneaking;

        private ProbePlayer() { super(null, null, null); }
        @Override public net.minecraft.server.world.ServerWorld getServerWorld() {
            return (net.minecraft.server.world.ServerWorld) world;
        }
        @Override public boolean canModifyBlocks() { return true; }
        @Override public World getWorld() { return world; }
        @Override public ItemStack getStackInHand(Hand hand) { return hand == Hand.MAIN_HAND ? mainHand : offHand; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean shouldCancelInteraction() { return sneaking; }
        @Override public void sendMessage(Text message, boolean actionBar) { }
    }
}
