package com.oliver.erydon.block;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Drives vanilla entity collision and automatic stepping through a complete spiral turn. */
final class SpiralStairMovementLaunchChecks {
    private SpiralStairMovementLaunchChecks() { }

    static void run() throws Exception {
        var block = new StairsSpiralLargeBlock(AbstractBlock.Settings.copy(Blocks.STONE));
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        Method movement = Entity.class.getDeclaredMethod("adjustMovementForCollisions", Vec3d.class);
        movement.setAccessible(true);
        Field position = Entity.class.getDeclaredField("pos");
        position.setAccessible(true);
        verifyAuthoredShaft();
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
        Map<BlockPos, BlockState> states;
        WorldBorder border;
        private MovementWorld() { super(null, null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public BlockView getChunkAsView(int x, int z) { return this; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, Box box) { return List.of(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public int getHeight() { return 384; }
        @Override public int getBottomY() { return -64; }
    }
}
