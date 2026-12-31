package com.oliver.erydon.block;

import com.oliver.erydon.HighPolishSettings;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Box;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.erydon.block.ColumnBlock.*;

/** Calls the real onUse/state callbacks before client startup; no window or save. */
public final class GothicColumnControlsLaunchProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            pilasterChecks();
            Box bareBounds = rawPillarBounds(false);
            Box diagonalBounds = rawPillarBounds(true);
            int cases = 0;
            Player player = emptyHandedPlayer();
            largeColumnPlacement(player);
            for (String family : List.of("gothic", "square", "circular")) {
                List<String> prefixes = family.equals("gothic")
                        ? HighPolishSettings.MATERIALS.stream().flatMap(material ->
                                java.util.stream.Stream.of(material, material + "_aged")).toList()
                        : List.of("control_probe");
                for (String prefix : prefixes) {
                    ColumnBlock block = Registry.register(Registries.BLOCK,
                            new Identifier("erydon", prefix + "_column_" + family),
                            new ColumnBlock(Block.Settings.copy(Blocks.STONE)));
                    for (Direction side : Direction.Type.HORIZONTAL) for (Orientation orientation : Orientation.values()) {
                        TestWorld world = allocate(TestWorld.class);
                        player.level = world;
                        world.states = new HashMap<>();
                        for (int y = 0; y < 3; y++) world.states.put(new BlockPos(0, y, 0), block.getDefaultState()
                                .with(PART, y == 0 ? ColumnPart.BASE : y == 2 ? ColumnPart.CAPITAL : ColumnPart.PILLAR)
                                .with(CAPITAL_ORIENTATION, orientation));
                        CapitalStyle[] cycle = family.equals("circular")
                                ? new CapitalStyle[]{CapitalStyle.GUILLOCHE, CapitalStyle.NARROW, CapitalStyle.NONE, CapitalStyle.GEORGIAN}
                                : family.equals("gothic") ? new CapitalStyle[]{CapitalStyle.NONE, CapitalStyle.GEORGIAN}
                                : new CapitalStyle[]{CapitalStyle.GUILLOCHE, CapitalStyle.NONE, CapitalStyle.GEORGIAN};
                        BlockPos top = new BlockPos(0, 2, 0);
                        for (CapitalStyle expected : cycle) {
                            player.held = expected == CapitalStyle.NONE ? Items.STONE.getDefaultStack() : ItemStack.EMPTY;
                            require(block.onUse(world.getBlockState(top), world, top, player, Hand.MAIN_HAND,
                                    hit(top, side, .7)) == ActionResult.SUCCESS, "Capital side-click was not handled: " + family);
                            for (BlockState state : world.states.values()) {
                                require(state.get(CAPITAL) == expected, "Side-click lost the selected capital in the stack");
                                require(state.get(BASE) == BaseStyle.FULL && state.get(CAPITAL_ORIENTATION) == orientation,
                                        "Capital cycling changed another option");
                                require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(state)) == state,
                                        "Column capital failed a saved-state round trip");
                            }
                            BlockState state = world.getBlockState(top);
                            require(withRecalculatedPart(state, true, false).get(CAPITAL) == expected,
                                    "Structural recalculation reset the capital option");
                            if (expected == CapitalStyle.NONE) {
                                checkSidePlacement(block, world, top, player, side);
                                checkSidePlacement(block, world, top.down(), player, side);
                                checkSidePlacement(block, world, BlockPos.ORIGIN, player, side);
                            }
                            if (family.equals("gothic") && expected == CapitalStyle.NONE) {
                                var collision = state.getCollisionShape(world, top);
                                Box bounds = collision.getBoundingBox();
                                Box raw = orientation == Orientation.DIAGONAL ? diagonalBounds : bareBounds;
                                require(Math.abs(bounds.minX - raw.minX) < 1e-8 && Math.abs(bounds.maxX - raw.maxX) < 1e-8
                                                && Math.abs(bounds.minZ - raw.minZ) < 1e-8 && Math.abs(bounds.maxZ - raw.maxZ) < 1e-8,
                                        "Bare Gothic collision does not match the turned shaft");
                                require(collision == state.getOutlineShape(world, top), "Bare top outline differs from cached collision");
                            }
                            cases++;
                        }
                        BlockState before = world.getBlockState(top);
                        require(block.onUse(before, world, top, player, Hand.MAIN_HAND, hit(top, Direction.UP, 1)) == ActionResult.PASS,
                                "Top click intercepted ordinary block placement");
                        player.held = Items.DEBUG_STICK.getDefaultStack();
                        require(block.onUse(before, world, top, player, Hand.MAIN_HAND, hit(top, side, .7)) == ActionResult.PASS,
                                "Vanilla debug-stick cycling was intercepted");
                        player.held = ItemStack.EMPTY;
                        if (family.equals("gothic")) {
                            require(block.onUse(world.getBlockState(BlockPos.ORIGIN), world, BlockPos.ORIGIN, player,
                                    Hand.MAIN_HAND, hit(BlockPos.ORIGIN, side, .2)) == ActionResult.PASS,
                                    "Fixed Gothic base acquired a nonfunctional narrow option");
                        }
                        if (!family.equals("circular")) checkTurn(block, world, player, side, orientation);
                    }
                }
            }
            ArchitecturalInteractionChecks.run();
            System.out.println("ERYDON_GOTHIC_COLUMN_CONTROLS_OK cases=" + cases
                    + " GothicFinishes=54 sideClicks=all4 gothic=georgian,none savedStates=preserved recalc=preserved");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void checkTurn(ColumnBlock block, TestWorld world, Player player, Direction side,
                                  Orientation original) throws Exception {
        var base = BlockPos.ORIGIN;
        var top = base.up(2);
        for (var click : List.of(base, base.up(), top)) {
            player.sneak = true;
            for (var expected : List.of(original.next(), original)) {
                require(block.onUse(world.getBlockState(click), world, click, player, Hand.MAIN_HAND,
                        hit(click, side, .2)) == ActionResult.CONSUME, "Server did not consume the turn");
                for (var cell : List.of(base, base.up(), top)) {
                    var s = world.getBlockState(cell);
                    require(s.get(BASE_ORIENTATION) == expected && s.get(CAPITAL_ORIENTATION) == expected
                            && ColumnComponents.orientation(s) == expected, "Turn missed " + cell);
                    require(s.get(BASE) == BaseStyle.FULL && s.get(CAPITAL) == CapitalStyle.GEORGIAN,
                            "Turning changed the selected style");
                    require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(s)) == s,
                            "Lost turn on round trip");
                }
                var shaft = world.getBlockState(base.up());
                var bare = world.getBlockState(top).with(CAPITAL, CapitalStyle.NONE);
                require(shaft.getCollisionShape(world, base.up()) == bare.getOutlineShape(world, top),
                        "Bare top and shaft use different shapes");
                require(ColumnComponents.orientation(block.placementBetween(block.getDefaultState(), bare,
                        Blocks.AIR.getDefaultState(), false)) == expected, "Extension lost turn");
            }
            player.sneak = false;
        }
        player.held = Items.DEBUG_STICK.getDefaultStack();
        var use = net.minecraft.item.DebugStickItem.class.getDeclaredMethod("use",
                net.minecraft.entity.player.PlayerEntity.class, BlockState.class, net.minecraft.world.WorldAccess.class,
                BlockPos.class, boolean.class, ItemStack.class);
        use.setAccessible(true);
        for (var prop : List.of(BASE_ORIENTATION, CAPITAL_ORIENTATION)) {
            player.held.getOrCreateSubNbt("DebugProperty").putString(Registries.BLOCK.getId(block).toString(), prop.getName());
            use.invoke(Items.DEBUG_STICK, player, world.getBlockState(base.up()), world, base.up(), true, player.held);
            for (var s : world.states.values()) {
                var expected = prop == BASE_ORIENTATION ? original.next() : original;
                require(s.get(BASE_ORIENTATION) == expected && s.get(CAPITAL_ORIENTATION) == expected,
                        "Debug stick left split orientation");
            }
        }
        player.held = ItemStack.EMPTY;
    }

    private static Player emptyHandedPlayer() throws Exception {
        Player player = allocate(Player.class);
        player.held = ItemStack.EMPTY;
        player.holdingHand = Hand.MAIN_HAND;
        return player;
    }

    private static void checkSidePlacement(Block block, ServerWorld world, BlockPos pos, Player player, Direction side) {
        BlockState before = world.getBlockState(pos);
        player.sneak = true;
        player.held = Items.STONE.getDefaultStack();
        for (Hand buildingHand : Hand.values()) {
            player.holdingHand = buildingHand;
            // Minecraft can try both hands, including after an obstructed placement.
            for (Hand hand : Hand.values()) {
                require(block.onUse(before, world, pos, player, hand, hit(pos, side, .7)) == ActionResult.PASS,
                        "Column intercepted side placement with " + buildingHand + " on " + side
                                + ", capital changed from " + before.get(CAPITAL) + " to " + world.getBlockState(pos).get(CAPITAL));
                require(world.getBlockState(pos) == before, "Placement changed the column style");
            }
        }
        player.sneak = false;
        player.holdingHand = Hand.MAIN_HAND;
        player.held = ItemStack.EMPTY;
    }

    private static void largeColumnPlacement(Player player) throws Exception {
        var block = new DoubleCircularColumnBlock(Block.Settings.copy(Blocks.STONE));
        var world = CorniceAssemblyLaunchChecks.world();
        player.level = world;
        var top = BlockPos.ORIGIN;
        world.states.put(top, block.getDefaultState().with(CAPITAL, CapitalStyle.NONE)
                .with(DoubleCircularColumnBlock.SECTION, DoubleCircularColumnBlock.Section.CAPITAL_UPPER));
        for (Direction side : Direction.Type.HORIZONTAL) checkSidePlacement(block, world, top, player, side);
        require(block.onUse(world.getBlockState(top), world, top, player, Hand.MAIN_HAND,
                hit(top, Direction.NORTH, .7)) == ActionResult.SUCCESS
                && world.getBlockState(top).get(CAPITAL) == CapitalStyle.GEORGIAN,
                "Empty-hand style control stopped working on large columns");
    }

    private static BlockState place(CircularPilasterBlock b, TestWorld w, Direction side) {
        return b.getPlacementState(new net.minecraft.item.AutomaticItemPlacementContext(w, BlockPos.ORIGIN,
                Direction.EAST, Items.STONE.getDefaultStack(), side));
    }

    private static void pilasterChecks() throws Exception {
        var ids = new java.util.ArrayList<Identifier>();
        require(com.oliver.erydon.migration.ErydonIdMigration.canonicalPath("aganite_column_circular_aged")
                .equals("aganite_aged_column_circular"), "Unexpected aged source alias");
        for (String mat : HighPolishSettings.MATERIALS) for (String finish : List.of("", "_aged")) {
            String src = mat + finish + "_column_circular";
            Registry.register(Registries.BLOCK, new Identifier("erydon", src),
                    new ColumnBlock(Block.Settings.copy(Blocks.STONE).nonOpaque()));
            ids.add(new Identifier("erydon", src + "_pilaster"));
        }
        var register = com.oliver.erydon.ModBlocks.class.getDeclaredMethod("registerCircularPilasters");
        register.setAccessible(true);
        register.invoke(null);
        require(ids.size() == 54, "Wrong finish matrix");
        for (var id : ids) {
            var block = Registries.BLOCK.get(id);
            require(block instanceof CircularPilasterBlock && Registries.ITEM.get(id) instanceof net.minecraft.item.BlockItem item
                    && item.getBlock() == block, "Missing block/item " + id);
        }
        var b = (CircularPilasterBlock) Registries.BLOCK.get(ids.get(0));
        var f = CircularPilasterBlock.FACING;
        var s = b.getDefaultState();
        var w = allocate(TestWorld.class);
        w.states = new HashMap<>();
        w.locks = new net.minecraft.world.PersistentStateManager(new java.io.File("pilaster-memory-only"), null);
        var p = BlockPos.ORIGIN;
        require(s.get(f) == Direction.NORTH && place(b,w,Direction.UP).get(f) == Direction.WEST
                && place(b,w,Direction.DOWN).get(f) == Direction.WEST, "Independent facing");
        for (Direction side : Direction.Type.HORIZONTAL) {
            var wall = place(b,w,side);
            require(wall.get(f) == side && wall.get(PART) == ColumnPart.PLINTH, "Wall facing");
            require(wall.rotate(net.minecraft.util.BlockRotation.CLOCKWISE_90).get(f) == side.rotateYClockwise()
                    && wall.mirror(net.minecraft.util.BlockMirror.LEFT_RIGHT).get(f)
                    == (side.getAxis() == Direction.Axis.Z ? side.getOpposite() : side)
                    && wall.mirror(net.minecraft.util.BlockMirror.FRONT_BACK).get(f)
                    == (side.getAxis() == Direction.Axis.X ? side.getOpposite() : side), "Transform");
        }
        w.states.put(p.down(2), Registries.BLOCK.get(ids.get(1)).getDefaultState().with(f, Direction.EAST));
        w.states.put(p.down(), s.with(f, Direction.EAST).with(BASE_ORIENTATION, Orientation.DIAGONAL)
                .with(CAPITAL_ORIENTATION, Orientation.DIAGONAL).with(CAPITAL, CapitalStyle.NONE));
        w.states.put(p.up(), s.with(f, Direction.SOUTH));
        var ext = place(b,w,Direction.UP);
        var under = place(b,w,Direction.DOWN);
        require(ext.get(f) == Direction.EAST && ext.get(PART) == ColumnPart.CAPITAL
                && ext.get(CAPITAL) == CapitalStyle.GEORGIAN && ext.get(BASE_ORIENTATION) == Orientation.DIAGONAL
                && ext.get(CAPITAL_ORIENTATION) == Orientation.DIAGONAL, "Top extension options");
        require(under.get(f) == Direction.SOUTH && under.get(PART) == ColumnPart.BASE
                && under.get(BASE_ORIENTATION) == Orientation.STRAIGHT, "Underside extension");
        require(place(b,w,Direction.NORTH).get(PART) == ColumnPart.PLINTH, "Wall placement joined cross-facing stack");
        w.states.put(p, ext.with(PART, ColumnPart.PILLAR).with(BASE, BaseStyle.NARROW));
        require(b.recalcCluster(w,p).positions().equals(java.util.Set.of(p,p.down()))
                && w.getBlockState(p) == ext.with(BASE, BaseStyle.NARROW)
                && w.getBlockState(p.down()).get(PART) == ColumnPart.BASE, "Recalc crossed edge or reset options");

        var player = emptyHandedPlayer();
        player.level = w;
        var bare = w.getBlockState(p).with(CAPITAL, CapitalStyle.NONE);
        var shaft = bare.with(PART, ColumnPart.PILLAR);
        w.states.put(p, shaft);
        for (Direction side : Direction.Type.HORIZONTAL) {
            require(b.getStateForNeighborUpdate(shaft, side, Blocks.STONE.getDefaultState(), w, p, p.offset(side)) == shaft,
                    "Side placement recalculated a pending shaft");
        }
        require(b.getStateForNeighborUpdate(shaft, Direction.UP, w.getBlockState(p.up()), w, p, p.up()) == bare,
                "Vertical change failed to restore the bare top");
        w.states.put(p, bare);
        checkSidePlacement(b, w, p, player, Direction.NORTH);
        var sideHit = hit(p,Direction.NORTH,.75);
        for (int i = 0; i < 3; i++) b.onUse(w.getBlockState(p),w,p,player,Hand.MAIN_HAND,sideHit);
        player.sneak = true;
        b.onUse(w.getBlockState(p),w,p,player,Hand.MAIN_HAND,sideHit);
        for (var cell : List.of(p,p.down())) {
            var state = w.getBlockState(cell);
            require(state.get(CAPITAL) == CapitalStyle.NARROW && state.get(CAPITAL_ORIENTATION) == Orientation.STRAIGHT
                    && state.get(f) == Direction.EAST, "Stack control changed wall plane or missed member");
        }
        require(w.getBlockState(p.up()) == s.with(f,Direction.SOUTH)
                && w.getBlockState(p.down(2)).get(CAPITAL) == CapitalStyle.GEORGIAN, "Control leaked");
        player.held = Items.DEBUG_STICK.getDefaultStack();
        require(b.onUse(w.getBlockState(p),w,p,player,Hand.MAIN_HAND,sideHit) == ActionResult.PASS,
                "Sneak-debug must reach the reversible option handler");
        // Existing manual locks remain valid, but the player-facing controls never assign a structural role.
        com.oliver.erydon.state.ClusterManualLockState.toggleLocked(w,
                com.oliver.erydon.state.ClusterManualLockState.COLUMN_SCOPE, p);
        w.states.put(p,w.getBlockState(p).with(PART, ColumnPart.PLINTH));
        require(!b.recalcCluster(w,p).recalculated() && w.getBlockState(p).get(PART) == ColumnPart.PLINTH,
                "Manual debug part was rebuilt");
        player.sneak = false;
        player.held.getOrCreateSubNbt("DebugProperty").putString(ids.get(0).toString(), "facing");
        var use = net.minecraft.item.DebugStickItem.class.getDeclaredMethod("use",
                net.minecraft.entity.player.PlayerEntity.class, BlockState.class, net.minecraft.world.WorldAccess.class,
                BlockPos.class, boolean.class, ItemStack.class);
        use.setAccessible(true);
        w.lastFlags = 0;
        use.invoke(Items.DEBUG_STICK,player,w.getBlockState(p),w,p,true,player.held);
        require(w.getBlockState(p).get(f) == Direction.EAST && w.getBlockState(p).get(PART) == ColumnPart.PLINTH
                        && w.getBlockState(p.down()).get(f) == Direction.EAST
                        && player.held.getOrCreateSubNbt("DebugProperty").getString(ids.get(0).toString())
                                .equals(BASE_ORIENTATION.getName()),
                "Debug stick reset a saved part or exposed a detached facing");
        System.out.println("ERYDON_CIRCULAR_PILASTER_CONTROLS_OK");
    }

    private static BlockHitResult hit(BlockPos pos, Direction side, double height) {
        return new BlockHitResult(new Vec3d(pos.getX() + .5, pos.getY() + height, pos.getZ() + .5), side, pos, false);
    }

    private static Box rawPillarBounds(boolean diagonal) throws Exception {
        String path = "assets/erydon/authoring_models/block/column/gothic/column_gothic_pillar.json";
        double minX = Double.POSITIVE_INFINITY, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
        try (var input = GothicColumnControlsLaunchProbe.class.getClassLoader().getResourceAsStream(path)) {
            require(input != null, "Missing authored Gothic pillar for collision proof");
            var document = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var raw : document.getAsJsonArray("elements")) {
                var element = raw.getAsJsonObject();
                var from = element.getAsJsonArray("from");
                var to = element.getAsJsonArray("to");
                var rotation = element.getAsJsonObject("rotation");
                require(rotation == null || "y".equals(rotation.get("axis").getAsString()), "Unexpected Gothic shaft rotation");
                double angle = rotation == null ? 0 : Math.toRadians(rotation.get("angle").getAsDouble());
                double ox = rotation == null ? 8 : rotation.getAsJsonArray("origin").get(0).getAsDouble();
                double oz = rotation == null ? 8 : rotation.getAsJsonArray("origin").get(2).getAsDouble();
                for (double x : new double[]{from.get(0).getAsDouble(), to.get(0).getAsDouble()}) {
                    for (double z : new double[]{from.get(2).getAsDouble(), to.get(2).getAsDouble()}) {
                        double rx = (ox + (x - ox) * Math.cos(angle) + (z - oz) * Math.sin(angle)) / 16;
                        double rz = (oz - (x - ox) * Math.sin(angle) + (z - oz) * Math.cos(angle)) / 16;
                        if (diagonal) {
                            double x0 = rx;
                            rx = .5 + (x0 - rz) / Math.sqrt(2);
                            rz = .5 + (x0 + rz - 1) / Math.sqrt(2);
                        }
                        minX = Math.min(minX, rx); maxX = Math.max(maxX, rx);
                        minZ = Math.min(minZ, rz); maxZ = Math.max(maxZ, rz);
                    }
                }
            }
        }
        return new Box(minX, 0, minZ, maxX, 1, maxZ);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((sun.misc.Unsafe) field.get(null)).allocateInstance(type));
    }

    private static final class TestWorld extends ServerWorld {
        Map<BlockPos, BlockState> states;
        int lastFlags;
        net.minecraft.world.PersistentStateManager locks;
        @Override public net.minecraft.world.PersistentStateManager getPersistentStateManager() { return locks; }
        @Override public net.minecraft.world.border.WorldBorder getWorldBorder() { return new net.minecraft.world.border.WorldBorder(); }
        @Override public boolean canPlayerModifyAt(net.minecraft.entity.player.PlayerEntity player, BlockPos pos) { return true; }
        @Override public boolean isChunkLoaded(BlockPos pos) { return true; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        private TestWorld() { super(null, null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags) {
            lastFlags = flags;
            states.put(pos.toImmutable(), state);
            return true;
        }
    }

    private static final class Player extends ServerPlayerEntity {
        ItemStack held;
        Hand holdingHand;
        ServerWorld level;
        @Override public ServerWorld getServerWorld() { return level; }
        @Override public boolean canModifyBlocks() { return true; }
        private Player() { super(null, null, null); }
        @Override public ItemStack getStackInHand(Hand hand) {
            return hand == holdingHand ? held : ItemStack.EMPTY;
        }
        boolean sneak;
        @Override public boolean isSneaking() { return sneak; }
        @Override public boolean shouldCancelInteraction() { return sneak; }
        @Override public boolean isCreativeLevelTwoOp() { return true; }
        @Override public void sendMessageToClient(Text text, boolean overlay) { }
        @Override public void sendMessage(Text text, boolean overlay) { }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
