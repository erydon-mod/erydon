package com.oliver.erydon.block;

import com.oliver.erydon.state.ArchShapeCaches;
import com.oliver.erydon.state.ArchStateTransitions;
import com.oliver.erydon.item.EktabronBlockItem;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.DebugStickItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.client.render.block.BlockModels;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.Hand;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.text.Text;

import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Real Minecraft states and the production planner; no game window, save, or test JAR. */
public final class EktabronLaunchProbe implements PreLaunchEntrypoint {
    private EktabronBlock block;
    private EktabronBlock otherMaterial;
    private int cases;

    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            block = Registry.register(Registries.BLOCK, new Identifier("erydon", "ektabron_probe_first"),
                    new EktabronBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque()));
            otherMaterial = Registry.register(Registries.BLOCK, new Identifier("erydon", "ektabron_probe_second"),
                    new EktabronBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque()));
            layoutsAndTransforms();
            compactTransitions();
            sharedShapes();
            flutedEdgesAndLips();
            resizingAndLayers();
            foreignBlocksAndOwnership();
            entityClearanceAndBlockedShrink();
            unloadedAndProtected();
            stalePlansAndTallStacks();
            debugAndPaidLayers();
            adminRecalcMembership();
            com.oliver.erydon.client.model.EktabronMeshLaunchChecks.run();
            com.oliver.erydon.client.model.ArchContinuityLaunchChecks.run();
            System.out.println("ERYDON_EKTABRON_OK cases=" + cases
                    + " parts=" + EktabronLayout.PART_COUNT
                    + " states=" + block.getStateManager().getStates().size()
                    + " sharedShapeCaches=" + ArchShapeCaches.size());
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private void layoutsAndTransforms() {
        int[] expected = {0, 1, 9, 9, 21, 25, 45, 45, 69};
        Set<Integer> all = new HashSet<>();
        for (int diameter = 1; diameter <= 8; diameter++) {
            int independentCount = 0;
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
                double nearestX = Math.max(0, Math.abs(x) - .5);
                double nearestZ = Math.max(0, Math.abs(z) - .5);
                boolean intersects = nearestX * nearestX + nearestZ * nearestZ
                        < diameter * diameter / 4.0 - 1e-10;
                int index = EktabronLayout.partIndex(diameter, x, z);
                require((index >= 0) == intersects, "Positive-area circle membership changed: " + diameter + "/" + x + "/" + z);
                if (!intersects) continue;
                independentCount++;
                require(all.add(index), "Two different horizontal layouts share a saved index");
                var part = EktabronLayout.part(index);
                require(part.diameter() == diameter && part.x() == x && part.z() == z,
                        "Saved part index does not decode to its original cell");
                for (var section : EktabronBlock.Section.values()) {
                    BlockState state = block.getDefaultState().with(EktabronBlock.PART, index).with(EktabronBlock.SECTION, section);
                    for (var rotation : BlockRotation.values()) {
                        BlockState rotated = state.rotate(rotation);
                        var transformed = EktabronLayout.part(rotated.get(EktabronBlock.PART));
                        BlockPos expectedCell = new BlockPos(x, 0, z).rotate(rotation);
                        require(transformed.diameter() == diameter && transformed.x() == expectedCell.getX()
                                        && transformed.z() == expectedCell.getZ(), "Rotation moved the plinth centre");
                        require(rotated.get(EktabronBlock.SECTION) == section, "Horizontal rotation changed an end role");
                    }
                    for (var mirror : BlockMirror.values()) {
                        BlockState mirrored = state.mirror(mirror);
                        var transformed = EktabronLayout.part(mirrored.get(EktabronBlock.PART));
                        int expectedX = mirror == BlockMirror.FRONT_BACK ? -x : x;
                        int expectedZ = mirror == BlockMirror.LEFT_RIGHT ? -z : z;
                        require(transformed.x() == expectedX && transformed.z() == expectedZ,
                                "Mirror moved the plinth centre");
                        require(mirrored.mirror(mirror) == state, "Mirror lost its canonical saved state");
                    }
                    cases++;
                }
            }
            require(independentCount == expected[diameter] && EktabronLayout.parts(diameter).size() == expected[diameter],
                    "Wrong occupied circle count for diameter " + diameter);
        }
        require(all.size() == 224 && block.getStateManager().getStates().size() == 1792,
                "Ektabron state domain includes impossible layouts or extra dimensions");
    }

    private void compactTransitions() throws Exception {
        var field = net.minecraft.state.State.class.getDeclaredField("withTable");
        field.setAccessible(true);
        Object table = field.get(block.getDefaultState());
        if (Boolean.getBoolean("erydon.ektabron.foreignInitializer")) {
            require(table instanceof com.oliver.erydon.compat.state.ForeignArchStateTable,
                    "Ektabron replaced a foreign optimizer's initialized lookup");
        } else if (FabricLoader.getInstance().isModLoaded("ferritecore")) {
            require(table != null && !(table instanceof ArchStateTransitions), "Ektabron bypassed FerriteCore initialization");
            require(block.getDefaultState().getClass().getMethod("getStateMap").invoke(block.getDefaultState()) != null,
                    "FerriteCore lookup was not initialized");
        } else require(table instanceof ArchStateTransitions, "Ektabron allocated dense per-state transition tables");
        for (BlockState state : block.getStateManager().getStates()) {
            for (int part = 0; part < 224; part++) {
                BlockState changed = state.with(EktabronBlock.PART, part);
                require(changed.get(EktabronBlock.PART) == part
                                && changed.with(EktabronBlock.PART, state.get(EktabronBlock.PART)) == state,
                        "Part transition lost a canonical state");
            }
            for (var section : EktabronBlock.Section.values()) {
                require(state.with(EktabronBlock.SECTION, section).get(EktabronBlock.SECTION) == section
                                && state.with(EktabronBlock.SECTION, section).with(EktabronBlock.SECTION,
                                state.get(EktabronBlock.SECTION)) == state, "Section transition lost a canonical state");
            }
            cases++;
        }
    }

    private void sharedShapes() throws Exception {
        var cacheField = AbstractBlock.AbstractBlockState.class.getDeclaredField("shapeCache");
        cacheField.setAccessible(true);
        for (BlockState state : block.getStateManager().getStates()) {
            state.initShapeCache();
            Object shared = cacheField.get(state);
            require(shared != null && shared == ArchShapeCaches.create(state), "Ektabron shape cache was not shared");
            BlockState material = otherMaterial.getDefaultState().with(EktabronBlock.PART, state.get(EktabronBlock.PART))
                    .with(EktabronBlock.SECTION, state.get(EktabronBlock.SECTION))
                    .with(EktabronBlock.WATERLOGGED, state.get(EktabronBlock.WATERLOGGED));
            material.initShapeCache();
            require(cacheField.get(material) == shared, "Identical Ektabron geometry duplicated a cache for another stone");
            VoxelShape collision = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
            require(!collision.isEmpty(), "A registered Ektabron piece has invisible/empty collision");
            for (var axis : Direction.Axis.values()) require(collision.getMin(axis) >= -1e-7 && collision.getMax(axis) <= 1 + 1e-7,
                    "Collision escaped its owning block cell");
            require(!state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).isEmpty(), "A piece cannot be selected");
            var constructor = shared.getClass().getDeclaredConstructor(BlockState.class);
            constructor.setAccessible(true);
            Object vanilla;
            cacheField.set(state, null);
            try { vanilla = constructor.newInstance(state); }
            finally { cacheField.set(state, shared); }
            for (var field : shared.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                Object a = field.get(shared), b = field.get(vanilla);
                if (b instanceof boolean[] flags) require(java.util.Arrays.equals(flags, (boolean[]) a), "Shared side flags changed");
                else if (b instanceof VoxelShape[] shapes) {
                    for (int i = 0; i < shapes.length; i++) require(same(shapes[i], ((VoxelShape[]) a)[i]), "Shared face cache changed");
                } else if (b instanceof VoxelShape shape) require(a instanceof VoxelShape && same(shape, (VoxelShape) a), "Shared collision changed");
                else require(java.util.Objects.equals(a, b), "Shared shape/light metadata changed: " + field.getName());
            }
            var modelId = BlockModels.getModelId(state);
            require(modelId.getVariant().isEmpty() && modelId == BlockModels.getModelId(block.getDefaultState()),
                    "Ektabron allocated a model ID for every saved piece");
            cases++;
        }
        require(!BlockModels.getModelId(Blocks.OAK_LOG.getDefaultState()).getVariant().isEmpty(),
                "Shared identifiers leaked to an unrelated block family");
    }

    private void flutedEdgesAndLips() {
        for (int d = EktabronLayout.MIN_DIAMETER; d <= EktabronLayout.MAX_DIAMETER; d++) {
            // The cardinal axis runs through a full-depth flute. This point sits inside
            // the old circular body hitbox, outside the carved stone, and underneath a lip.
            double x = .5 + d / 2.0 - 1.0 / 16 - .007;
            int cellX = (int) Math.floor(x);
            int part = EktabronLayout.partIndex(d, cellX, 0);
            double localX = x - cellX;
            for (var section : EktabronBlock.Section.values()) {
                var state = block.getDefaultState().with(EktabronBlock.PART, part).with(EktabronBlock.SECTION, section);
                var shape = state.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
                var boxes = shape.getBoundingBoxes();
                require(boxes.stream().noneMatch(b -> b.contains(localX, .5, .504)), "Filled carved flute");
                require(boxes.stream().anyMatch(b -> b.contains(localX - .06, .5, .504)), "Missing carved body");
                require(boxes.stream().anyMatch(b -> b.contains(localX, .06, .504)) == section.bottom(), "Bottom lip");
                require(boxes.stream().anyMatch(b -> b.contains(localX, .94, .504)) == section.top(), "Top lip");
                require(shape == state.getRaycastShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN)
                                && shape == block.getCollisionShape(state, EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent()),
                        "Picking and collision use different Ektabron profiles");
                cases++;
            }
        }
    }

    private static boolean same(VoxelShape a, VoxelShape b) {
        return !VoxelShapes.matchesAnywhere(a, b, BooleanBiFunction.NOT_SAME);
    }

    private void resizingAndLayers() {
        BlockPos centre = new BlockPos(-17, 4, 31);
        Fixture world = seed(centre);
        for (int diameter = 1; diameter <= 8; diameter++) {
            EktabronPlacement.resize(world, anyOwned(world, centre), diameter);
            assertLayers(world, centre, diameter, 4, 4, Set.of());
            cases++;
        }
        EktabronPlacement.addLayer(world, anyOwned(world, centre), Direction.UP);
        assertLayers(world, centre, 8, 4, 5, Set.of());
        EktabronPlacement.addLayer(world, centre, Direction.DOWN);
        assertLayers(world, centre, 8, 3, 5, Set.of());
        EktabronPlacement.resize(world, centre.add(4, 1, 0), 3);
        assertLayers(world, centre, 3, 3, 5, Set.of());
        require(world.states.size() == 27, "Shrinking retained obsolete owned edge cells");
        for (int diameter = 8; diameter >= 1; diameter--) {
            EktabronPlacement.resize(world, centre, diameter);
            assertLayers(world, centre, diameter, 3, 5, Set.of());
            cases++;
        }
        // Remove a whole top layer, then settle the real neighbour callback in a fixture world.
        for (var part : EktabronLayout.parts(1)) world.states.remove(centre.add(part.x(), 1, part.z()));
        BlockState updated = block.getStateForNeighborUpdate(world.state(centre), Direction.UP,
                Blocks.AIR.getDefaultState(), access(world), centre, centre.up());
        world.states.put(centre, updated);
        require(updated.get(EktabronBlock.SECTION) == EktabronBlock.Section.TOP,
                "Removing the top did not restore the exposed top lip");
        cases++;
    }

    private void foreignBlocksAndOwnership() {
        BlockPos centre = new BlockPos(8, 6, -8);
        Fixture world = seed(centre);
        Map<BlockPos, BlockState> preserved = Map.of(
                centre.east(2), Blocks.STONE.getDefaultState(),
                centre.west(2), Blocks.OAK_SLAB.getDefaultState(),
                centre.south(2), otherMaterial.getDefaultState(),
                centre.north(2), block.getDefaultState());
        world.states.putAll(preserved);
        EktabronPlacement.resize(world, centre, 8);
        assertLayers(world, centre, 8, 6, 6, preserved.keySet());
        preserved.forEach((pos, state) -> require(world.state(pos) == state, "Growth changed a foreign block: " + pos));
        EktabronPlacement.resize(world, centre.add(4, 0, 0), 1);
        require(world.states.size() == preserved.size() + 1, "Shrink removed a foreign owner or retained old pieces");
        preserved.forEach((pos, state) -> require(world.state(pos) == state, "Shrink changed a foreign block: " + pos));
        // A fitted new layer must still be created when one cell contains an obstacle.
        world.states.put(centre.up().east(), Blocks.GLASS.getDefaultState());
        EktabronPlacement.resize(world, centre, 4);
        EktabronPlacement.addLayer(world, centre, Direction.UP);
        require(world.state(centre.up().east()).isOf(Blocks.GLASS), "Adding a fitted layer overwrote glass");
        require(world.state(centre.up()).isOf(block), "An obstruction rejected the entire new layer");
        require(world.state(centre.east()).get(EktabronBlock.SECTION) == EktabronBlock.Section.SINGLE,
                "An uncovered lower piece lost its exposed lip");
        cases += 4;
    }

    private void unloadedAndProtected() {
        for (boolean unloaded : new boolean[]{true, false}) {
            BlockPos centre = new BlockPos(15, 3, 15);
            Fixture world = seed(centre);
            if (unloaded) world.unloadedChunkX = 1;
            else world.protectedCells.add(centre.east());
            Map<BlockPos, BlockState> before = Map.copyOf(world.states);
            EktabronPlacement.resize(world, centre, 8);
            require(world.states.equals(before) && world.writes == 0,
                    "Resize partially wrote before loaded/permission preflight");
            cases++;
        }
        Fixture top = seed(new BlockPos(0, 31, 0));
        Map<BlockPos, BlockState> before = Map.copyOf(top.states);
        EktabronPlacement.addLayer(top, new BlockPos(0, 31, 0), Direction.UP);
        require(top.states.equals(before), "Layer placement escaped the world height limit");
        cases++;
    }

    private void entityClearanceAndBlockedShrink() {
        BlockPos centre = new BlockPos(0, 3, 0);
        Fixture copied = seed(centre);
        copied.states.put(centre.down(), block.getDefaultState());
        copied.states.put(centre.east(), Blocks.STONE.getDefaultState());
        var copiedPlan = EktabronPlacement.planSeedDiameter(copied, centre, block, 4);
        require(copiedPlan.apply(copied).success()
                        && EktabronLayout.part(copied.state(centre).get(EktabronBlock.PART)).diameter() == 4
                        && copied.state(centre.down()).get(EktabronBlock.PART) == 0
                        && copied.state(centre.east()).isOf(Blocks.STONE) && copied.state(centre.down().east()).isAir(),
                "Copied diameter resized a neighbouring column or displaced an obstacle");
        cases++;
        Fixture fitted = seed(centre);
        fitted.entityCells.add(centre.east());
        var outcome = EktabronPlacement.resize(fitted, centre, 4);
        require(outcome.status() == EktabronPlacement.Status.APPLIED && fitted.state(centre.east()).isAir(),
                "A new circle piece intersected an entity instead of fitting around it");
        assertLayers(fitted, centre, 4, 3, 3, Set.of(centre.east()));
        require(fitted.states.size() == 20, "Entity clearance rejected the complete resize or created a ghost owner");

        Fixture stale = seed(centre);
        var plan = EktabronPlacement.planResize(stale, centre, 4);
        Map<BlockPos, BlockState> before = Map.copyOf(stale.states);
        stale.entityCells.add(centre.east());
        require(plan.apply(stale).status() == EktabronPlacement.Status.CONFLICT
                        && stale.states.equals(before) && stale.writes == 0,
                "An entity arriving after preview was trapped by a stale resize plan");

        Fixture occupied = seed(centre);
        occupied.entityCells.add(centre);
        before = Map.copyOf(occupied.states);
        require(EktabronPlacement.resize(occupied, centre, 4).status() == EktabronPlacement.Status.NOT_ALLOWED
                        && occupied.states.equals(before) && occupied.writes == 0,
                "Growing an existing occupied collider partly resized the circle");

        Fixture blocked = seed(centre);
        EktabronPlacement.resize(blocked, centre, 8);
        blocked.states.put(centre, Blocks.STONE.getDefaultState());
        before = Map.copyOf(blocked.states);
        int writes = blocked.writes;
        require(EktabronPlacement.resize(blocked, centre.east(4), 1).status() == EktabronPlacement.Status.NO_CHANGE
                        && blocked.states.equals(before) && blocked.writes == writes,
                "A fully obstructed smaller footprint deleted every editable plinth piece");
        require(blocked.states.values().stream().filter(state -> state.isOf(block)).count() == 68
                        && blocked.state(centre).isOf(Blocks.STONE),
                "Blocked shrink changed the surviving 68 owners or replaced their central obstruction");
        cases += 4;
    }

    private void stalePlansAndTallStacks() {
        BlockPos centre = new BlockPos(0, 2, 0);
        Fixture stale = seed(centre);
        var plan = EktabronPlacement.planResize(stale, centre, 4);
        BlockPos changedCell = centre.east();
        stale.states.put(changedCell, Blocks.GLASS.getDefaultState());
        Map<BlockPos, BlockState> before = Map.copyOf(stale.states);
        require(plan.apply(stale).status() == EktabronPlacement.Status.CONFLICT
                        && stale.states.equals(before) && stale.writes == 0,
                "A stale resize plan overwrote intervening construction");
        Fixture failed = seed(centre);
        failed.failWriteNumber = 3;
        before = Map.copyOf(failed.states);
        require(EktabronPlacement.resize(failed, centre, 4).status() == EktabronPlacement.Status.CONFLICT
                        && failed.states.equals(before), "A failed write left a partially resized circle");
        Fixture tall = seed(centre);
        tall.maxY = 160;
        for (int y = 3; y < 130; y++) tall.states.put(centre.withY(y), block.getDefaultState());
        EktabronPlacement.resize(tall, centre.up(63), 4);
        assertLayers(tall, centre, 4, 2, 129, Set.of());
        require(tall.states.size() == 21 * 128, "A tall stack acquired a height/state limit");
        cases += 3;
    }

    private void adminRecalcMembership() {
        for (boolean fitted : new boolean[]{false, true}) {
            var world = CorniceAssemblyLaunchChecks.world();
            BlockPos centre = new BlockPos(8, 3, 8);
            world.states.put(centre, block.getDefaultState());
            var access = EktabronPlacement.access(world, null);
            EktabronPlacement.resize(access, centre, 8);
            EktabronPlacement.addLayer(access, centre, Direction.UP);
            EktabronPlacement.addLayer(access, centre.up(), Direction.UP);
            if (fitted) world.states.put(centre.east(), Blocks.STONE.getDefaultState());
            Set<BlockPos> processed = new HashSet<>();
            var result = com.oliver.erydon.util.ClusterRecalcSupport.recalcAt(world, centre.east(4), processed);
            require(result.seenClusters() == 1 && result.rebuiltClusters() == 1
                            && result.touchedBlocks() == 69 * 3 - (fitted ? 1 : 0),
                    "An unchanged admin recalc failed to report every owned stack piece");
            if (fitted) require(world.getBlockState(centre.east()).isOf(Blocks.STONE), "Admin recalc replaced a fitted obstacle");
            for (var entry : world.states.entrySet()) if (entry.getValue().isOf(block)) {
                require(com.oliver.erydon.util.ClusterRecalcSupport.recalcAt(world, entry.getKey(), processed).seenClusters() == 0,
                        "A bulk recalc repeatedly rescanned the same settled stack");
            }
            cases++;
        }
        var oversized = CorniceAssemblyLaunchChecks.world();
        BlockPos centre = new BlockPos(8, 3, 8);
        oversized.states.put(centre, block.getDefaultState());
        var access = EktabronPlacement.access(oversized, null);
        EktabronPlacement.resize(access, centre, 8);
        for (int layer = 1; layer < 8; layer++) {
            EktabronPlacement.addLayer(access, centre.up(layer - 1), Direction.UP);
        }
        Map<BlockPos, BlockState> before = Map.copyOf(oversized.states);
        Set<BlockPos> processed = new HashSet<>();
        var result = com.oliver.erydon.util.ClusterRecalcSupport.recalcAt(oversized, centre.east(4), processed);
        require(result.seenClusters() == 1 && result.oversizedClusters() == 1
                        && result.rebuiltClusters() == 0 && result.touchedBlocks() == 69 * 8,
                "An oversized admin recalc failed to report its complete known membership");
        require(oversized.states.equals(before), "Oversized admin recalc partially changed the stack");
        int reads = oversized.reads;
        for (var entry : oversized.states.entrySet()) if (entry.getValue().isOf(block)) {
            require(com.oliver.erydon.util.ClusterRecalcSupport.recalcAt(oversized, entry.getKey(), processed).seenClusters() == 0,
                    "A bulk recalc repeatedly rediscovered an oversized stack");
        }
        require(oversized.reads == reads, "Processed oversized pieces still performed stack discovery reads");
        cases++;
    }

    private void debugAndPaidLayers() throws Exception {
        EktabronBlockItem item = Registry.register(Registries.ITEM, new Identifier("erydon", "ektabron_probe_first"),
                new EktabronBlockItem(block, new Item.Settings()));
        var world = CorniceAssemblyLaunchChecks.world();
        TestPlayer player = DoubleColumnRepairLaunchProbe.allocate(TestPlayer.class);
        player.fixture = world;
        player.abilities = new PlayerAbilities();
        player.abilities.allowModifyWorld = true;
        player.abilities.creativeMode = true;
        player.op = true;
        player.messages = new java.util.ArrayList<>();
        BlockPos centre = new BlockPos(15, 4, 15);
        world.states.put(centre, block.getDefaultState());
        var use = DebugStickItem.class.getDeclaredMethod("use", PlayerEntity.class, BlockState.class,
                net.minecraft.world.WorldAccess.class, BlockPos.class, boolean.class, ItemStack.class);
        use.setAccessible(true);
        ItemStack stick = new ItemStack(Items.DEBUG_STICK);
        String id = Registries.BLOCK.getId(block).toString();
        stick.getOrCreateSubNbt("DebugProperty").putString(id, "part");
        use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world, centre, false, stick);
        require(stick.getOrCreateSubNbt("DebugProperty").getString(id).equals("diameter") && world.writes.isEmpty(),
                "Debug selection exposed an internal part or edited the structure");
        for (int diameter = 2; diameter <= 8; diameter++) {
            use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world, centre, true, stick);
            require(EktabronLayout.part(world.getBlockState(centre).get(EktabronBlock.PART)).diameter() == diameter,
                    "Real debug-stick update did not grow the complete plinth");
        }
        Map<BlockPos, BlockState> before = Map.copyOf(world.states);
        use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world, centre, true, stick);
        require(world.states.equals(before), "Diameter eight wrapped unexpectedly to one");
        player.sneaking = true;
        for (int diameter = 7; diameter >= 1; diameter--) {
            use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world, centre, true, stick);
            require(EktabronLayout.part(world.getBlockState(centre).get(EktabronBlock.PART)).diameter() == diameter,
                    "Sneak debug-stick update did not shrink the complete plinth");
        }
        player.op = false;
        before = Map.copyOf(world.states);
        require(Boolean.FALSE.equals(use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world,
                        centre, true, stick)) && world.states.equals(before), "Debug resize bypassed Creative/operator access");
        player.op = true;
        player.abilities.allowModifyWorld = false;
        require(Boolean.FALSE.equals(use.invoke(Items.DEBUG_STICK, player, world.getBlockState(centre), world,
                        centre, true, stick)) && world.states.equals(before), "Debug resize bypassed world permissions");
        player.abilities.allowModifyWorld = true;
        var blockedWorld = CorniceAssemblyLaunchChecks.world();
        player.fixture = blockedWorld;
        blockedWorld.states.put(centre, block.getDefaultState());
        EktabronPlacement.resize(EktabronPlacement.access(blockedWorld, player), centre, 2);
        blockedWorld.states.put(centre, Blocks.STONE.getDefaultState());
        before = Map.copyOf(blockedWorld.states);
        use.invoke(Items.DEBUG_STICK, player, blockedWorld.getBlockState(centre.east()), blockedWorld,
                centre.east(), true, stick);
        Text reported = player.messages.get(player.messages.size() - 1);
        require(blockedWorld.states.equals(before)
                        && reported.getContent() instanceof net.minecraft.text.TranslatableTextContent content
                        && content.getKey().equals("message.erydon.ektabron.diameter")
                        && content.getArgs()[0].equals(2),
                "A blocked shrink reported a requested diameter instead of the unchanged actual diameter");
        player.fixture = world;
        player.sneaking = false;
        EktabronPlacement.resize(EktabronPlacement.access(world, player), centre, 4);
        world.states.put(centre.up().east(), Blocks.GLASS.getDefaultState());
        // D4 has21 owners; one glass obstruction leaves20 paid new cells.
        paidLayers(item, world, centre);
    }

    private void paidLayers(EktabronBlockItem item, CorniceAssemblyLaunchChecks.MemoryWorld world, BlockPos centre)
            throws Exception {
        // Test the Survival inventory path without loading a server's advancement and loot data.
        var player = DoubleColumnRepairLaunchProbe.allocate(SurvivalPlayer.class);
        player.fixture = world;
        player.abilities = new PlayerAbilities();
        player.abilities.allowModifyWorld = true;
        player.inventory = new PlayerInventory(player);
        Map<BlockPos, BlockState> before;
        player.held = new ItemStack(item, 2);
        player.inventory.main.set(0, player.held);
        player.inventory.main.set(1, new ItemStack(item, 18));
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(centre).add(0, .5, 0), Direction.UP, centre, false);
        ActionResult result = item.useOnBlock(new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit));
        require(result.isAccepted() && player.held.isEmpty() && player.inventory.main.get(1).isEmpty(),
                "A fitted Survival layer did not consume exactly its 20 created pieces across inventory stacks");
        require(world.getBlockState(centre.up().east()).isOf(Blocks.GLASS), "Paid layer replaced a decoration");
        require(world.states.entrySet().stream().filter(e -> e.getKey().getY() == 5 && e.getValue().isOf(block)).count() == 20,
                "Paid layer did not create the complete fitted circle");
        require(world.getBlockState(centre).get(EktabronBlock.SECTION) == EktabronBlock.Section.BOTTOM
                        && world.getBlockState(centre.up()).get(EktabronBlock.SECTION) == EktabronBlock.Section.TOP,
                "Paid item placement repeated its lips through the middle");
        player.held = new ItemStack(item, 1);
        player.inventory.main.set(0, player.held);
        before = Map.copyOf(world.states);
        result = item.useOnBlock(new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held,
                new BlockHitResult(Vec3d.ofCenter(centre.up()).add(0, .5, 0), Direction.UP, centre.up(), false)));
        require(!result.isAccepted() && world.states.equals(before) && player.held.getCount() == 1,
                "Insufficient items partially created a free layer");
        // The real World adapter delegates entity clearance to canPlace. No candidate
        // is created or charged when that shape check rejects the entire upper layer.
        player.held = new ItemStack(item, 32);
        player.inventory.main.set(0, player.held);
        world.placementAllowed = false;
        before = Map.copyOf(world.states);
        item.useOnBlock(new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held,
                new BlockHitResult(Vec3d.ofCenter(centre.up()).add(0, .5, 0), Direction.UP, centre.up(), false)));
        require(world.states.equals(before) && player.held.getCount() == 32,
                "An entity-blocked layer mutated the world or consumed paid pieces");
        world.placementAllowed = true;
        cases += 22;
    }

    private Fixture seed(BlockPos centre) {
        Fixture world = new Fixture();
        world.states.put(centre, block.getDefaultState().with(EktabronBlock.PART, EktabronLayout.partIndex(1, 0, 0))
                .with(EktabronBlock.SECTION, EktabronBlock.Section.SINGLE));
        return world;
    }

    private BlockPos anyOwned(Fixture world, BlockPos centre) {
        return world.states.entrySet().stream().filter(entry -> entry.getValue().isOf(block))
                .map(Map.Entry::getKey).max(java.util.Comparator.comparingInt(BlockPos::getX)).orElse(centre);
    }

    private void assertLayers(Fixture world, BlockPos centre, int diameter, int minY, int maxY, Set<BlockPos> holes) {
        Set<BlockPos> expected = new HashSet<>();
        for (int y = minY; y <= maxY; y++) for (var part : EktabronLayout.parts(diameter)) {
            BlockPos pos = new BlockPos(centre.getX() + part.x(), y, centre.getZ() + part.z());
            if (holes.contains(pos)) continue;
            expected.add(pos);
            BlockState state = world.state(pos);
            require(state.isOf(block), "A complete layer is missing a visible circle piece at " + pos);
            var actual = EktabronLayout.part(state.get(EktabronBlock.PART));
            require(actual.diameter() == diameter && actual.x() == part.x() && actual.z() == part.z(),
                    "Resizing shifted its fixed centre or changed saved offsets");
            boolean below = y > minY && !holes.contains(pos.down());
            boolean above = y < maxY && !holes.contains(pos.up());
            var end = above ? below ? EktabronBlock.Section.MIDDLE : EktabronBlock.Section.BOTTOM
                    : below ? EktabronBlock.Section.TOP : EktabronBlock.Section.SINGLE;
            require(state.get(EktabronBlock.SECTION) == end, "Stack lip repeats inside the drum at " + pos);
        }
        for (var entry : world.states.entrySet()) {
            if (!entry.getValue().isOf(block) || holes.contains(entry.getKey())) continue;
            require(expected.contains(entry.getKey()), "Obsolete owned piece survived a resize at " + entry.getKey());
        }
    }

    private static net.minecraft.world.WorldAccess access(Fixture world) {
        return (net.minecraft.world.WorldAccess) java.lang.reflect.Proxy.newProxyInstance(
                EktabronLaunchProbe.class.getClassLoader(), new Class<?>[]{net.minecraft.world.WorldAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> world.state((BlockPos) args[0]);
                    case "getFluidState" -> world.state((BlockPos) args[0]).getFluidState();
                    case "getBottomY" -> world.bottomY();
                    case "getHeight" -> world.topY() - world.bottomY();
                    case "isClient" -> false;
                    case "isOutOfHeightLimit" -> args[0] instanceof BlockPos pos
                            ? pos.getY() < world.bottomY() || pos.getY() >= world.topY()
                            : (int) args[0] < world.bottomY() || (int) args[0] >= world.topY();
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        yield null;
                    }
                });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture implements EktabronPlacement.Access {
        final Map<BlockPos, BlockState> states = new HashMap<>();
        final Set<BlockPos> protectedCells = new HashSet<>();
        final Set<BlockPos> entityCells = new HashSet<>();
        int unloadedChunkX = Integer.MIN_VALUE;
        int writes;
        int failWriteNumber = -1;
        int maxY = 32;
        @Override public BlockState state(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public boolean loaded(BlockPos pos) { return Math.floorDiv(pos.getX(), 16) != unloadedChunkX; }
        @Override public boolean writable(BlockPos pos) {
            return pos.getY() >= bottomY() && pos.getY() < topY() && !protectedCells.contains(pos);
        }
        @Override public boolean clear(BlockPos pos, BlockState state) { return !entityCells.contains(pos); }
        @Override public boolean set(BlockPos pos, BlockState state) {
            if (!loaded(pos) || !writable(pos)) throw new AssertionError("Unplanned write to an unavailable cell");
            writes++;
            if (writes == failWriteNumber) return false;
            if (state.isAir()) states.remove(pos);
            else states.put(pos.toImmutable(), state);
            return true;
        }
        @Override public int bottomY() { return 0; }
        @Override public int topY() { return maxY; }
    }

    private static final class TestPlayer extends ServerPlayerEntity {
        ServerWorld fixture;
        PlayerAbilities abilities;
        java.util.List<Text> messages;
        boolean sneaking, op;
        private TestPlayer() { super(null, null, null); }
        @Override public ServerWorld getServerWorld() { return fixture; }
        @Override public boolean canModifyBlocks() { return abilities.allowModifyWorld; }
        @Override public World getWorld() { return fixture; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean shouldCancelInteraction() { return sneaking; }
        @Override public PlayerAbilities getAbilities() { return abilities; }
        @Override public boolean isCreative() { return abilities.creativeMode; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreativeLevelTwoOp() { return op; }
        @Override public void sendMessage(Text message, boolean overlay) { messages.add(message); }
    }

    private static final class SurvivalPlayer extends PlayerEntity {
        World fixture;
        ItemStack held;
        PlayerAbilities abilities;
        PlayerInventory inventory;
        private SurvivalPlayer() {
            super(null, BlockPos.ORIGIN, 0, new GameProfile(java.util.UUID.randomUUID(), "fixture"));
        }
        @Override public World getWorld() { return fixture; }
        @Override public ItemStack getStackInHand(Hand hand) { return held; }
        @Override public ItemStack getMainHandStack() { return held; }
        @Override public boolean isSneaking() { return false; }
        @Override public PlayerAbilities getAbilities() { return abilities; }
        @Override public PlayerInventory getInventory() { return inventory; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public void sendMessage(Text message, boolean overlay) { }
    }
}
