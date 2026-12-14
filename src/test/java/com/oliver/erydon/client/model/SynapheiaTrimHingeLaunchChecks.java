package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import com.oliver.erydon.block.SlopeBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Edge;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Actual hinge resolver and composed ribbons, independent of a world or screenshots. */
final class SynapheiaTrimHingeLaunchChecks {
    private static final float EPS = .00001F;
    private static final float STRIPE = 7.5F / 64;
    private static int edgeCases, seamSamples, controls;

    private SynapheiaTrimHingeLaunchChecks() { }

    static void run() throws Exception {
        Block lower = register("glacium_trim_bronze_hinge_stairs_shallow_bottom", 0);
        Block upper = register("glacium_trim_bronze_hinge_stairs_shallow_top", 1);
        Block ramp = register("glacium_trim_bronze_hinge_slope", 2);
        Block silver = register("glacium_trim_silver_hinge_stairs_shallow_bottom", 0);
        Block otherStone = register("aganite_trim_bronze_hinge_stairs_shallow_bottom", 0);
        var rule = rule(lower, upper, ramp);
        BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> meshes = (state, family) -> {
            require(family == ErydonSlopeModelClassifier.Family.STANDARD, "Hinge requested a nonstandard mesh");
            return rampMesh(state.get(SlopeBlock.FACING), state.get(SlopeBlock.HALF));
        };
        for (Direction facing : Direction.Type.HORIZONTAL) {
            BlockState stair = lower.getDefaultState().with(StairsBlock.FACING, facing).with(StairsBlock.SHAPE, StairShape.STRAIGHT);
            BlockState slope = ramp.getDefaultState().with(SlopeBlock.FACING, facing)
                    .with(SlopeBlock.SHAPE, SlopeBlock.SlopeShape.STRAIGHT).with(SlopeBlock.HALF, BlockHalf.BOTTOM);
            Direction back = facing.getOpposite();
            int x = facing.getOffsetX(), z = facing.getOffsetZ();
            List<Surface> treads = SynapheiaMultifaceConnections.surfaces(stair).stream().filter(s -> s.face == Direction.UP).toList();
            Surface high = treads.stream().filter(s -> plane(s, Direction.Axis.Y, .5F)).findFirst().orElseThrow();
            Surface wall = rampMesh(facing, BlockHalf.BOTTOM).stream().filter(s -> s.face == back).findFirst().orElseThrow();
            List<SynapheiaDiagonalTrim.PlacedSurface> covers = SynapheiaMultifaceConnections.surfaces(stair).stream()
                    .filter(s -> s.face == facing && s.onBoundary(facing))
                    .map(s -> new SynapheiaDiagonalTrim.PlacedSurface(s, -x, 0, -z)).toList();
            List<Surface> exposed = SynapheiaDiagonalTrim.visibleParts(back, wall, covers);
            // The slab-height rear fills the lower half, leaving only the upper wall.
            require(exposed.size() == 1, "Sloped stair left a gap below its rear: " + facing);
            Surface visibleWall = exposed.get(0);
            require(Arrays.stream(visibleWall.points).allMatch(p -> p.y() == .5F || p.y() == 1),
                    "Exposed wall does not meet the tread: " + facing);
            var stairCache = cache(stair, slope, x, 0, z);
            var rampCache = cache(slope, stair, -x, 0, -z);
            List<Edge> treadEdges = SynapheiaTrimHinges.edges(stairCache, stair, Direction.UP, rule, treads, meshes);
            List<Edge> wallEdges = SynapheiaTrimHinges.edges(rampCache, slope, back, rule, List.of(wall), meshes);
            require(length(treadEdges) > .9999F && length(treadEdges) < 1.0001F, "Missing high tread hinge: " + facing);
            require(length(wallEdges) > .9999F && length(wallEdges) < 1.0001F, "Missing reciprocal back hinge: " + facing);
            require(equalEdges(treadEdges, wallEdges.stream().map(e -> shifted(e, x, z)).toList()), "Reciprocal hinge moved: " + facing);
            require(equalEdges(wallEdges, SynapheiaTrimHinges.edges(rampCache, slope, back, rule, exposed, meshes)),
                    "Whole/exposed back selected different hinges: " + facing);
            Surface halfTread = halfWidth(high, facing);
            require(Math.abs(length(SynapheiaTrimHinges.edges(stairCache, stair, Direction.UP, rule, List.of(halfTread), meshes)) - .5F) < EPS,
                    "Hinge escaped its source strip: " + facing);
            edgeCases += 5;

            List<SynapheiaDiagonalTrim.PlacedSurface> wallScene = List.of(placed(visibleWall));
            var beforeWall = SynapheiaDiagonalTrim.compose(back, visibleWall, wallScene);
            var afterWall = SynapheiaDiagonalTrim.compose(back, visibleWall, wallScene, wallEdges);
            var treadScene = List.of(placed(high));
            var beforeTread = SynapheiaDiagonalTrim.compose(Direction.UP, high, treadScene);
            var afterTread = SynapheiaDiagonalTrim.compose(Direction.UP, high, treadScene, treadEdges);
            Edge hinge = treadEdges.get(0);
            for (float t : new float[]{.3F, .5F, .7F}) {
                Point line = point(hinge, t);
                Point treadSample = new Point(line.x() - x * STRIPE, .5F, line.z() - z * STRIPE);
                Point wallSample = new Point(line.x() - x, .5F + STRIPE, line.z() - z);
                require(painted(Direction.UP, beforeTread, treadSample), "Uncut native tread lacks reference crossbar: " + facing);
                require(painted(back, beforeWall, wallSample), "Uncut native back lacks reference crossbar: " + facing);
                require(!covered(Direction.UP, afterTread, treadSample), "Tread hinge retained a ribbon: " + facing);
                require(!covered(back, afterWall, wallSample), "Ramp back hinge retained a ribbon: " + facing);
                Point outerWall = new Point(wallSample.x(), 1 - STRIPE, wallSample.z());
                require(painted(back, afterWall, outerWall), "Hinge cut removed the ramp's outer top frame: " + facing);
                seamSamples += 5;
            }
            // No neighbouring owner, a vertical owner gap, foreign material/alloy,
            // or differently oriented/unsupported profiles can open this hinge.
            empty(cache(stair, slope, 2 * x, 0, 2 * z), stair, Direction.UP, rule, treads, meshes, "air gap");
            empty(cache(stair, slope, x, 1, z), stair, Direction.UP, rule, treads, meshes, "height gap");
            empty(cache(slope, silver.getDefaultState().with(StairsBlock.FACING, facing), -x, 0, -z), slope, back, rule, List.of(wall), meshes, "alloy boundary");
            empty(cache(slope, otherStone.getDefaultState().with(StairsBlock.FACING, facing), -x, 0, -z), slope, back, rule, List.of(wall), meshes, "stone boundary");
            empty(cache(stair, slope.with(SlopeBlock.FACING, facing.rotateYClockwise()), x, 0, z), stair, Direction.UP, rule, treads, meshes, "different facing");
            empty(cache(stair, slope.with(SlopeBlock.HALF, BlockHalf.TOP), x, 0, z), stair, Direction.UP, rule, treads, meshes, "inverted ramp");
            empty(cache(stair.with(StairsBlock.SHAPE, StairShape.INNER_LEFT), slope, x, 0, z), stair.with(StairsBlock.SHAPE, StairShape.INNER_LEFT), Direction.UP, rule, treads, meshes, "corner stair");
            BlockState upperState = upper.getDefaultState().with(StairsBlock.FACING, facing);
            empty(cache(upperState, slope, x, 0, z), upperState, Direction.UP, rule,
                    SynapheiaMultifaceConnections.surfaces(upperState), meshes, "upper profile");
        }
        horizontalL(upper);
        require(edgeCases == 20 && controls == 32 && seamSamples >= 60, "Hinge matrix incomplete");
        System.out.println("ERYDON_TRIM_HINGE_OK reciprocal_edge_cases=" + edgeCases + " seam_samples=" + seamSamples
                + " gap_material_profile_controls=" + controls + " horizontal_l_cases=2 (four facings; actual lower tread and native ramp back)");
    }

