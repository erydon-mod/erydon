package com.oliver.erydon.block;

import com.mojang.authlib.GameProfile;
import com.oliver.erydon.item.GlazingVerticalDiagonalItem;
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
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.oliver.erydon.block.GlazingVerticalSlopeBlock.FACING;
import static com.oliver.erydon.block.GlazingVerticalSlopeBlock.WATERLOGGED;

/** Real outline raycasts and paid BlockItem entrypoints, without a client or a saved world. */
public final class GlazingVerticalDiagonalPlacementLaunchChecks {
    private GlazingVerticalDiagonalPlacementLaunchChecks() { }

    public static void run() throws Exception {
        List<Block> blocks = new ArrayList<>();
        for (String finish : List.of("tinted", "silver", "crystal", "bronze")) {
            Identifier id = new Identifier("erydon", "glazing_framed_" + finish + "_vertical_diagonal");
            if (!Registries.BLOCK.containsId(id)) {
                Block block = Registry.register(Registries.BLOCK, id,
                        new GlazingVerticalSlopeBlock(Block.Settings.copy(Blocks.GLASS)));
                Registry.register(Registries.ITEM, id, new GlazingVerticalDiagonalItem(block, new Item.Settings()));
            }
            Block block = Registries.BLOCK.get(id);
            require(block.asItem() instanceof GlazingVerticalDiagonalItem, "Missing diagonal glazing placement item: " + id);
            block.getStateManager().getStates().forEach(BlockState::initShapeCache);
            blocks.add(block);
        }
        var world = CorniceAssemblyLaunchChecks.world();
        TestPlayer player = DoubleColumnRepairLaunchProbe.allocate(TestPlayer.class);
        player.fixture = world;
        player.abilities = new PlayerAbilities();
        var abilitiesField = PlayerEntity.class.getDeclaredField("abilities"); abilitiesField.setAccessible(true);
        abilitiesField.set(player, player.abilities);
        var registriesField = World.class.getDeclaredField("registryManager"); registriesField.setAccessible(true);
        registriesField.set(world, net.minecraft.registry.DynamicRegistryManager.of(Registries.REGISTRIES));
        var posField = Entity.class.getDeclaredField("pos"); posField.setAccessible(true);
        posField.set(player, new Vec3d(4, 4, 4));
        int placements = 0, ends = 0, stacks = 0, sneakControls = 0, controls = 0;
        for (int finish = 0; finish < blocks.size(); finish++) for (int crossFinish : new int[]{0, 1}) {
            Block held = blocks.get(finish), support = blocks.get((finish + crossFinish) % blocks.size());
            for (BlockPos owner : List.of(new BlockPos(15, 6, 15), new BlockPos(-16, 6, -16))) {
                for (Direction facing : Direction.Type.HORIZONTAL) for (Direction look : Direction.Type.HORIZONTAL) {
                    for (boolean sourceWet : new boolean[]{false, true}) for (boolean targetWet : new boolean[]{false, true}) {
                        BlockState source = support.getDefaultState().with(FACING, facing).with(WATERLOGGED, sourceWet);
                        for (Direction side : Direction.values()) for (boolean sneak : new boolean[]{false, true}) {
                            for (Vec3d local : edgePoints(side)) {
                                reset(world, player);
                                player.facing = look; player.sneaking = sneak; player.held = new ItemStack(held.asItem(), 3);
                                world.states.put(owner, source);
                                BlockHitResult hit = ray(source, world, owner, rotate(local, facing), rotate(side, facing));
                                BlockPos target = sneak ? owner.offset(hit.getSide()) : extension(owner, facing, hit.getSide());
                                if (targetWet) world.states.put(target, Blocks.WATER.getDefaultState());
                                Direction expectedFacing = sneak ? oldFacing(hit, look) : facing;
                                ItemUsageContext use = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit);
                                // Exercise direct place as well as the ordinary useOnBlock entrypoint.
                                ActionResult result = placements % 2 == 0
                                        ? ((BlockItem) held.asItem()).useOnBlock(use)
                                        : ((BlockItem) held.asItem()).place(new ItemPlacementContext(use));
                                require(result.isAccepted(), "Edge placement failed: " + source + " " + hit.getSide() + " sneak=" + sneak);
                                BlockState placed = world.getBlockState(target);
                                require(placed.isOf(held) && placed.get(FACING) == expectedFacing
                                                && placed.get(WATERLOGGED) == targetWet && world.getBlockState(owner) == source,
                                        "Edge click lost the target, finish, direction, water or source: " + source + " " + hit.getSide());
                                require(world.writes.equals(Set.of(target)) && player.held.getCount() == 2,
                                        "Edge placement wrote another cell or consumed other than one pane");
                                if (sneak) sneakControls++;
                                else if (hit.getSide().getAxis() == Direction.Axis.Y) stacks++;
                                else {
                                    // Both meshes must reach the exact same world-space corner.
                                    Vec3d corner = Vec3d.of(owner).add(target.getX() > owner.getX() ? 1 : 0, .5,
                                            target.getZ() > owner.getZ() ? 1 : 0);
                                    require(contains(source.getOutlineShape(world, owner), corner.subtract(Vec3d.of(owner)))
                                                    && contains(placed.getOutlineShape(world, target), corner.subtract(Vec3d.of(target))),
                                            "Diagonal extension failed to meet the original pane's corner");
                                    ends++;
                                }
                                placements++;
                            }
                        }
                    }
                }
            }
        }

