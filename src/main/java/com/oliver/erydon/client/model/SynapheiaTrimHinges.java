package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import com.oliver.erydon.block.SlopeBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Edge;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Shared creases where native Trim can continue onto the next face. */
final class SynapheiaTrimHinges {
    private static final float EPS = .00001F;
    private SynapheiaTrimHinges() { }

    static boolean tread(BlockState state, Direction face) {
        if (state.getBlock() instanceof ShallowStairsBottomBlock
                || state.getBlock() instanceof ShallowStairsTopBlock) return face == Direction.UP;
        return face == (state.get(StairsBlock.HALF) == BlockHalf.BOTTOM ? Direction.UP : Direction.DOWN);
    }

    static boolean standardTrimStair(BlockState state) {
        return SynapheiaMultifaceConnections.supportsTrimStair(state)
                && !(state.getBlock() instanceof ShallowStairsBottomBlock)
                && !(state.getBlock() instanceof ShallowStairsTopBlock);
    }

    /** Corners and mixed stair/block groups keep a separate outline on each actual plane. */
    static boolean usesPlanarStepFaces(SynapheiaNeighbourCache cache, BlockState step, Identifier id,
                                      SynapheiaManifest.Rule rule, int x, int y, int z) {
        if (step.get(StairsBlock.SHAPE) != StairShape.STRAIGHT) return true;
        for (Direction side : Direction.values()) {
            int dx = x + side.getOffsetX(), dy = y + side.getOffsetY(), dz = z + side.getOffsetZ();
            if (!inCache(dx, dy, dz)) continue;
            BlockState other = cache.get(dx, dy, dz);
            boolean stair = standardTrimStair(other);
            if (!stair && !other.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN)) continue;
            if (!SynapheiaRepeatBakedModel.overlayBlocksConnect(rule, id, Registries.BLOCK.getId(other.getBlock())))
                continue;
            if (!stair || other.get(StairsBlock.SHAPE) != StairShape.STRAIGHT
                    || other.get(StairsBlock.FACING) != step.get(StairsBlock.FACING)
                    || other.get(StairsBlock.HALF) != step.get(StairsBlock.HALF)) return true;
        }
        return false;
    }

    private static boolean inCache(int x, int y, int z) {
        return Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1;
    }

    /** Straight stair runs can carry their two outside rails directly across their own steps. */
    static void addStepEdges(List<Edge> result, SynapheiaNeighbourCache cache, BlockState owner,
                             SynapheiaManifest.Rule rule, SynapheiaDiagonalTrim.PlacedSurface placed,
                             BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (!standardTrimStair(owner)) return;
        Surface source = placed.surface();
        if (source.face == null || !rule.faces().contains(source.face)) return;
        boolean sourceTread = tread(owner, source.face) && !SynapheiaMultifaceConnections.hasUnitFaceSpans(source);
        if (!sourceTread && !rise(owner, source)) return;
        Identifier id = Registries.BLOCK.getId(owner.getBlock());
        if (usesPlanarStepFaces(cache, owner, id, rule, placed.x(), placed.y(), placed.z())) return;

        for (Surface candidate : SynapheiaMultifaceConnections.perimeterSurfaces(owner)) {
            if (!rule.faces().contains(candidate.face)) continue;
            boolean continues = sourceTread ? rise(owner, candidate)
                    : tread(owner, candidate.face) && !SynapheiaMultifaceConnections.hasUnitFaceSpans(candidate);
            if (!continues) continue;
            for (Surface visible : SynapheiaInlayStairConnections.visibleParts(cache, id, rule, candidate,
                    placed.x(), placed.y(), placed.z(), slopes)) {
                addSharedEdges(result, source, visible, placed);
            }
        }
    }

    private static boolean rise(BlockState state, Surface face) {
        if (face.face.getAxis() == Direction.Axis.Y || !SynapheiaMultifaceConnections.hasPerimeterThickness(face)
                || SynapheiaMultifaceConnections.hasUnitFaceSpans(face)) return false;
        return !face.onBoundary(face.face) || face.face == state.get(StairsBlock.FACING).getOpposite();
    }

    private static void addSharedEdges(List<Edge> result, Surface source, Surface target,
                                       SynapheiaDiagonalTrim.PlacedSurface placed) {
        for (int i = 0; i < source.points.length; i++) {
            Edge a = new Edge(source.points[i], source.points[(i + 1) % source.points.length]);
            if (a.a().near(a.b())) continue;
            for (int j = 0; j < target.points.length; j++) {
                Edge b = new Edge(target.points[j], target.points[(j + 1) % target.points.length]);
                Interval shared = overlap(a, b);
                if (shared == null) continue;
                Edge edge = part(a, shared.lo, shared.hi);
                result.add(new Edge(edge.a().shifted(placed.x(), placed.y(), placed.z()),
                        edge.b().shifted(placed.x(), placed.y(), placed.z())));
            }
        }
    }

    /**
     * Returns exact positive-span seams in the source owner's coordinates.
     * This narrowly handles the native straight, bottom 45-degree ramp beside
     * the same-facing lower shallow stair at the same owner height. Ordinary
     * cubes, sloped hypotenuse folds and other stair profiles retain their paths.
     */
    static List<Edge> edges(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                            SynapheiaManifest.Rule rule, List<Surface> sourceSurfaces,
                            BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (cache == null || sourceSurfaces.isEmpty() || !trimRule(rule)) return List.of();
        boolean rampSource = ramp(state);
        boolean stairSource = lower(state);
        if (!rampSource && !stairSource) return List.of();
        Direction facing = state.get(StairsBlock.FACING);
        Direction back = facing.getOpposite();
        if (face != (rampSource ? back : Direction.UP)
                || !rule.faces().contains(back) || !rule.faces().contains(Direction.UP)) return List.of();
        Direction neighbour = rampSource ? back : facing;
        int dx = neighbour.getOffsetX(), dz = neighbour.getOffsetZ();
        BlockState other = cache.get(dx, 0, dz);
        if (!(rampSource ? lower(other) : ramp(other)) || other.get(StairsBlock.FACING) != facing) return List.of();
        Identifier sourceId = Registries.BLOCK.getId(state.getBlock());
        Identifier otherId = Registries.BLOCK.getId(other.getBlock());
        if (!nativeTrim(sourceId) || !nativeTrim(otherId)
                || !SynapheiaRepeatBakedModel.overlayBlocksConnect(rule, sourceId, otherId)) return List.of();

        BlockState ramp = rampSource ? state : other;
        BlockState stair = rampSource ? other : state;
        int rx = rampSource ? 0 : dx, rz = rampSource ? 0 : dz;
        int sx = rampSource ? dx : 0, sz = rampSource ? dz : 0;
        // Get the actual baked back, not a collision box or a manufactured cube.
        Surface wall = null;
        for (Surface candidate : slopes.apply(ramp, ErydonSlopeModelClassifier.Family.STANDARD)) {
            if (candidate.face == back && candidate.onBoundary(back)
                    && rectangle(candidate, back, 0, 1, 0, 1)) wall = candidate;
        }
        if (wall == null) return List.of();
        List<SynapheiaDiagonalTrim.PlacedSurface> covers = new ArrayList<>();
        List<Surface> stairSurfaces = SynapheiaMultifaceConnections.surfaces(stair);
        for (Surface candidate : stairSurfaces) {
            if (candidate.face == facing && candidate.onBoundary(facing))
                covers.add(new SynapheiaDiagonalTrim.PlacedSurface(candidate, sx - rx, 0, sz - rz));
        }
        if (covers.isEmpty()) return List.of();
        List<Surface> visibleWall = SynapheiaDiagonalTrim.visibleParts(back, wall, covers);
        List<Edge> result = new ArrayList<>();
        var towardsRamp = new SynapheiaRepeatBakedModel.Offset(facing.getOffsetX(), 0, facing.getOffsetZ());
        for (Surface tread : stairSurfaces) {
            if (tread.face != Direction.UP || !plane(tread, Direction.Axis.Y, .5F)) continue;
            Edge border = tread.boundary(towardsRamp);
            if (border == null) continue;
            Edge hinge = shifted(border, sx, sz);
            List<Interval> admitted = new ArrayList<>();
            for (Surface visible : visibleWall) for (int i = 0; i < visible.points.length; i++) {
                Edge wallBorder = new Edge(visible.points[i].shifted(rx, 0, rz),
                        visible.points[(i + 1) % visible.points.length].shifted(rx, 0, rz));
                Interval shared = overlap(hinge, wallBorder);
                if (shared == null) continue;
                for (Surface source : sourceSurfaces) {
                    Interval piece = inside(face, source, hinge);
                    if (piece == null) continue;
                    float lo = Math.max(shared.lo, piece.lo), hi = Math.min(shared.hi, piece.hi);
                    if (hi - lo > EPS) admitted.add(new Interval(lo, hi));
                }
            }
            admitted.sort(Comparator.comparingDouble(Interval::lo));
            float lo = -1, hi = -1;
            for (Interval interval : admitted) {
                if (lo < 0) { lo = interval.lo; hi = interval.hi; }
                else if (interval.lo <= hi + EPS) hi = Math.max(hi, interval.hi);
                else { result.add(part(hinge, lo, hi)); lo = interval.lo; hi = interval.hi; }
            }
            if (lo >= 0) result.add(part(hinge, lo, hi));
        }
        return List.copyOf(result);
    }

    private static boolean lower(BlockState state) {
        return state.getBlock() instanceof ShallowStairsBottomBlock && state.get(StairsBlock.SHAPE) == StairShape.STRAIGHT;
    }

    private static boolean ramp(BlockState state) {
        return state.getBlock() instanceof SlopeBlock && state.get(SlopeBlock.SHAPE) == SlopeBlock.SlopeShape.STRAIGHT
                && state.get(SlopeBlock.HALF) == BlockHalf.BOTTOM;
    }

    private static boolean nativeTrim(Identifier id) {
        return "erydon".equals(id.getNamespace()) && id.getPath().contains("_trim_");
    }

    private static boolean trimRule(SynapheiaManifest.Rule rule) {
        if (rule.method() != SynapheiaManifest.Method.OVERLAY_CTM || rule.overlayShape() != SynapheiaManifest.OverlayShape.SOURCE
                || rule.tiles().size() != 47) return false;
        String tile = rule.tiles().get(SynapheiaDiagonalTrim.EDGE_TILE).getPath();
        return tile.endsWith("/overlay/trim/bronze/14") || tile.endsWith("/overlay/trim/silver/14");
    }

    /** The unmodified native solid back is one full square, independently of its triangulated side. */
    private static boolean rectangle(Surface surface, Direction face, float minS, float maxS, float minT, float maxT) {
        int corners = 0;
        for (Point p : surface.points) {
            float s = s(face, p), t = t(face, p);
            if ((Math.abs(s - minS) > EPS && Math.abs(s - maxS) > EPS)
                    || (Math.abs(t - minT) > EPS && Math.abs(t - maxT) > EPS)) return false;
            corners |= 1 << ((Math.abs(s - maxS) <= EPS ? 1 : 0) | (Math.abs(t - maxT) <= EPS ? 2 : 0));
        }
        return corners == 15;
    }

    /** Exact convex polygon/line clipping; a mere corner contributes no span. */
    private static Interval inside(Direction face, Surface polygon, Edge edge) {
        float plane = coordinate(edge.a(), face.getAxis());
        if (polygon.points.length < 3 || !plane(polygon, face.getAxis(), plane)
                || Math.abs(coordinate(edge.b(), face.getAxis()) - plane) > EPS) return null;
        float area = 0;
        for (int i = 0; i < polygon.points.length; i++) {
            Point a = polygon.points[i], b = polygon.points[(i + 1) % polygon.points.length];
            area += s(face, a) * t(face, b) - s(face, b) * t(face, a);
        }
        if (Math.abs(area) <= EPS * EPS) return null;
        float sign = Math.signum(area), lo = 0, hi = 1;
        for (int i = 0; i < polygon.points.length; i++) {
            Point a = polygon.points[i], b = polygon.points[(i + 1) % polygon.points.length];
            float ds = s(face, b) - s(face, a), dt = t(face, b) - t(face, a);
            float first = sign * (ds * (t(face, edge.a()) - t(face, a)) - dt * (s(face, edge.a()) - s(face, a)));
            float second = sign * (ds * (t(face, edge.b()) - t(face, a)) - dt * (s(face, edge.b()) - s(face, a)));
            float delta = second - first;
            if (Math.abs(delta) <= EPS * EPS) { if (first < -EPS) return null; }
            else if (delta > 0) lo = Math.max(lo, -first / delta);
            else hi = Math.min(hi, -first / delta);
            if (hi - lo <= EPS) return null;
        }
        return new Interval(lo, hi);
    }

    private static Interval overlap(Edge source, Edge other) {
        Point d = source.b().minus(source.a());
        float length = d.dot(d);
        if (length <= EPS * EPS) return null;
        Point a = d.cross(other.a().minus(source.a())), b = d.cross(other.b().minus(source.a()));
        if (a.dot(a) > EPS * EPS * length || b.dot(b) > EPS * EPS * length) return null;
        float first = other.a().minus(source.a()).dot(d) / length, second = other.b().minus(source.a()).dot(d) / length;
        float lo = Math.max(0, Math.min(first, second)), hi = Math.min(1, Math.max(first, second));
        return hi - lo > EPS ? new Interval(lo, hi) : null;
    }

    private static boolean plane(Surface surface, Direction.Axis axis, float plane) {
        for (Point p : surface.points) if (Math.abs(coordinate(p, axis) - plane) > EPS) return false;
        return true;
    }
    private static Edge shifted(Edge edge, int x, int z) { return new Edge(edge.a().shifted(x, 0, z), edge.b().shifted(x, 0, z)); }
    private static Edge part(Edge edge, float lo, float hi) {
        Point a = edge.a(), d = edge.b().minus(a);
        return new Edge(new Point(a.x() + d.x() * lo, a.y() + d.y() * lo, a.z() + d.z() * lo),
                new Point(a.x() + d.x() * hi, a.y() + d.y() * hi, a.z() + d.z() * hi));
    }
    private static float coordinate(Point p, Direction.Axis axis) { return switch (axis) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); }; }
    private static float s(Direction face, Point p) { return face.getAxis() == Direction.Axis.X ? p.z() : p.x(); }
    private static float t(Direction face, Point p) { return face.getAxis() == Direction.Axis.Y ? p.z() : p.y(); }
    private record Interval(float lo, float hi) { }
}
