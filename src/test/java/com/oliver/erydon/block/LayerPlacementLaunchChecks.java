package com.oliver.erydon.block;

import com.mojang.authlib.GameProfile;
import com.oliver.erydon.item.ErydonBlockItem;
import com.oliver.erydon.item.ErydonLayerItem;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;

import java.lang.reflect.Field;
import java.util.List;

/** Real paid block/item placement, including the fallback used while sneaking. */
public final class LayerPlacementLaunchChecks {
    private LayerPlacementLaunchChecks() { }

    private static void verifyMultifaceTargetShapes(Block block) {
        var targetPost = Block.createCuboidShape(6, 0, 6, 10, 16, 10);
        var view = EmptyBlockView.INSTANCE;
        var pos = BlockPos.ORIGIN;
        for (BlockState state : block.getStateManager().getStates()) {
            var expected = VoxelShapes.union(state.getCollisionShape(view, pos), targetPost);
            var outline = state.getOutlineShape(view, pos);
            require(!VoxelShapes.matchesAnywhere(expected, outline, BooleanBiFunction.NOT_SAME),
                    "A multiface targeting outline changed: " + state);
            require(outline == state.getRaycastShape(view, pos)
                            && outline == state.cycle(Properties.WATERLOGGED).getOutlineShape(view, pos),
                    "A multiface targeting shape was rebuilt per query");
        }
        System.out.println("ERYDON_MULTIFACE_TARGET_SHAPES_OK states=" + block.getStateManager().getStates().size());
    }