        for (Block held : blocks) for (Direction facing : Direction.Type.HORIZONTAL) for (Direction side : Direction.values()) {
            BlockPos owner = new BlockPos(15, 6, -16);
            BlockState source = held.getDefaultState().with(FACING, facing);
            reset(world, player); player.facing = Direction.SOUTH; player.held = new ItemStack(held.asItem(), 3);
            world.states.put(owner, source);
            BlockHitResult hit = ray(source, world, owner, rotate(edgePoints(side).get(0), facing), rotate(side, facing));
            BlockPos target = extension(owner, facing, hit.getSide());
            // A blocked diagonal end must fail in place, with no cardinal fallback.
            world.states.put(target, Blocks.STONE.getDefaultState());
            require(!place(held, world, player, hit).isAccepted() && world.writes.isEmpty() && player.held.getCount() == 3,
                    "Blocked extension overwrote a cell, fell back sideways, or consumed a pane"); controls++;
            world.states.remove(target);
            // An occupied cardinal neighbour is irrelevant to a clear diagonal end.
            if (hit.getSide().getAxis().isHorizontal()) {
                BlockPos cardinal = owner.offset(hit.getSide()); world.states.put(cardinal, Blocks.STONE.getDefaultState());
                require(place(held, world, player, hit).isAccepted() && world.writes.equals(Set.of(target))
                                && world.getBlockState(cardinal).isOf(Blocks.STONE),
                        "Vanilla cardinal precheck prevented an unobstructed diagonal extension"); controls++;
            }
            for (int rejection = 0; rejection < 4; rejection++) {
                reset(world, player); player.held = new ItemStack(held.asItem(), 3); world.states.put(owner, source);
                if (rejection == 0) world.placementAllowed = false;
                if (rejection == 1) world.writeAllowed = false;
                if (rejection == 2) world.modificationAllowed = false;
                if (rejection == 3) player.mayPlace = false;
                require(!place(held, world, player, hit).isAccepted() && world.writes.isEmpty()
                                && player.held.getCount() == 3 && world.getBlockState(owner) == source,
                        "Rejected destination placement changed paid blocks: " + rejection); controls++;
            }
            reset(world, player); world.states.put(owner, source); player.held = new ItemStack(held.asItem(), 3);
            player.abilities.creativeMode = true;
            require(place(held, world, player, hit).isAccepted() && player.held.getCount() == 3,
                    "Creative extension consumed a pane"); controls++;
        }