    private static void horizontalL(Block upper) {
        BlockState state = upper.getDefaultState().with(StairsBlock.FACING, Direction.NORTH);
        Surface tread = SynapheiaMultifaceConnections.surfaces(state).stream()
                .filter(s -> s.face == Direction.UP && plane(s, Direction.Axis.Y, 1)).findFirst().orElseThrow();
        Surface cube = SynapheiaSlopeConnections.cubeFace(Direction.UP);
        var joined = SynapheiaDiagonalTrim.compose(Direction.UP, cube, List.of(placed(cube), new SynapheiaDiagonalTrim.PlacedSurface(tread, 1, 0, 0)));
        var gap = SynapheiaDiagonalTrim.compose(Direction.UP, cube, List.of(placed(cube), new SynapheiaDiagonalTrim.PlacedSurface(tread, 2, 0, 0)));
        Point seam = new Point(1 - STRIPE, 1, .25F), exposed = new Point(1 - STRIPE, 1, .75F);
        require(!covered(Direction.UP, joined, seam), "Horizontal L union retained its shared half-edge ribbon");
        require(painted(Direction.UP, joined, exposed), "Horizontal L union lost the exposed half-edge");
        require(painted(Direction.UP, joined, new Point(.5F, 1, STRIPE)), "Horizontal L union lost its outside frame");
        require(painted(Direction.UP, gap, seam), "Horizontal gap control lost its border");
        seamSamples += 4;
    }

