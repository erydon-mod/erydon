package com.oliver.erydon.block;

import com.mojang.authlib.GameProfile;
import com.oliver.erydon.item.ErydonBlockItem;
import com.oliver.erydon.item.ErydonLayerItem;
import com.oliver.erydon.item.PickedBlockProperties;
import com.oliver.erydon.client.ErydonBlockPick;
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
import net.minecraft.state.property.BooleanProperty;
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

/** Exercises the same block-first and sneak item-only paths as a paid placement. */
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
            // The copied-state placement hook checks the ERYDON namespace.
            Identifier id = new Identifier("erydon", "layer_placement_probe_piece_" + index++);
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
        TestPlayer player = player(world);
        BlockPos owner = new BlockPos(15, 6, 15);
        int placements = 0, adjacent = 0, stacked = 0, facesAdded = 0, controls = 0;
        for (Block block : blocks) for (BlockState source : block.getStateManager().getStates()) {
            for (Direction side : Direction.values()) for (boolean sneak : new boolean[]{false, true}) {
                reset(world);
                player.sneaking = sneak;
                player.held = new ItemStack(block.asItem(), 3);
                world.states.put(owner, source);
                BlockPos neighbour = owner.offset(side);
                boolean water = source.get(Properties.WATERLOGGED);
                if (water) world.states.put(neighbour, Blocks.WATER.getDefaultState());
                BlockHitResult hit = block instanceof HorizontalSliceBlock || block instanceof VerticalSliceBlock
                        || block instanceof PostBlock ? hitPieceSurface(source, owner, side) : hit(owner, side);
                boolean increment = source.get(Properties.LAYERS) < 8
                        && (sneak ? block instanceof LayerMultifaceBlock : stacksOnOrdinaryClick(source, side));
                boolean addFace = block instanceof LayerMultifaceBlock && !sneak && !hasFace(source, side);
                ActionResult result = interact(world, player, Hand.MAIN_HAND, hit);
                require(result.isAccepted(), "Layer placement failed: " + source + " " + side + " sneak=" + sneak);
                require(player.held.getCount() == 2, "Placement consumed other than one paid piece");
                if (increment) {
                    require(world.getBlockState(owner) == source.with(Properties.LAYERS, source.get(Properties.LAYERS) + 1),
                            "Stacking lost orientation, faces or waterlogging: " + source + " " + side);
                    require(world.writes.equals(java.util.Set.of(owner)), "In-place stack wrote another cell");
                    stacked++;
                } else if (addFace) {
                    BlockState placed = world.getBlockState(owner);
                    require(placed == source.with(faceProperty(side), true)
                                    && world.writes.equals(java.util.Set.of(owner)),
                            "Multiface face addition changed thickness, water or another face: " + source + " " + side);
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
            for (boolean sneak : new boolean[]{false, true}) {
                player.sneaking = sneak;
                player.held = new ItemStack(Blocks.DIRT);
                reset(world);
                world.states.put(owner, source);
                require(!source.canReplace(new ItemPlacementContext(world, player, Hand.MAIN_HAND,
                        player.held, hit(owner, Direction.UP))), "An unrelated item could replace a layered piece");
                controls++;
            }
        }
        for (Block block : blocks) {
            reset(world);
            player.sneaking = true;
            player.held = new ItemStack(block.asItem(), 3);
            BlockState original = block.getDefaultState().with(Properties.LAYERS, 8);
            world.states.put(owner, original);
            world.states.put(owner.east(), Blocks.STONE.getDefaultState());
            var use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit(owner, Direction.EAST));
            require(!((BlockItem) block.asItem()).useOnBlock(use).isAccepted() && world.writes.isEmpty()
                            && world.getBlockState(owner) == original && player.held.getCount() == 3,
                    "A full piece overwrote its occupied neighbour or consumed the item");
            controls++;
        }
        for (Block block : blocks) {
            reset(world);
            player.sneaking = block instanceof LayerMultifaceBlock;
            player.held = new ItemStack(block.asItem(), 3);
            var copied = new net.minecraft.nbt.NbtCompound();
            copied.putString("layers", "1");
            copied.putString("waterlogged", "false");
            copied.putString("facing", "south");
            copied.putString("axis", "x");
            copied.putString("top", "false");
            copied.putString("north", "false");
            copied.putString("east", "true");
            player.held.setSubNbt("BlockStateTag", copied);
            BlockState original = block.getDefaultState().with(Properties.LAYERS, 3)
                    .with(Properties.WATERLOGGED, true);
            if (block instanceof LayerMultifaceBlock) original = original.with(LayerMultifaceBlock.NORTH, true);
            if (block instanceof LayerBlock) original = original.with(LayerBlock.TOP, true);
            if (block instanceof HorizontalSliceBlock) original = original.with(HorizontalSliceBlock.TOP, true);
            world.states.put(owner, original);
            BlockHitResult hit = hit(owner, Direction.UP);
            ActionResult result = interact(world, player, Hand.MAIN_HAND, hit);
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
                result = interact(world, player, Hand.MAIN_HAND, hit);
                require(result.isAccepted() && player.held.getCount() == 3,
                        "Creative placement consumed a piece");
                if (sneak && !(block instanceof LayerMultifaceBlock)) {
                    require(world.getBlockState(owner) == original && world.getBlockState(owner.up()).isOf(block),
                            "Creative sneak placement changed thickness");
                }
                controls++;
            }
            player.abilities.creativeMode = false;
            controls += verifySneakTargets(world, player, owner, original);
        }
        for (Block block : blocks) {
            reset(world);
            BlockState picked = block.getDefaultState().with(Properties.LAYERS, 5).with(Properties.WATERLOGGED, true);
            if (block instanceof LayerMultifaceBlock) {
                picked = picked.with(LayerMultifaceBlock.NORTH, true).with(LayerMultifaceBlock.EAST, true);
            } else if (block instanceof LayerBlock) {
                picked = picked.with(LayerBlock.TOP, true);
            } else if (block instanceof PostBlock) {
                picked = picked.with(PostBlock.AXIS, PostBlock.AxisMode.HORIZONTAL_X);
            } else {
                picked = picked.with(Properties.HORIZONTAL_FACING, Direction.WEST);
                if (block instanceof HorizontalSliceBlock) picked = picked.with(HorizontalSliceBlock.TOP, true);
            }
            ItemStack plain = PickedBlockProperties.stackFor(world, owner, picked, false);
            require(plain.isOf(block.asItem()) && !plain.hasNbt(), "Plain pick retained layer settings");
            player.held = PickedBlockProperties.stackFor(world, owner, picked, true);
            player.sneaking = false;
            player.abilities.creativeMode = true;
            world.states.put(owner, Blocks.STONE.getDefaultState());
            var use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit(owner, Direction.UP));
            require(((BlockItem) block.asItem()).useOnBlock(use).isAccepted() && world.getBlockState(owner.up()) == picked,
                    "Property pick lost layer settings on fresh placement: " + picked);
            BlockState target = block.getDefaultState().with(Properties.LAYERS, 3);
            if (block instanceof LayerMultifaceBlock) target = target.with(LayerMultifaceBlock.DOWN, true);
            world.states.put(owner.up(), target);
            var existingHit = hit(owner.up(), Direction.UP);
            player.sneaking = block instanceof LayerMultifaceBlock;
            ActionResult added = interact(world, player, Hand.MAIN_HAND, existingHit);
            require(added.isAccepted() && world.getBlockState(owner.up()) == target.with(Properties.LAYERS, 4),
                    "Property pick replaced the destination settings while thickening an existing piece: " + target);
            if (block instanceof LayerMultifaceBlock) {
                player.sneaking = false;
                // Click the neighbouring support, at a corner. The new veneer covers its touching face.
                for (Direction face : Direction.values()) {
                    reset(world);
                    var existing = block.getDefaultState().with(Properties.LAYERS, 6)
                            .with(faceProperty(face), true).with(Properties.WATERLOGGED, true);
                    var layerPos = owner.offset(face);
                    world.states.put(owner, Blocks.STONE.getDefaultState());
                    world.states.put(layerPos, existing);
                    var supportHit = new BlockHitResult(corner(owner, face), face, owner, false);
                    require(interact(world, player, Hand.MAIN_HAND, supportHit).isAccepted()
                                    && world.getBlockState(layerPos) == existing.with(faceProperty(face.getOpposite()), true)
                                    && world.writes.equals(java.util.Set.of(layerPos)),
                            "A copied multiface piece changed the wrong face at a support edge: " + face);
                    controls++;
                }
            }
            player.abilities.creativeMode = false;
            controls += 3;
        }
        int copiedFaces = 0;
        for (Block block : blocks) {
            for (BlockState source : block.getStateManager().getStates()) {
                if (source.get(Properties.LAYERS) != 2 || source.get(Properties.WATERLOGGED)) continue;
                if (block instanceof LayerMultifaceBlock && source.getCollisionShape(world, owner).isEmpty()) continue;
                for (Direction clickedFace : Direction.values()) {
                    reset(world);
                    BlockPos original = owner.add(4, 0, 0);
                    world.states.put(original, source);
                    world.states.put(owner, Blocks.STONE.getDefaultState());
                    player.sneaking = false;
                    player.abilities.creativeMode = true;
                    player.held = ErydonBlockPick.pick(world, original, world.getBlockState(original), true);
                    require(interact(world, player, Hand.MAIN_HAND, hit(owner, clickedFace)).isAccepted()
                                    && world.getBlockState(owner.offset(clickedFace)) == source,
                            "Configured layer changed facing after placement on " + clickedFace + ": " + source);
                    copiedFaces++;
                }
            }
        }
        player.abilities.creativeMode = false;
        // Ordinary clicks retain the horizontal layer item's ceiling shortcut.
        LayerBlock layer = (LayerBlock) blocks.get(3);
        reset(world);
        player.sneaking = false;
        player.held = new ItemStack(layer.asItem(), 3);
        world.states.put(owner, Blocks.STONE.getDefaultState());
        BlockState below = layer.getDefaultState().with(Properties.LAYERS, 3);
        world.states.put(owner.down(), below);
        require(interact(world, player, Hand.MAIN_HAND, hit(owner, Direction.DOWN)).isAccepted()
                        && world.getBlockState(owner.down()) == below.with(Properties.LAYERS, 4)
                        && world.writes.equals(java.util.Set.of(owner.down())) && player.held.getCount() == 2,
                "Ordinary underside placement lost the existing stack below the ceiling");
        controls++;
        System.out.println("ERYDON_LAYER_PLACEMENT_OK: paidPlacements=" + placements + " adjacent=" + adjacent
                + " stacked=" + stacked + " multifaceAdds=" + facesAdded + " controls=" + controls + " copiedFaces=" + copiedFaces
                + " families=7 faces=6 layers=1..8 water=both sneak=both originalSettings=preserved");
    }

    private static void reset(CorniceAssemblyLaunchChecks.MemoryWorld world) {
        world.states.clear(); world.entities.clear(); world.writes.clear();
    }

    private static BlockHitResult hit(BlockPos owner, Direction side) {
        Vec3d point = Vec3d.ofCenter(owner).add(side.getOffsetX() * .5, side.getOffsetY() * .5, side.getOffsetZ() * .5);
        return new BlockHitResult(point, side, owner, false);
    }

    private static BlockHitResult hitPieceSurface(BlockState state, BlockPos owner, Direction side) {
        var outline = state.getOutlineShape(EmptyBlockView.INSTANCE, owner);
        Vec3d centre = outline.getBoundingBox().offset(owner).getCenter();
        var hit = outline.raycast(centre.add(Vec3d.of(side.getVector()).multiply(2)), centre, owner);
        require(hit != null && hit.getSide() == side, "Could not target the " + side + " face of " + state);
        return hit;
    }

    private static Vec3d corner(BlockPos owner, Direction side) {
        return Vec3d.of(owner).add(side == Direction.WEST ? 0 : 1, side == Direction.DOWN ? 0 : 1,
                side == Direction.NORTH ? 0 : 1);
    }

    private static ActionResult interact(CorniceAssemblyLaunchChecks.MemoryWorld world, TestPlayer player,
                                         Hand hand, BlockHitResult hit) {
        // Vanilla bypasses the target's onUse when sneaking with an item in hand.
        if (!player.sneaking) {
            ActionResult result = world.getBlockState(hit.getBlockPos()).onUse(world, player, hand, hit);
            if (result.isAccepted()) return result;
        }
        ItemStack held = player.getStackInHand(hand);
        return held.getItem().useOnBlock(new ItemUsageContext(world, player, hand, held, hit));
    }

    private static boolean stacksOnOrdinaryClick(BlockState source, Direction side) {
        Block block = source.getBlock();
        if (block instanceof LayerMultifaceBlock) return false;
        if (side.getAxis() == Direction.Axis.Y || block instanceof PostBlock) return true;
        return (block instanceof LayerVerticalBlock || block instanceof LayerVerticalTranslucentBlock)
                && source.get(Properties.HORIZONTAL_FACING) == side.getOpposite();
    }

    private static int verifySneakTargets(CorniceAssemblyLaunchChecks.MemoryWorld world, TestPlayer player,
                                           BlockPos owner, BlockState source) {
        int checks = 0;
        player.sneaking = true;
        for (Direction side : Direction.values()) {
            // An edge shared by three faces and a recessed hit such as the multiface targeting post.
            Vec3d inside = Vec3d.ofCenter(owner).add(Vec3d.of(side.getVector()).multiply(.125));
            for (Vec3d point : List.of(corner(owner, side), inside)) {
                reset(world);
                world.states.put(owner, source);
                world.states.put(owner.offset(side), Blocks.STONE.getDefaultState());
                player.held = new ItemStack(Blocks.DIRT, 3);
                player.offHand = new ItemStack(source.getBlock(), 3);
                var hit = new BlockHitResult(point, side, owner, false);
                boolean thickens = source.getBlock() instanceof LayerMultifaceBlock;
                require(interact(world, player, Hand.OFF_HAND, hit).isAccepted() == thickens
                                && world.getBlockState(owner) == (thickens ? source.with(Properties.LAYERS, 4) : source)
                                && world.writes.equals(thickens ? java.util.Set.of(owner) : java.util.Set.of())
                                && player.held.getCount() == 3 && player.offHand.getCount() == (thickens ? 2 : 3),
                        "Offhand sneak click changed a blocked layer: " + source + " " + hit);
                if (!thickens) {
                    world.states.remove(owner.offset(side));
                    require(interact(world, player, Hand.OFF_HAND, hit).isAccepted()
                                    && world.getBlockState(owner) == source
                                    && world.getBlockState(owner.offset(side)).isOf(source.getBlock())
                                    && player.offHand.getCount() == 2,
                            "Offhand sneak click failed to place separately: " + source + " " + hit);
                }
                checks++;
            }
            reset(world);
            world.states.put(owner, Blocks.STONE.getDefaultState());
            world.states.put(owner.offset(side), source);
            player.held = new ItemStack(source.getBlock(), 3);
            require(!interact(world, player, Hand.MAIN_HAND, hit(owner, side)).isAccepted()
                            && world.writes.isEmpty() && player.held.getCount() == 3,
                    "Sneaking through a different target thickened a neighbouring layer: " + source + " " + side);
            checks++;
        }
        player.offHand = ItemStack.EMPTY;
        return checks;
    }

    private static boolean hasFace(BlockState state, Direction face) {
        return state.get(faceProperty(face));
    }

    private static BooleanProperty faceProperty(Direction face) {
        return switch (face) {
            case NORTH -> LayerMultifaceBlock.NORTH;
            case SOUTH -> LayerMultifaceBlock.SOUTH;
            case WEST -> LayerMultifaceBlock.WEST;
            case EAST -> LayerMultifaceBlock.EAST;
            case UP -> LayerMultifaceBlock.UP;
            case DOWN -> LayerMultifaceBlock.DOWN;
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static TestPlayer player(World world) throws Exception {
        TestPlayer player = DoubleColumnRepairLaunchProbe.allocate(TestPlayer.class);
        player.fixture = world;
        player.abilities = new PlayerAbilities();
        player.offHand = ItemStack.EMPTY;
        Field pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(player, new Vec3d(4, 4, 4));
        return player;
    }

    static final class TestPlayer extends PlayerEntity {
        World fixture;
        ItemStack held;
        ItemStack offHand;
        boolean sneaking;
        PlayerAbilities abilities;
        private TestPlayer() { super(null, BlockPos.ORIGIN, 0, new GameProfile(java.util.UUID.randomUUID(), "fixture")); }
        @Override public World getWorld() { return fixture; }
        @Override public ItemStack getStackInHand(Hand hand) { return hand == Hand.MAIN_HAND ? held : offHand; }
        @Override public ItemStack getMainHandStack() { return held; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean isDescending() { return false; }
        @Override public Direction getHorizontalFacing() { return Direction.NORTH; }
        @Override public PlayerAbilities getAbilities() { return abilities; }
        @Override public boolean isCreative() { return abilities.creativeMode; }
        @Override public boolean isSpectator() { return false; }
    }
}