        for (int finish = 0; finish < blocks.size(); finish++) for (Direction facing : Direction.Type.HORIZONTAL) {
            Block held = blocks.get(finish), support = blocks.get((finish + 1) % blocks.size());
            BlockPos owner = new BlockPos(15, 6, -16);
            BlockState source = support.getDefaultState().with(FACING, facing);
            for (boolean allowed : new boolean[]{false, true}) {
                reset(world, player); world.states.put(owner, source); player.facing = Direction.NORTH;
                player.held = new ItemStack(held.asItem(), 3); player.abilities.allowModifyWorld = false;
                var restrictions = new net.minecraft.nbt.NbtList();
                restrictions.add(net.minecraft.nbt.NbtString.of(allowed ? Registries.BLOCK.getId(support).toString() : "minecraft:dirt"));
                player.held.getOrCreateNbt().put("CanPlaceOn", restrictions);
                BlockHitResult hit = ray(source, world, owner, rotate(edgePoints(Direction.EAST).get(0), facing), rotate(Direction.EAST, facing));
                BlockPos target = extension(owner, facing, hit.getSide());
                require(place(held, world, player, hit).isAccepted() == allowed
                                && world.writes.equals(allowed ? Set.of(target) : Set.of())
                                && player.held.getCount() == (allowed ? 2 : 3),
                        "Adventure CanPlaceOn did not test the actual clicked cross-finish pane"); controls++;
            }
            for (boolean ceiling : new boolean[]{false, true}) {
                reset(world, player); player.held = new ItemStack(held.asItem(), 3); player.facing = facing;
                BlockPos edge = new BlockPos(15, ceiling ? 319 : -64, -16); world.states.put(edge, source);
                Direction side = ceiling ? Direction.UP : Direction.DOWN;
                BlockHitResult hit = ray(source, world, edge, rotate(edgePoints(side).get(0), facing), side);
                require(!place(held, world, player, hit).isAccepted() && world.writes.isEmpty() && player.held.getCount() == 3,
                        "Vertical extension escaped the build height"); controls++;
            }
            reset(world, player); player.held = new ItemStack(held.asItem(), 3); player.facing = facing;
            BlockPos edge = new BlockPos(1, 6, 1); world.states.put(edge, source);
            world.border.setCenter(0, 0); world.border.setSize(4);
            // Select the east-going end of either diagonal, just inside the x=2 border.
            Direction raySide = Direction.EAST;
            Vec3d local = facing.getAxis() == Direction.Axis.Z ? new Vec3d(1, .5, .03125) : new Vec3d(1, .5, .96875);
            BlockHitResult hit = ray(source, world, edge, local, raySide);
            require(!place(held, world, player, hit).isAccepted() && world.writes.isEmpty() && player.held.getCount() == 3,
                    "Diagonal extension crossed the world border"); controls++;
        }