    private static void empty(SynapheiaNeighbourCache cache, BlockState source, Direction face, SynapheiaManifest.Rule rule,
                               List<Surface> surfaces, BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> meshes,
                               String context) {
        require(SynapheiaTrimHinges.edges(cache, source, face, rule, surfaces, meshes).isEmpty(), "False hinge across " + context);
        controls++;
    }

    /** Native straight ramp vertices and production scalar rotation, as used by MixedTrim. */
    private static List<Surface> rampMesh(Direction facing, BlockHalf half) {
        int y = switch (facing) { case EAST -> 0; case SOUTH -> 90; case WEST -> 180; case NORTH -> 270; default -> throw new AssertionError(); };
        FixedSlopeRotation rotation = FixedSlopeRotation.of(half == BlockHalf.TOP ? 180 : 0, y);
        List<Surface> result = new ArrayList<>(List.of(
                rotated(rotation, Direction.UP, new Point(0,1,0), new Point(0,1,1), new Point(1,0,1), new Point(1,0,0)),
                rotated(rotation, Direction.DOWN, new Point(0,0,0), new Point(1,0,0), new Point(1,0,1), new Point(0,0,1)),
                rotated(rotation, Direction.WEST, new Point(0,0,0), new Point(0,0,1), new Point(0,1,1), new Point(0,1,0))));
        for (Direction side : List.of(Direction.NORTH, Direction.SOUTH)) {
            float z = side == Direction.NORTH ? 0 : 1;
            result.add(rotated(rotation, side, new Point(0,0,z), new Point(1,0,z), new Point(0,1,z)));
        }
        return List.copyOf(result);
    }
    private static Surface rotated(FixedSlopeRotation rotation, Direction face, Point... points) {
        return new Surface(rotation.mapFace(face), Arrays.stream(points).map(p -> new Point(rotation.positionX(p.x(),p.y(),p.z()),
                rotation.positionY(p.x(),p.y(),p.z()), rotation.positionZ(p.x(),p.y(),p.z()))).toArray(Point[]::new));
    }

