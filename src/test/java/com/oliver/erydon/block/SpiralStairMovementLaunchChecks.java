package com.oliver.erydon.block;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.profiler.DummyProfiler;
import net.minecraft.util.profiler.Profiler;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Drives entity collision and automatic stepping through a complete spiral turn, with or without Lithium. */
public final class SpiralStairMovementLaunchChecks implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            SpiralStairCollisionLaunchChecks.run();
            run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    static void run() throws Exception {
        var block = new StairsSpiralLargeBlock(AbstractBlock.Settings.copy(Blocks.STONE));
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        Method movement = Entity.class.getDeclaredMethod("adjustMovementForCollisions", Vec3d.class);
        movement.setAccessible(true);
        Field position = Entity.class.getDeclaredField("pos");
        position.setAccessible(true);
        verifyAuthoredShaft();
        verifyDiagonalStep(block, movement, position);
        verifyArchitecturalCorners();
        int routes = 0, tightControls = 0, ticks = 0;
        for (boolean legacy : new boolean[]{false, true}) {
            for (int rotation = 0; rotation < 4; rotation++) {
            for (double radius : new double[]{.65, .75, .85, 1, 1.15}) {
                MovementWorld world = DoubleColumnRepairLaunchProbe.allocate(MovementWorld.class);
                world.states = new HashMap<>();
                world.border = new WorldBorder();
                Direction facing = Direction.WEST;
                for (int turn = 0; turn < rotation; turn++) facing = facing.rotateYClockwise();
                for (int y = 0; y < 8; y++) {
                    BlockPos owner = new BlockPos(0, y, 0);
                    BlockState state = block.getDefaultState().with(StairsSpiralLargeBlock.FACING, facing);
                    world.states.put(owner, state);
                    if (legacy) {
                        for (var helper : StairsSpiralLargeBlock.legacyHelperPositions(owner, facing).entrySet()) {
                            world.states.put(helper.getValue(), state.with(StairsSpiralLargeBlock.PART, helper.getKey()));
                        }
                    }
                    facing = facing.rotateYClockwise();
                }
                world.loadSections();
                Walker walker = DoubleColumnRepairLaunchProbe.allocate(Walker.class);
                walker.fixture = world;
                double startAngle = Math.PI / 2 + rotation * Math.PI / 2;
                Vec3d location = new Vec3d(.5 + Math.cos(startAngle) * radius, .25,
                        .5 + Math.sin(startAngle) * radius);
                int blocked = 0, descending = 0;
                double maxError = 0;
                for (int tick = 1; tick <= 120; tick++) {
                    double angle = startAngle + Math.PI * 2 * tick / 120;
                    Vec3d target = new Vec3d(.5 + Math.cos(angle) * radius, location.y,
                            .5 + Math.sin(angle) * radius);
                    Vec3d requested = new Vec3d(target.x - location.x, -.08, target.z - location.z);
                    walker.setBoundingBox(new Box(location.x - .3, location.y, location.z - .3,
                            location.x + .3, location.y + 1.8, location.z + .3));
                    position.set(walker, location);
                    Vec3d actual = (Vec3d) movement.invoke(walker, requested);
                    if (actual.horizontalLengthSquared() < requested.horizontalLengthSquared() * .25) blocked++;
                    if (actual.y < -1e-7) descending++;
                    location = location.add(actual);
                    maxError = Math.max(maxError, Math.hypot(location.x - target.x, location.z - target.z));
                    ticks++;
                }
                if (radius >= .75) {
                    require(blocked == 0 && descending == 0 && maxError <= 1 / 64.0 && location.y >= 4.25,
                            "Spiral ascent stalled or slipped: legacy=" + legacy + " rotation=" + rotation
                                    + " radius=" + radius + " finalY=" + location.y + " blocked=" + blocked
                                    + " descending=" + descending + " error=" + maxError);
                    routes++;
                } else {
                    require(blocked > 0, "A player walked through the solid shaft on the too-tight inner route");
                    tightControls++;
                }
            }
            }
        }
        require(routes == 32 && tightControls == 8 && ticks == 4800, "Incomplete movement matrix");
        System.out.println("ERYDON_SPIRAL_MOVEMENT_OK: clearRoutes=" + routes + " tightShaftControls=" + tightControls
                + " ticks=" + ticks + " facings=4 legacyHelpers=both vanillaStepHeight=0.6 playerWidth=0.6"
                + " noStalls=true noDescendingSteps=true");
    }

    private static void verifyArchitecturalCorners() throws Exception {
        BlockPos owner = new BlockPos(15, 64, 15);
        var crest = new AlcoveBlock(Block.Settings.copy(Blocks.STONE), 3, AlcoveBlock.GeometryProfile.GEORGIAN)
                .getDefaultState().with(AlcoveBlock.PART, AlcoveBlock.AlcovePart.TOP)
                .with(AlcoveBlock.SPAN, AlcoveBlock.AlcoveSpan.LEFT).with(AlcoveBlock.FACING, Direction.SOUTH);
        var arch = new ArchRomanesqueBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState()
                .with(ArchRomanesqueBlock.FACING, Direction.NORTH)
                .with(ArchRomanesqueBlock.ARRANGEMENT, ArchRomanesqueBlock.Arrangement.TRIPLE_ROW2_R_COLUMN);
        boolean lithium = FabricLoader.getInstance().isModLoaded("lithium");
        for (var state : List.of(crest, arch)) {
            state.initShapeCache();
            if (state == crest) verifyPendingCollisionCorner(owner, crest);
            MovementWorld world = DoubleColumnRepairLaunchProbe.allocate(MovementWorld.class);
            world.states = Map.of(owner, state);
            world.border = new WorldBorder();
            world.loadSections();
            Vec3d start = (state == crest ? new Vec3d(1.003, 1.075, 1.5) : new Vec3d(1.01, -.1, 1.5)).add(Vec3d.of(owner));
            var marker = new MarkerEntity(EntityType.MARKER, null);
            var hit = world.raycast(new RaycastContext(start, start.add(0, 0, -.49),
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
            require(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(owner),
                    "Real chunk-section ray traversal skipped " + state.getBlock().getClass().getSimpleName());
            Box query = (state == crest ? new Box(1.002, 1.075, 1.02, 1.004, 1.08, 1.03)
                    : new Box(1.005, -.11, 1.01, 1.012, -.09, 1.02)).offset(owner);
            Iterable<?> results;
            if (lithium) {
                Class<?> type = Class.forName("me.jellysquid.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper");
                var sweeper = type.getConstructor(net.minecraft.world.World.class, Entity.class, Box.class)
                        .newInstance(world, null, query);
                results = (Iterable<?>) type.getMethod("collectAll").invoke(sweeper);
            } else {
                results = world.getBlockCollisions(null, query);
            }
            var iterator = results.iterator();
            require(iterator.hasNext(), "Engine skipped the three-axis projecting " + state.getBlock().getClass().getSimpleName());
            iterator.next();
            require(!iterator.hasNext(), "Duplicate owner for a single projecting corner");
        }
        System.out.println("ERYDON_ARCHITECTURAL_3AXIS_OK lithium=" + lithium + " upperCrest=true lowerArch=true chunkCorner=true");
    }

    private static void verifyPendingCollisionCorner(BlockPos owner, BlockState crest) throws Exception {
        var world = DoubleColumnRepairLaunchProbe.allocate(MovementWorld.class);
        world.states = Map.of(owner, crest);
        world.border = new WorldBorder();
        world.loadSections();
        world.guardCorner = true;
        // The iterator's first possible owner is exactly at the unpublished corner, before it can cache a chunk.
        Box query = new Box(1.002, 1.075, 1.02, 1.004, 1.08, 1.03).offset(owner);
        ChunkPos position = new ChunkPos(owner);
        MovementChunk pending = world.chunks.remove(position);
        require(!world.getBlockCollisions(null, query).iterator().hasNext(), "Collision used an unpublished corner");
        require(world.pendingCornerReads > 0, "The added corner path did not check the pending chunk");
        world.chunks.put(position, pending);
        require(!java.util.concurrent.CompletableFuture.supplyAsync(
                () -> world.getBlockCollisions(null, query).iterator().hasNext()).join(), "Worker looked up the live corner");
        System.out.println("ERYDON_PENDING_COLLISION_CORNER_OK pending=true worker=true ordinaryTraversalAllowed=true");
    }

    /** Walking on a diagonal tread requires support from an owner outside both player-box axes. */
    private static void verifyDiagonalStep(StairsSpiralLargeBlock block, Method movement, Field position) throws Exception {
        BlockState spiral = block.getDefaultState().with(StairsSpiralLargeBlock.FACING, Direction.WEST);
        VoxelShape treadShape = spiral.getCollisionShape(null, BlockPos.ORIGIN);
        Block ordinary = new Block(AbstractBlock.Settings.copy(Blocks.STONE)) {
            @Override
            public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                return treadShape;
            }
        };
        ordinary.getDefaultState().initShapeCache();
        BlockPos owner = new BlockPos(0, 64, 0);
        Vec3d location = new Vec3d(-.35, 65, 1.35);
        Box playerBox = new Box(-.65, 65, 1.05, -.05, 66.8, 1.65);
        require(treadShape.offset(0, owner.getY(), 0).calculateMaxDistance(Direction.Axis.Y, playerBox, -.08) == 0,
                "Diagonal fixture is missing a tread under the player's feet");
        for (BlockState state : List.of(spiral, ordinary.getDefaultState())) {
            MovementWorld world = DoubleColumnRepairLaunchProbe.allocate(MovementWorld.class);
            world.states = Map.of(owner, state);
            world.border = new WorldBorder();
            world.loadSections();
            Walker walker = DoubleColumnRepairLaunchProbe.allocate(Walker.class);
            walker.fixture = world;
            walker.setBoundingBox(playerBox);
            position.set(walker, location);
            Vec3d actual = (Vec3d) movement.invoke(walker, new Vec3d(0, -.08, 0));
            boolean lithium = FabricLoader.getInstance().isModLoaded("lithium");
            require(!lithium || world.chunkReads > 0, "The configured Lithium movement path was not exercised");
            require(actual.y == (state == spiral ? 0 : -.08), "Unexpected diagonal tread support: state=" + state
                    + " lithium=" + lithium + " verticalMovement=" + actual.y);
        }
        System.out.println("ERYDON_SPIRAL_DIAGONAL_SUPPORT_OK: playerSupported=true ordinaryBlockUnchanged=true");
    }

    /** Independent polygon/cell overlap checks against the actual authored, rotated shaft bars. */
    private static void verifyAuthoredShaft() throws Exception {
        Field field = StairsSpiralLargeBlock.class.getDeclaredField("SHAFT");
        field.setAccessible(true);
        VoxelShape shaft = (VoxelShape) field.get(null);
        List<double[][]> bars = new ArrayList<>();
        try (var stream = SpiralStairMovementLaunchChecks.class.getClassLoader().getResourceAsStream(
                "assets/erydon/models/block/stairs/spiral/stairs_spiral_large.json")) {
            require(stream != null, "Missing authored spiral model");
            JsonArray elements = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("elements");
            for (var value : elements) {
                JsonObject element = value.getAsJsonObject();
                JsonArray from = element.getAsJsonArray("from"), to = element.getAsJsonArray("to");
                // The full-height bars at the central pivot are the shaft, not the quarter-height treads.
                if (from.get(1).getAsDouble() >= .1 || to.get(1).getAsDouble() < 16
                        || from.get(0).getAsDouble() < 0 || to.get(0).getAsDouble() > 16
                        || from.get(2).getAsDouble() < 0 || to.get(2).getAsDouble() > 16) continue;
                JsonObject rotation = element.getAsJsonObject("rotation");
                require("y".equals(rotation.get("axis").getAsString()), "Unreviewed shaft rotation axis");
                JsonArray origin = rotation.getAsJsonArray("origin");
                double angle = Math.toRadians(rotation.get("angle").getAsDouble());
                double cosine = Math.cos(angle), sine = Math.sin(angle);
                double ox = origin.get(0).getAsDouble(), oz = origin.get(2).getAsDouble();
                double[][] polygon = new double[4][2];
                for (int corner = 0; corner < 4; corner++) {
                    double x = (corner == 0 || corner == 3 ? from : to).get(0).getAsDouble() - ox;
                    double z = (corner < 2 ? from : to).get(2).getAsDouble() - oz;
                    polygon[corner][0] = (ox + x * cosine - z * sine) / 16;
                    polygon[corner][1] = (oz + x * sine + z * cosine) / 16;
                }
                bars.add(polygon);
            }
        }
        require(bars.size() == 8, "Unreviewed authored shaft family: " + bars.size());
        int cells = 0;
        for (int x = -21; x <= 20; x++) for (int z = -21; z <= 20; z++) {
            Box cell = new Box(.5 + x / 64.0, .25, .5 + z / 64.0,
                    .5 + (x + 1) / 64.0, .75, .5 + (z + 1) / 64.0);
            boolean expected = bars.stream().anyMatch(bar -> intersects(bar, cell));
            boolean actual = shaft.getBoundingBoxes().stream().anyMatch(box -> box.contains(cell.getCenter()));
            require(expected == actual, "Shaft cell diverges from authored bars: " + x + "," + z);
            cells++;
        }
        require(!shaft.getBoundingBoxes().stream().anyMatch(box -> box.contains(.26, .5, .74)),
                "Phantom square shaft corner returned");
        require(shaft.getBoundingBoxes().stream().anyMatch(box -> box.contains(.205, .5, .5)),
                "Rounded shaft lost its real cardinal edge");
        require(shaft.getMin(Direction.Axis.Y) == 0 && shaft.getMax(Direction.Axis.Y) == 1,
                "Shaft no longer meets adjacent vertical sections");
        System.out.println("ERYDON_SPIRAL_AUTHORED_SHAFT_OK: bars=" + bars.size() + " conservativeCells=" + cells
                + " grid=1/64 phantomCornersRemoved=true cardinalEdgesRetained=true");
    }

    /** Separating-axis test, independent of the collision profile's nested-rectangle representation. */
    private static boolean intersects(double[][] polygon, Box cell) {
        for (int edge = -2; edge < polygon.length; edge++) {
            double ax, az;
            if (edge == -2) { ax = 1; az = 0; }
            else if (edge == -1) { ax = 0; az = 1; }
            else {
                double[] a = polygon[edge], b = polygon[(edge + 1) % polygon.length];
                ax = b[1] - a[1]; az = a[0] - b[0];
            }
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            for (double[] point : polygon) {
                double projection = point[0] * ax + point[1] * az;
                low = Math.min(low, projection); high = Math.max(high, projection);
            }
            double a = ax * cell.minX, b = ax * cell.maxX, c = az * cell.minZ, d = az * cell.maxZ;
            if (high <= Math.min(a, b) + Math.min(c, d) + 1e-10
                    || low >= Math.max(a, b) + Math.max(c, d) - 1e-10) return false;
        }
        return true;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Walker extends Entity {
        MovementWorld fixture;
        private Walker() { super(null, null); }
        @Override public World getWorld() { return fixture; }
        @Override public boolean isOnGround() { return true; }
        @Override public boolean isDescending() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public float getStepHeight() { return .6F; }
        @Override protected void initDataTracker() { }
        @Override protected void readCustomDataFromNbt(NbtCompound nbt) { }
        @Override protected void writeCustomDataToNbt(NbtCompound nbt) { }
    }

    private static final class MovementWorld extends ServerWorld {
        // Lithium caches these from the World constructor, which this in-memory fixture bypasses.
        private static final HeightLimitView HEIGHT_LIMIT = HeightLimitView.create(-64, 384);
        Map<BlockPos, BlockState> states;
        Map<ChunkPos, MovementChunk> chunks;
        MovementServer server;
        MovementChunkManager manager;
        int chunkReads;
        boolean guardCorner;
        int pendingCornerReads;
        WorldBorder border;
        private MovementWorld() { super(null, null, null, null, null, null, null, false, 0, List.of(), false, null); }
        void loadSections() throws Exception {
            server = DoubleColumnRepairLaunchProbe.allocate(MovementServer.class);
            server.owner = Thread.currentThread();
            manager = DoubleColumnRepairLaunchProbe.allocate(MovementChunkManager.class);
            manager.world = this;
            // The walker is the only entity. Give Lithium's adjacent-entity query a real, empty cache.
            Field entityManager = ServerWorld.class.getDeclaredField("entityManager");
            entityManager.setAccessible(true);
            entityManager.set(this, new ServerEntityManager<>(Entity.class, null, null));
            chunks = new HashMap<>();
            ChunkSection empty = newSection();
            for (var entry : states.entrySet()) {
                BlockPos pos = entry.getKey();
                ChunkPos chunkPos = new ChunkPos(pos);
                MovementChunk chunk = chunks.get(chunkPos);
                if (chunk == null) {
                    chunk = DoubleColumnRepairLaunchProbe.allocate(MovementChunk.class);
                    chunk.world = this;
                    chunk.sections = new ChunkSection[countVerticalSections()];
                    Arrays.fill(chunk.sections, empty);
                    chunks.put(chunkPos, chunk);
                }
                int sectionIndex = getSectionIndex(pos.getY());
                if (chunk.sections[sectionIndex] == empty) chunk.sections[sectionIndex] = newSection();
                chunk.sections[sectionIndex].setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, entry.getValue());
            }
        }
        private static ChunkSection newSection() {
            return new ChunkSection(new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                    PalettedContainer.PaletteProvider.BLOCK_STATE), null);
        }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public net.minecraft.server.MinecraftServer getServer() { return server; }
        @Override public net.minecraft.server.world.ServerChunkManager getChunkManager() { return manager; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockView getChunkAsView(int x, int z) {
            if (!guardCorner) return this;
            require(!insideAddedCorner(), "Added collision lookup reached the possibly blocking vanilla chunk accessor");
            return chunks.get(new ChunkPos(x, z));
        }

        private static boolean insideAddedCorner() {
            return StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
                    frame.getMethodName().contains("erydon$admitArchitecturalCorner")));
        }
        @Override public Chunk getChunk(int x, int z, ChunkStatus status, boolean create) {
            chunkReads++;
            return chunks.get(new ChunkPos(x, z));
        }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, Box box) { return List.of(); }
        @Override public Profiler getProfiler() { return DummyProfiler.INSTANCE; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public int getHeight() { return HEIGHT_LIMIT.getHeight(); }
        @Override public int getBottomY() { return HEIGHT_LIMIT.getBottomY(); }
        @Override public int getTopY() { return HEIGHT_LIMIT.getTopY(); }
        @Override public int countVerticalSections() { return HEIGHT_LIMIT.countVerticalSections(); }
        @Override public int getBottomSectionCoord() { return HEIGHT_LIMIT.getBottomSectionCoord(); }
        @Override public int getTopSectionCoord() { return HEIGHT_LIMIT.getTopSectionCoord(); }
        @Override public boolean isOutOfHeightLimit(int y) { return HEIGHT_LIMIT.isOutOfHeightLimit(y); }
        @Override public int getSectionIndex(int y) { return HEIGHT_LIMIT.getSectionIndex(y); }
        @Override public int sectionCoordToIndex(int sectionY) { return HEIGHT_LIMIT.sectionCoordToIndex(sectionY); }
    }

    private static final class MovementChunk extends WorldChunk {
        ChunkSection[] sections;
        MovementWorld world;
        private MovementChunk() { super(null, new ChunkPos(0, 0)); }
        @Override public ChunkSection[] getSectionArray() { return sections; }
        @Override public BlockState getBlockState(BlockPos pos) { return world.getBlockState(pos); }
        @Override public FluidState getFluidState(BlockPos pos) { return world.getFluidState(pos); }
        @Override public net.minecraft.block.entity.BlockEntity getBlockEntity(BlockPos pos, WorldChunk.CreationType type) { return null; }
    }

    private static final class MovementServer extends net.minecraft.server.integrated.IntegratedServer {
        Thread owner;
        private MovementServer() { super(null, null, null, null, null, null, null); }
        @Override public Thread getThread() { return owner; }
    }

    private static final class MovementChunkManager extends net.minecraft.server.world.ServerChunkManager {
        MovementWorld world;
        private MovementChunkManager() { super(null, null, null, null, null, null, 0, 0, false, null, null, null); }
        @Override public WorldChunk getWorldChunk(int x, int z) {
            require(world.server.isOnThread(), "Collision fixture queried chunks off the server thread");
            world.chunkReads++;
            var chunk = world.chunks.get(new ChunkPos(x, z));
            if (world.guardCorner && chunk == null && MovementWorld.insideAddedCorner()) world.pendingCornerReads++;
            return chunk;
        }
    }
}