        // Broad internal faces and fresh solid supports retain their existing yaw/quadrant controls.
        for (Block held : blocks) for (Direction look : Direction.Type.HORIZONTAL) for (Direction facing : Direction.Type.HORIZONTAL) {
            BlockPos owner = new BlockPos(-16, 6, 15);
            BlockState source = held.getDefaultState().with(FACING, facing);
            for (Direction side : Direction.Type.HORIZONTAL) {
                reset(world, player); player.facing = look; player.held = new ItemStack(held.asItem(), 3);
                world.states.put(owner, source);
                BlockHitResult hit = ray(source, world, owner, new Vec3d(.5, .5, .5), side);
                require(place(held, world, player, hit).isAccepted()
                                && world.writes.equals(Set.of(owner.offset(hit.getSide())))
                                && world.getBlockState(owner.offset(hit.getSide())).get(FACING) == look.getOpposite(),
                        "A broad pane face unexpectedly became an end continuation"); controls++;
            }
            for (Direction side : Direction.values()) for (double x : new double[]{.2, .8}) for (double z : new double[]{.2, .8}) {
                reset(world, player); player.facing = look; player.held = new ItemStack(held.asItem(), 3);
                world.states.put(owner, Blocks.STONE.getDefaultState());
                Vec3d point = Vec3d.of(owner).add(side == Direction.EAST ? 1 : side == Direction.WEST ? 0 : x,
                        side == Direction.UP ? 1 : side == Direction.DOWN ? 0 : .5,
                        side == Direction.SOUTH ? 1 : side == Direction.NORTH ? 0 : z);
                BlockHitResult hit = new BlockHitResult(point, side, owner, false);
                require(place(held, world, player, hit).isAccepted()
                                && world.writes.equals(Set.of(owner.offset(side)))
                                && world.getBlockState(owner.offset(side)).get(FACING) == oldFacing(hit, look),
                        "Fresh support placement lost the original controls"); controls++;
            }
        }
        System.out.println("ERYDON_GLAZING_VERTICAL_DIAGONAL_PLACEMENT_OK: paidPlacements=" + placements + " diagonalEnds=" + ends
                + " verticalStacks=" + stacks + " sneakVanilla=" + sneakControls + " controls=" + controls
                + " finishes=4 crossFinish=true facings=4 realOutlineRays=true negative+chunkBoundaries=true water=both");
    }

    private static ActionResult place(Block held, CorniceAssemblyLaunchChecks.MemoryWorld world, TestPlayer player, BlockHitResult hit) {
        return ((BlockItem) held.asItem()).useOnBlock(new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit));
    }
    private static BlockHitResult ray(BlockState state, CorniceAssemblyLaunchChecks.MemoryWorld world, BlockPos owner, Vec3d local, Direction side) {
        Vec3d point = Vec3d.of(owner).add(local), normal = Vec3d.of(side.getVector());
        BlockHitResult hit = state.getOutlineShape(world, owner).raycast(point.add(normal.multiply(2)), point.subtract(normal.multiply(2)), owner);
        require(hit != null && hit.getSide() == side && hit.getBlockPos().equals(owner), "Actual pane edge was not targetable: " + state + " " + side);
        return hit;
    }
    private static List<Vec3d> edgePoints(Direction side) {
        return switch (side) {
            case NORTH -> List.of(new Vec3d(.96875, .5, 0));
            case EAST -> List.of(new Vec3d(1, .5, .03125));
            case SOUTH -> List.of(new Vec3d(.03125, .5, 1));
            case WEST -> List.of(new Vec3d(0, .5, .96875));
            case UP, DOWN -> List.of(new Vec3d(.96875, side == Direction.UP ? 1 : 0, .03125),
                    new Vec3d(.5, side == Direction.UP ? 1 : 0, .5),
                    new Vec3d(.03125, side == Direction.UP ? 1 : 0, .96875));
        };
    }
    private static Vec3d rotate(Vec3d point, Direction facing) {
        for (int turns = (facing.getHorizontal() - Direction.NORTH.getHorizontal() + 4) % 4; turns > 0; turns--)
            point = new Vec3d(1 - point.z, point.y, point.x);
        return point;
    }
    private static Direction rotate(Direction side, Direction facing) {
        if (side.getAxis() == Direction.Axis.Y) return side;
        for (int turns = (facing.getHorizontal() - Direction.NORTH.getHorizontal() + 4) % 4; turns > 0; turns--)
            side = side.rotateYClockwise();
        return side;
    }
    private static BlockPos extension(BlockPos owner, Direction facing, Direction side) {
        if (side.getAxis() == Direction.Axis.Y) return owner.offset(side);
        int x = side.getOffsetX(), z = side.getOffsetZ();
        boolean falling = facing == Direction.NORTH || facing == Direction.SOUTH;
        return x == 0 ? owner.add(falling ? -z : z, 0, z) : owner.add(x, 0, falling ? -x : x);
    }
    private static Direction oldFacing(BlockHitResult hit, Direction look) {
        if (hit.getSide().getAxis().isHorizontal()) return look.getOpposite();
        double x = hit.getPos().x - Math.floor(hit.getPos().x), z = hit.getPos().z - Math.floor(hit.getPos().z);
        return x < .5 ? (z < .5 ? Direction.NORTH : Direction.WEST) : (z < .5 ? Direction.EAST : Direction.SOUTH);
    }
    private static boolean contains(VoxelShape shape, Vec3d point) {
        return shape.getBoundingBoxes().stream().anyMatch(box -> box.expand(.00001).contains(point));
    }
    private static void reset(CorniceAssemblyLaunchChecks.MemoryWorld world, TestPlayer player) {
        world.states.clear(); world.entities.clear(); world.writes.clear();
        world.placementAllowed = true; world.modificationAllowed = true; world.writeAllowed = true;
        world.border.setCenter(0, 0); world.border.setSize(60000000);
        player.sneaking = false; player.mayPlace = true; player.abilities.creativeMode = false; player.abilities.allowModifyWorld = true;
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private static final class TestPlayer extends PlayerEntity {
        World fixture;
        ItemStack held;
        boolean sneaking, mayPlace;
        Direction facing;
        PlayerAbilities abilities;
        private TestPlayer() { super(null, BlockPos.ORIGIN, 0, new GameProfile(java.util.UUID.randomUUID(), "fixture")); }
        @Override public World getWorld() { return fixture; }
        @Override public ItemStack getStackInHand(Hand hand) { return held; }
        @Override public ItemStack getMainHandStack() { return held; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean isDescending() { return false; }
        @Override public Direction getHorizontalFacing() { return facing; }
        @Override public PlayerAbilities getAbilities() { return abilities; }
        @Override public boolean isCreative() { return abilities.creativeMode; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean canPlaceOn(BlockPos pos, Direction side, ItemStack stack) { return mayPlace && super.canPlaceOn(pos, side, stack); }
    }
}