    public static void run() throws Exception {
        List<Block> blocks = List.of(new HorizontalSliceBlock(Block.Settings.copy(Blocks.STONE)),
                new VerticalSliceBlock(Block.Settings.copy(Blocks.STONE)),
                new PostBlock(Block.Settings.copy(Blocks.STONE)),
                new LayerBlock(Block.Settings.copy(Blocks.STONE)),
                new LayerVerticalBlock(Block.Settings.copy(Blocks.STONE)),
                new LayerVerticalTranslucentBlock(Block.Settings.copy(Blocks.GLASS)),
                new LayerMultifaceBlock(Block.Settings.copy(Blocks.STONE)));
        int index = 0;
        for (Block block : blocks) {
            Identifier id = new Identifier("erydon_layer_placement_probe", "piece_" + index++);
            Registry.register(Registries.BLOCK, id, block);
            Registry.register(Registries.ITEM, id, block instanceof LayerBlock
                    ? new ErydonLayerItem(block, new Item.Settings())
                    : new ErydonBlockItem(block, new Item.Settings()));
            block.getStateManager().getStates().forEach(BlockState::initShapeCache);
            if (block instanceof LayerMultifaceBlock && Boolean.parseBoolean(System.getProperty("erydon.perf.share_light_layer_shapes", "true"))) {
                verifyMultifaceTargetShapes(block);
            }
        }
        var world = CorniceAssemblyLaunchChecks.world();
        TestPlayer player = DoubleColumnRepairLaunchProbe.allocate(TestPlayer.class);
        player.fixture = world;
        player.abilities = new PlayerAbilities();
        Field pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(player, new Vec3d(4, 4, 4));
        BlockPos owner = new BlockPos(15, 6, 15);
        int placements = 0, adjacent = 0, stacked = 0, facesAdded = 0, controls = 0;
        for (Block block : blocks) for (BlockState source : block.getStateManager().getStates()) {
            if (block instanceof LayerMultifaceBlock && !representativeMask(source)) continue;
            for (Direction side : Direction.values()) for (boolean sneak : new boolean[]{false, true}) {
                reset(world);
                player.sneaking = sneak;
                player.held = new ItemStack(block.asItem(), 3);
                world.states.put(owner, source);
                BlockPos neighbour = owner.offset(side);
                boolean water = source.get(Properties.WATERLOGGED);
                if (water) world.states.put(neighbour, Blocks.WATER.getDefaultState());
                BlockHitResult hit = hit(owner, side);
                ItemUsageContext use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit);
                ItemPlacementContext context = new ItemPlacementContext(use);
                boolean increment = !sneak && source.get(Properties.LAYERS) < 8 &&
                        (side.getAxis() == Direction.Axis.Y || block instanceof PostBlock
                                || block instanceof LayerMultifaceBlock
                                || (block instanceof LayerVerticalBlock || block instanceof LayerVerticalTranslucentBlock)
                                && source.get(Properties.HORIZONTAL_FACING) == side.getOpposite());
                boolean addFace = block instanceof LayerMultifaceBlock && !sneak
                        && source.get(Properties.LAYERS) == 1 && !hasFace(source, side);
                if (addFace) increment = false;
                if (sneak) {
                    require(!source.onUse(world, player, Hand.MAIN_HAND, hit).isAccepted()
                                    && world.writes.isEmpty() && player.held.getCount() == 3,
                            "A direct sneak interaction thickened the source before item placement");
                    require(!source.canReplace(context), "Sneaking still selected in-place replacement: " + source);
                    require(context.getBlockPos().equals(neighbour), "Sneaking did not redirect to the clicked neighbour");
                }
                // The vanilla interaction manager calls onUse before the item,
                // except when the player's held-item sneak action bypasses it.
                ActionResult result = sneak ? ActionResult.PASS : source.onUse(world, player, Hand.MAIN_HAND, hit);
                if (!result.isAccepted()) result = ((BlockItem) block.asItem()).useOnBlock(use);
                require(result.isAccepted(), "Layer placement failed: " + source + " " + side + " sneak=" + sneak);
                require(player.held.getCount() == 2, "Placement consumed other than one paid piece");
                if (increment) {
                    require(world.getBlockState(owner) == source.with(Properties.LAYERS, source.get(Properties.LAYERS) + 1),
                            "Stacking lost orientation, faces or waterlogging: " + source + " " + side);
                    require(!world.writes.contains(neighbour), "In-place stack also wrote an adjacent block");
                    stacked++;
                } else if (addFace) {
                    BlockState placed = world.getBlockState(owner);
                    require(placed.isOf(block) && placed.get(Properties.LAYERS) == 1
                                    && hasFace(placed, side) && countFaces(placed) == countFaces(source) + 1
                                    && placed.get(Properties.WATERLOGGED) == water,
                            "Ordinary multiface face addition was changed");
                    facesAdded++;
                } else {
                    require(world.getBlockState(owner) == source, "Adjacent placement changed the original piece");
                    BlockState placed = world.getBlockState(neighbour);
                    require(placed.isOf(block) && placed.get(Properties.LAYERS) == 1
                                    && placed.get(Properties.WATERLOGGED) == water,
                            "Adjacent placement failed to create a new single piece with its target water state");
                    require(world.writes.equals(java.util.Set.of(neighbour)), "Adjacent placement wrote another cell");
                    adjacent++;
                }
                placements++;
            }
            // A different held block must not thicken any of these families.
            player.sneaking = false;
            player.held = new ItemStack(Blocks.DIRT);
            world.states.clear(); world.states.put(owner, source);
            require(!source.canReplace(new ItemPlacementContext(world, player, Hand.MAIN_HAND,
                    player.held, hit(owner, Direction.UP))), "An unrelated item could replace a layered piece");
            controls++;
        }
        for (Block block : blocks) {
            reset(world);
            player.sneaking = true;
            player.held = new ItemStack(block.asItem(), 3);
            BlockState original = block.getDefaultState();
            world.states.put(owner, original);
            world.states.put(owner.east(), Blocks.STONE.getDefaultState());
            var use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit(owner, Direction.EAST));
            require(!((BlockItem) block.asItem()).useOnBlock(use).isAccepted() && world.writes.isEmpty()
                            && world.getBlockState(owner) == original && player.held.getCount() == 3,
                    "Sneaking overwrote an occupied adjacent cell or thickened the source");
            controls++;
        }
        for (Block block : blocks) {
            reset(world);
            player.sneaking = false;
            player.held = new ItemStack(block.asItem(), 3);
            var copied = new net.minecraft.nbt.NbtCompound();
            copied.putString("layers", "1");
            copied.putString("waterlogged", "false");
            player.held.setSubNbt("BlockStateTag", copied);
            BlockState original = block.getDefaultState().with(Properties.LAYERS, 3)
                    .with(Properties.WATERLOGGED, true);
            if (block instanceof LayerMultifaceBlock) original = original.with(LayerMultifaceBlock.NORTH, true);
            world.states.put(owner, original);
            BlockHitResult hit = hit(owner, Direction.UP);
            ActionResult result = original.onUse(world, player, Hand.MAIN_HAND, hit);
            if (!result.isAccepted()) result = ((BlockItem) block.asItem()).useOnBlock(
                    new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit));
            require(result.isAccepted() && world.getBlockState(owner) == original.with(Properties.LAYERS, 4)
                            && player.held.getCount() == 2,
                    "A copied item state reset the count or waterlogging while stacking");
            controls++;
            for (boolean sneak : new boolean[]{false, true}) {
                reset(world);
                player.sneaking = sneak;
                player.abilities.creativeMode = true;
                player.held = new ItemStack(block.asItem(), 3);
                world.states.put(owner, original);
                ItemUsageContext use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit);
                result = sneak ? ActionResult.PASS : original.onUse(world, player, Hand.MAIN_HAND, hit);
                if (!result.isAccepted()) result = ((BlockItem) block.asItem()).useOnBlock(use);
                require(result.isAccepted() && player.held.getCount() == 3,
                        "Creative placement consumed a piece");
                controls++;
            }
            player.abilities.creativeMode = false;
        }
        for (Block block : blocks) {
            if (!(block instanceof LayerMultifaceBlock)) continue;
            reset(world);
            BlockState picked = block.getDefaultState().with(LayerMultifaceBlock.NORTH, true)
                    .with(LayerMultifaceBlock.EAST, true).with(Properties.LAYERS, 5).with(Properties.WATERLOGGED, true);
            ItemStack plain = PickedBlockProperties.stackFor(world, owner, picked, false);
            require(plain.isOf(block.asItem()) && !plain.hasNbt(), "Plain pick retained multiface settings");
            player.held = PickedBlockProperties.stackFor(world, owner, picked, true);
            player.sneaking = false;
            player.abilities.creativeMode = true;
            world.states.put(owner, Blocks.STONE.getDefaultState());
            var use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit(owner, Direction.UP));
            require(((BlockItem) block.asItem()).useOnBlock(use).isAccepted() && world.getBlockState(owner.up()) == picked,
                    "Property pick lost multiface settings on fresh placement");
            BlockState target = picked.with(Properties.LAYERS, 3).with(LayerMultifaceBlock.EAST, false);
            world.states.put(owner.up(), target);
            var existingHit = hit(owner.up(), Direction.UP);
            ActionResult added = target.onUse(world, player, Hand.MAIN_HAND, existingHit);
            if (!added.isAccepted()) added = ((BlockItem) block.asItem()).useOnBlock(
                    new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, existingHit));
            require(added.isAccepted() && world.getBlockState(owner.up()) == target.with(Properties.LAYERS, 4),
                    "Property pick replaced the destination faces while thickening an existing piece");
            player.abilities.creativeMode = false;
            controls += 3;
        }
        // The layer item's underside shortcut must also respect sneak bypass.
        LayerBlock layer = (LayerBlock) blocks.get(3);
        reset(world);
        player.sneaking = true;
        player.held = new ItemStack(layer.asItem(), 3);
        world.states.put(owner, Blocks.STONE.getDefaultState());
        BlockState below = layer.getDefaultState().with(Properties.LAYERS, 3);
        world.states.put(owner.down(), below);
        require(!((BlockItem) layer.asItem()).useOnBlock(new ItemUsageContext(world, player, Hand.MAIN_HAND,
                        player.held, hit(owner, Direction.DOWN))).isAccepted()
                        && world.getBlockState(owner.down()) == below && world.writes.isEmpty(),
                "Sneaking used the underside layer-item shortcut to thicken an existing stack");
        controls++;
        System.out.println("ERYDON_LAYER_PLACEMENT_OK: paidPlacements=" + placements + " adjacent=" + adjacent
                + " stacked=" + stacked + " multifaceAdds=" + facesAdded + " controls=" + controls
                + " families=7 faces=6 layers=1..8 water=both sneak=both originalSettings=preserved");
    }

    private static void reset(CorniceAssemblyLaunchChecks.MemoryWorld world) {
        world.states.clear(); world.entities.clear(); world.writes.clear();
    }

    private static BlockHitResult hit(BlockPos owner, Direction side) {
        Vec3d point = Vec3d.ofCenter(owner).add(side.getOffsetX() * .5, side.getOffsetY() * .5, side.getOffsetZ() * .5);
        return new BlockHitResult(point, side, owner, false);
    }

    private static boolean representativeMask(BlockState state) {
        int faces = countFaces(state);
        return faces == 1 || faces == 6 || faces == 2 && state.get(LayerMultifaceBlock.NORTH) && state.get(LayerMultifaceBlock.DOWN);
    }

    private static int countFaces(BlockState state) {
        int count = 0;
        for (Direction face : Direction.values()) if (hasFace(state, face)) count++;
        return count;
    }

    private static boolean hasFace(BlockState state, Direction face) {
        return state.get(switch (face) {
            case NORTH -> LayerMultifaceBlock.NORTH;
            case SOUTH -> LayerMultifaceBlock.SOUTH;
            case WEST -> LayerMultifaceBlock.WEST;
            case EAST -> LayerMultifaceBlock.EAST;
            case UP -> LayerMultifaceBlock.UP;
            case DOWN -> LayerMultifaceBlock.DOWN;
        });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class TestPlayer extends PlayerEntity {
        World fixture;
        ItemStack held;
        boolean sneaking;
        PlayerAbilities abilities;
        private TestPlayer() { super(null, BlockPos.ORIGIN, 0, new GameProfile(java.util.UUID.randomUUID(), "fixture")); }
        @Override public World getWorld() { return fixture; }
        @Override public ItemStack getStackInHand(Hand hand) { return held; }
        @Override public ItemStack getMainHandStack() { return held; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean isDescending() { return false; }
        @Override public Direction getHorizontalFacing() { return Direction.NORTH; }
        @Override public PlayerAbilities getAbilities() { return abilities; }
        @Override public boolean isCreative() { return abilities.creativeMode; }
        @Override public boolean isSpectator() { return false; }
    }
}