    private static boolean painted(Direction face, List<List<SynapheiaDiagonalTrim.Vertex>> primitives, Point p) {
        return hit(face, primitives, p, true);
    }
    private static boolean covered(Direction face, List<List<SynapheiaDiagonalTrim.Vertex>> primitives, Point p) {
        return hit(face, primitives, p, false);
    }
    private static boolean hit(Direction face, List<List<SynapheiaDiagonalTrim.Vertex>> primitives, Point p, boolean paint) {
        for (var primitive : primitives) for (int i = 1; i + 1 < primitive.size(); i++) {
            var a = primitive.get(0); var b = primitive.get(i); var c = primitive.get(i + 1);
            float as = s(face,a.x(),a.y(),a.z()), at = t(face,a.x(),a.y(),a.z());
            float bs = s(face,b.x(),b.y(),b.z()), bt = t(face,b.x(),b.y(),b.z());
            float cs = s(face,c.x(),c.y(),c.z()), ct = t(face,c.x(),c.y(),c.z());
            float ps = s(face,p.x(),p.y(),p.z()), pt = t(face,p.x(),p.y(),p.z());
            float denominator = (bt - ct) * (as - cs) + (cs - bs) * (at - ct);
            if (Math.abs(denominator) < EPS * EPS) continue;
            float u = ((bt - ct) * (ps - cs) + (cs - bs) * (pt - ct)) / denominator;
            float v = ((ct - at) * (ps - cs) + (as - cs) * (pt - ct)) / denominator, w = 1 - u - v;
            if (u < -EPS || v < -EPS || w < -EPS) continue;
            float textureV = u * a.v() + v * b.v() + w * c.v();
            if (!paint || textureV >= 6F / 64 - EPS && textureV < 9F / 64 + EPS) return true;
        }
        return false;
    }
    private static float s(Direction face, float x, float y, float z) { return face.getAxis() == Direction.Axis.X ? z : x; }
    private static float t(Direction face, float x, float y, float z) { return face.getAxis() == Direction.Axis.Y ? z : y; }
    private static Surface halfWidth(Surface source, Direction facing) {
        return new Surface(source.face, Arrays.stream(source.points).map(p -> facing.getAxis() == Direction.Axis.Z
                ? new Point(Math.min(p.x(), .5F), p.y(), p.z()) : new Point(p.x(), p.y(), Math.min(p.z(), .5F))).toArray(Point[]::new));
    }
    private static boolean plane(Surface source, Direction.Axis axis, float value) {
        return Arrays.stream(source.points).allMatch(p -> Math.abs((axis == Direction.Axis.Y ? p.y() : axis == Direction.Axis.X ? p.x() : p.z()) - value) < EPS);
    }
    private static float length(List<Edge> edges) { float value = 0; for (Edge edge : edges) { Point d = edge.b().minus(edge.a()); value += (float)Math.sqrt(d.dot(d)); } return value; }
    private static boolean equalEdges(List<Edge> first, List<Edge> second) {
        return first.size() == second.size() && first.stream().allMatch(a -> second.stream().anyMatch(b -> a.a().near(b.a()) && a.b().near(b.b()) || a.a().near(b.b()) && a.b().near(b.a())));
    }
    private static Edge shifted(Edge e, int x, int z) { return new Edge(e.a().shifted(x,0,z), e.b().shifted(x,0,z)); }
    private static Point point(Edge edge, float t) { Point a = edge.a(), d = edge.b().minus(a); return new Point(a.x()+d.x()*t,a.y()+d.y()*t,a.z()+d.z()*t); }
    private static SynapheiaDiagonalTrim.PlacedSurface placed(Surface s) { return new SynapheiaDiagonalTrim.PlacedSurface(s,0,0,0); }
    private static SynapheiaNeighbourCache cache(BlockState source, BlockState neighbour, int x, int y, int z) {
        BlockPos target = new BlockPos(x,y,z);
        return new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? source : pos.equals(target) ? neighbour : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
    }
    private static Block register(String path, int type) {
        Identifier id = new Identifier("erydon", path);
        Block existing = Registries.BLOCK.get(id);
        if (existing != Blocks.AIR) return existing;
        Block block = type == 0 ? new ShallowStairsBottomBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE))
                : type == 1 ? new ShallowStairsTopBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE))
                : new SlopeBlock(Block.Settings.copy(Blocks.STONE));
        Registry.register(Registries.BLOCK,id,block);
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return block;
    }
    private static SynapheiaManifest.Rule rule(Block... blocks) {
        return new SynapheiaManifest.Rule(new Identifier("erydon","trim_hinge_probe"),"fixture", SynapheiaManifest.Method.OVERLAY_CTM,
                IntStream.range(0,47).mapToObj(i -> new Identifier("minecraft","optifine/ctm/overlay/trim/bronze/"+i)).toList(),
                Set.of(Direction.values()), Arrays.stream(blocks).map(Registries.BLOCK::getId).collect(java.util.stream.Collectors.toUnmodifiableSet()),
                Set.of(), SynapheiaManifest.OverlayShape.SOURCE, SynapheiaManifest.OverlayConnection.RULE, true,20);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
