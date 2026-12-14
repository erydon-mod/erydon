package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ShallowStairsBlockBase;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.StairShape;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.function.BiFunction;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Edge;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Stair overlays follow signed texture cells while neighbours retain their real owners. */
final class SynapheiaInlayStairConnections {
    private static final float EPS = .0001F;
    private static final float INSIDE = EPS * 4;
    private static final List<Surface> CUBE_FACES = cubeFaces();

    private SynapheiaInlayStairConnections() { }

    /** Straight complementary profiles overlap by a quarter block at each ascending step. */
    static boolean joinsShallowFlight(BlockState source, BlockState neighbour, Direction offset, int dy,
                                      SynapheiaManifest.Rule rule) {
        boolean lower = source.getBlock() instanceof ShallowStairsBottomBlock;
        boolean upper = source.getBlock() instanceof ShallowStairsTopBlock;
        if ((!lower && !upper) || !SynapheiaMultifaceConnections.supportsInlayStair(neighbour)) return false;
        Direction uphill = source.get(StairsBlock.FACING);
        if (neighbour.get(StairsBlock.FACING) != uphill || source.get(StairsBlock.SHAPE) != StairShape.STRAIGHT
                || neighbour.get(StairsBlock.SHAPE) != StairShape.STRAIGHT) return false;
        boolean complementary;
        if (offset == uphill) {
            complementary = lower ? dy == 0 && neighbour.getBlock() instanceof ShallowStairsTopBlock
                    : dy == 1 && neighbour.getBlock() instanceof ShallowStairsBottomBlock;
        } else if (offset == uphill.getOpposite()) {
            complementary = upper ? dy == 0 && neighbour.getBlock() instanceof ShallowStairsBottomBlock
                    : dy == -1 && neighbour.getBlock() instanceof ShallowStairsTopBlock;
        } else return false;
        return complementary && connects(rule, Registries.BLOCK.getId(source.getBlock()), neighbour);
    }

    /** The downhill face between successive treads is a riser even at its owner's grid edge. */
    static boolean isShallowFlightRiser(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                       SynapheiaManifest.Rule rule, List<SpiralStairCtmGeometry.Vertex> vertices) {
        boolean upper = state.getBlock() instanceof ShallowStairsTopBlock;
        if ((!upper && !(state.getBlock() instanceof ShallowStairsBottomBlock)) || face == null
                || state.get(StairsBlock.FACING).getOpposite() != face
                || !SynapheiaMultifaceConnections.supportsInlayStair(state)) return false;
        float boundary = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        for (var vertex : vertices) {
            float position = face.getAxis() == Direction.Axis.X ? vertex.x() : vertex.z();
            if (Math.abs(position - boundary) > EPS) return false;
        }
        int dy = upper ? 0 : -1;
        return joinsShallowFlight(state, cache.get(face.getOffsetX(), dy, face.getOffsetZ()), face, dy, rule);
    }

    static int mask(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                    SynapheiaManifest.Rule rule, Surface source, SynapheiaCellGeometry.Cell cell,
                    BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (cell == null) cell = singleCell(face, source);
        // Some source-only callers deliberately query a whole face crossing cells.
        // Its established owner-local result is not an emitted texture-cell mask.
        if (cell == null) return legacyMask(cache, state, face, rule, source, slopes);
        int cx = cell.offsetX(face), cy = cell.offsetY(face), cz = cell.offsetZ(face);
        Surface physical = withFace(source, face);
        Surface local = shifted(physical, -cx, -cy, -cz);
        Identifier sourceId = Registries.BLOCK.getId(state.getBlock());
        return SynapheiaSlopeConnections.mask(face, local, (dx, dy, dz, edge) -> {
            Edge physicalEdge = shifted(edge, cx, cy, cz);
            int tx = cx + dx, ty = cy + dy, tz = cz + dz;
            // A lower stair extends 8/16 below its owner. A DOWN projection keeps
            // world X/Z and may meet the previous upper unit one owner below.
            int first = face == Direction.DOWN && physical.sloped()
                    && Math.min(physicalEdge.a().y(), physicalEdge.b().y()) < -EPS ? -1 : 0;
            for (int above = first; above <= 1; above++) {
                int oy = ty + above;
                if (!inCache(tx, oy, tz)) continue;
                BlockState targetState = cache.get(tx, oy, tz);
                if (!connects(rule, sourceId, targetState)) continue;
                boolean own = tx == 0 && oy == 0 && tz == 0;
                List<Surface> joined = new ArrayList<>();
                for (Surface raw : surfaces(targetState, slopes)) {
                    if (raw.face == null || !rule.faces().contains(raw.face)) continue;
                    // At slab height the underside can touch the top or wall of
                    // another flight along one edge. Only join like surfaces there.
                    if (targetState.getBlock() instanceof ShallowStairsBlockBase
                            && (face == Direction.DOWN) != (raw.face == Direction.DOWN)) continue;
                    if (own && (raw.face != face || !differentTangentCell(face, cx, cy, cz, tx, ty, tz))) continue;
                    Surface target = clip(raw, 0, ty - oy, 0, face.getAxis());
                    if (target == null || !SynapheiaSlopeConnections.surfacesJoin(
                            face, physical, target, physicalEdge, tx, oy, tz)) continue;
                    for (Surface part : visibleParts(cache, sourceId, rule, target, tx, oy, tz, slopes)) {
                        if (SynapheiaSlopeConnections.surfacesJoin(face, physical, part,
                                physicalEdge, tx, oy, tz)) joined.add(part);
                    }
                }
                if (coversBoundary(joined, physicalEdge, tx, oy, tz)) return true;
            }
            // Only horizontal steps can bridge a riser. A sloped underside must meet geometrically.
            return face.getAxis() == Direction.Axis.Y && !physical.sloped() && (dx != 0 || dz != 0)
                    && projectedStep(cache, state, sourceId, face, rule, physical, physicalEdge, tx, tz, slopes);
        });
    }

    private static boolean projectedStep(SynapheiaNeighbourCache cache, BlockState sourceState,
                                         Identifier sourceId, Direction face, SynapheiaManifest.Rule rule,
                                         Surface source, Edge edge, int tx, int tz,
                                         BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (!rule.faces().contains(face) || !inCache(tx, 0, tz)) return false;
        float sourceHeight = coordinate(edge.a(), Direction.Axis.Y);
        if (Math.abs(coordinate(edge.b(), Direction.Axis.Y) - sourceHeight) > EPS) return false;
        for (int oy = -1; oy <= 1; oy++) {
            if (tx == 0 && oy == 0 && tz == 0) continue;
            BlockState targetState = cache.get(tx, oy, tz);
            if (!SynapheiaMultifaceConnections.supportsInlayStair(targetState)
                    || !connects(rule, sourceId, targetState)) continue;
            List<Surface> targetSurfaces = surfaces(targetState, slopes);
            var checkedHeights = new TreeSet<Float>();
            for (Surface raw : targetSurfaces) {
                if (raw.face != face || raw.sloped()) continue;
                float targetHeight = raw.points[0].y() + oy;
                if (!checkedHeights.add(targetHeight)) continue;
                float delta = Math.abs(targetHeight - sourceHeight);
                if (delta <= EPS || delta > .5F + EPS) continue;
                Edge projected = atHeight(edge, targetHeight);
                List<Surface> joined = new ArrayList<>();
                for (Surface part : targetSurfaces) {
                    if (part.face != face || Math.abs(part.points[0].y() + oy - targetHeight) > EPS) continue;
                    Surface target = clip(part, 0, 0, 0, Direction.Axis.Y);
                    if (target == null || !SynapheiaSlopeConnections.surfacesJoin(face, source, target,
                            projected, tx, oy, tz)) continue;
                    for (Surface visible : visibleParts(cache, sourceId, rule, target, tx, oy, tz, slopes)) {
                        if (SynapheiaSlopeConnections.surfacesJoin(face, source, visible,
                                projected, tx, oy, tz)) joined.add(visible);
                    }
                }
                if (!coversBoundary(joined, projected, tx, oy, tz)) continue;
                if (!riser(sourceState, targetState, face, edge, sourceHeight, targetHeight, tx, oy, tz)) continue;
                return true;
            }
        }
        return false;
    }

    /** Both solids meet below a tread (above an underside), with a solid riser between them. */
    private static boolean riser(BlockState source, BlockState target, Direction face, Edge edge,
                                  float a, float b, int tx, int ty, int tz) {
        boolean up = face == Direction.UP;
        float common = up ? Math.min(a, b) - INSIDE : Math.max(a, b) + INSIDE;
        if (!solid(source, edge, common, 0, 0, 0, tx, tz, false)
                || !solid(target, edge, common, tx, ty, tz, tx, tz, true)) return false;
        boolean targetRiser = up ? b > a : b < a;
        BlockState tall = targetRiser ? target : source;
        int ox = targetRiser ? tx : 0, oy = targetRiser ? ty : 0, oz = targetRiser ? tz : 0;
        var levels = new TreeSet<Float>();
        float lo = Math.min(a, b), hi = Math.max(a, b);
        levels.add(lo); levels.add(hi);
        for (Surface part : SynapheiaMultifaceConnections.surfaces(tall)) for (Point p : part.points) {
            float y = p.y() + oy;
            if (y > lo + EPS && y < hi - EPS) levels.add(y);
        }
        Float previous = null;
        for (float next : levels) {
            if (previous != null && !solid(tall, edge, (previous + next) / 2, ox, oy, oz,
                    tx, tz, targetRiser)) return false;
            previous = next;
        }
        return true;
    }

    private static boolean solid(BlockState state, Edge edge, float height, int ox, int oy, int oz,
                                  int tx, int tz, boolean target) {
        int sx = Integer.signum(tx) * (target ? 1 : -1), sz = Integer.signum(tz) * (target ? 1 : -1);
        Direction inside = sx != 0 ? sx > 0 ? Direction.EAST : Direction.WEST
                : sz > 0 ? Direction.SOUTH : Direction.NORTH;
        Edge line = atHeight(edge, height);
        // The built-in volume query moves along one axis. At a CTM corner also
        // move the other horizontal axis inside, excluding point-only contacts.
        if (sx != 0 && sz != 0) line = shifted(line, 0, 0, sz * INSIDE);
        return SynapheiaMultifaceConnections.occludesEdge(state, line, ox, oy, oz, inside);
    }

    private static boolean visible(SynapheiaNeighbourCache cache, Identifier source,
                                   SynapheiaManifest.Rule rule, Edge edge,
                                   int ox, int oy, int oz, Direction face) {
        if (!rule.innerSeams()) return true;
        float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        float owner = face.getAxis() == Direction.Axis.X ? ox : face.getAxis() == Direction.Axis.Y ? oy : oz;
        if (Math.abs(coordinate(edge.a(), face.getAxis()) - owner - plane) > .0006F
                || Math.abs(coordinate(edge.b(), face.getAxis()) - owner - plane) > .0006F) return true;
        int x = ox + face.getOffsetX(), y = oy + face.getOffsetY(), z = oz + face.getOffsetZ();
        if (!inCache(x, y, z)) return false;
        BlockState cover = cache.get(x, y, z);
        if (!connects(rule, source, cover)) return true;
        return SynapheiaMultifaceConnections.supports(cover)
                && !SynapheiaMultifaceConnections.occludesEdge(cover, edge, x, y, z, face);
    }

    /**
     * Visibility belongs to the positive-area part of the requested cell. An
     * upper stair owned below a negative cell can cover that part, while its top
     * merely touching the border of the positive cell must not hide that cell.
     */
    static List<Surface> visibleParts(SynapheiaNeighbourCache cache, Identifier source,
                                              SynapheiaManifest.Rule rule, Surface target,
                                              int ox, int oy, int oz,
                                              BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (!rule.innerSeams() || target.face == null || target.sloped()) return List.of(target);
        Direction face = target.face;
        float plane = coordinate(target.points[0], face.getAxis());
        for (Point p : target.points)
            if (Math.abs(coordinate(p, face.getAxis()) - plane) > EPS) return List.of(target);
        int x = ox + face.getOffsetX(), z = oz + face.getOffsetZ();
        // Horizontal overhangs are absent from the authored stair family. For a
        // vertical face only the cell directly in front can contain a cover.
        if (face.getAxis() != Direction.Axis.Y) {
            float boundary = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
            if (Math.abs(plane - boundary) > .0006F) return List.of(target);
        }
        if (!inCache(x, 0, z)) return List.of();
        List<SynapheiaDiagonalTrim.PlacedSurface> covers = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            BlockState cover = cache.get(x, y, z);
            // An opaque neighbouring material can hide a matching target even
            // though it cannot itself continue this inlay's border.
            if (!connects(rule, source, cover) && !cover.isOpaque()) continue;
            for (Surface part : surfaces(cover, slopes)) {
                if (part.face != face.getOpposite()) continue;
                boolean coplanar = true;
                for (Point p : part.points) {
                    Point moved = p.shifted(x - ox, y - oy, z - oz);
                    if (Math.abs(coordinate(moved, face.getAxis()) - plane) > .00001F) {
                        coplanar = false;
                        break;
                    }
                }
                if (coplanar) covers.add(new SynapheiaDiagonalTrim.PlacedSurface(part, x - ox, y - oy, z - oz));
            }
        }
        return SynapheiaDiagonalTrim.visibleParts(face, target, covers);
    }

    /**
     * Cell clipping puts the queried edge on a target boundary. Foreground cuts
     * can leave triangles/trapezoids, whose bounding rectangles are insufficient
     * proof; union only their actual collinear boundary intervals.
     */
    private static boolean coversBoundary(List<Surface> targets, Edge edge, int ox, int oy, int oz) {
        if (targets.isEmpty()) return false;
        Point a = edge.a().shifted(-ox, -oy, -oz), b = edge.b().shifted(-ox, -oy, -oz);
        Point delta = b.minus(a);
        float length = delta.dot(delta);
        List<Interval> intervals = new ArrayList<>();
        for (Surface target : targets) for (int i = 0; i < target.points.length; i++) {
            Point p = target.points[i], q = target.points[(i + 1) % target.points.length];
            if (length <= EPS * EPS) {
                if (new Edge(p, q).contains(a)) return true;
                continue;
            }
            Point cp = delta.cross(p.minus(a)), cq = delta.cross(q.minus(a));
            if (cp.dot(cp) > EPS * EPS * length || cq.dot(cq) > EPS * EPS * length) continue;
            float u = p.minus(a).dot(delta) / length, v = q.minus(a).dot(delta) / length;
            float lo = Math.max(0, Math.min(u, v)), hi = Math.min(1, Math.max(u, v));
            if (hi - lo > EPS) intervals.add(new Interval(lo, hi));
        }
        intervals.sort(Comparator.comparingDouble(Interval::lo));
        float reached = 0;
        for (Interval interval : intervals) {
            if (interval.lo > reached + EPS) return false;
            reached = Math.max(reached, interval.hi);
            if (reached >= 1 - EPS) return true;
        }
        return false;
    }

    private record Interval(float lo, float hi) { }

    private static List<Surface> surfaces(BlockState state,
            BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        if (SynapheiaMultifaceConnections.supports(state)) return SynapheiaMultifaceConnections.surfaces(state);
        var family = ErydonSlopeModelClassifier.familyForId(Registries.BLOCK.getId(state.getBlock()));
        if (family != ErydonSlopeModelClassifier.Family.NONE) return slopes.apply(state, family);
        if (!state.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN)) return List.of();
        return CUBE_FACES;
    }

    private static List<Surface> cubeFaces() {
        List<Surface> faces = new ArrayList<>(6);
        for (Direction face : Direction.values()) faces.add(SynapheiaSlopeConnections.cubeFace(face));
        return List.copyOf(faces);
    }

    private static boolean connects(SynapheiaManifest.Rule rule, Identifier source, BlockState target) {
        return SynapheiaRepeatBakedModel.overlayBlocksConnect(rule, source, Registries.BLOCK.getId(target.getBlock()));
    }

    private static boolean differentTangentCell(Direction face, int cx, int cy, int cz, int tx, int ty, int tz) {
        return switch (face.getAxis()) { case X -> cy != ty || cz != tz; case Y -> cx != tx || cz != tz; case Z -> cx != tx || cy != ty; };
    }

    private static SynapheiaCellGeometry.Cell singleCell(Direction face, Surface source) {
        float minS = Float.POSITIVE_INFINITY, maxS = Float.NEGATIVE_INFINITY;
        float minT = Float.POSITIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
        for (Point p : source.points) {
            float s = face.getAxis() == Direction.Axis.X ? p.z() : p.x();
            float t = face.getAxis() == Direction.Axis.Y ? p.z() : p.y();
            minS = Math.min(minS, s); maxS = Math.max(maxS, s);
            minT = Math.min(minT, t); maxT = Math.max(maxT, t);
        }
        int s = (int)Math.floor(minS + .000001F), t = (int)Math.floor(minT + .000001F);
        return (int)Math.floor(maxS - .000001F) <= s && (int)Math.floor(maxT - .000001F) <= t
                ? new SynapheiaCellGeometry.Cell(s, t) : null;
    }

    /** A texture cell bounds two tangents, never the physical face's normal plane. */
    private static Surface clip(Surface surface, int x, int y, int z, Direction.Axis normalAxis) {
        List<Point> points = List.of(surface.points);
        boolean unchanged = true;
        for (Direction.Axis axis : Direction.Axis.values()) {
            if (axis == normalAxis) continue;
            float min = axis == Direction.Axis.X ? x : axis == Direction.Axis.Y ? y : z;
            float max = min + 1;
            float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
            for (Point p : points) { lo = Math.min(lo, coordinate(p, axis)); hi = Math.max(hi, coordinate(p, axis)); }
            if (hi < min - EPS || lo > max + EPS) return null;
            if (lo >= min && hi <= max) continue;
            unchanged = false;
            points = cut(points, axis, min, true);
            points = cut(points, axis, max, false);
            if (points.size() < 3) return null;
        }
        // Cached stair/cube faces and baked slope faces already carry their
        // geometric area. Only clipping can collapse a real patch into a line;
        // surfacesJoin also rejects a malformed zero-normal baked source.
        if (unchanged) return surface;
        Point origin = points.get(0), normal = new Point(0, 0, 0);
        for (int i = 1; i + 1 < points.size(); i++) {
            Point p = points.get(i).minus(origin).cross(points.get(i + 1).minus(origin));
            normal = new Point(normal.x() + p.x(), normal.y() + p.y(), normal.z() + p.z());
        }
        if (normal.dot(normal) <= EPS * EPS * EPS * EPS) return null;
        return new Surface(surface.face, points.toArray(Point[]::new));
    }

    private static List<Point> cut(List<Point> points, Direction.Axis axis, float plane, boolean above) {
        if (points.isEmpty()) return points;
        List<Point> out = new ArrayList<>(points.size() + 1);
        Point previous = points.get(points.size() - 1);
        boolean wasInside = above ? coordinate(previous, axis) >= plane : coordinate(previous, axis) <= plane;
        for (Point p : points) {
            boolean inside = above ? coordinate(p, axis) >= plane : coordinate(p, axis) <= plane;
            if (inside != wasInside) {
                float f = (plane - coordinate(previous, axis)) / (coordinate(p, axis) - coordinate(previous, axis));
                out.add(new Point(previous.x() + f * (p.x() - previous.x()), previous.y() + f * (p.y() - previous.y()),
                        previous.z() + f * (p.z() - previous.z())));
            }
            if (inside) out.add(p);
            previous = p; wasInside = inside;
        }
        return out;
    }

    private static float coordinate(Point p, Direction.Axis axis) {
        return switch (axis) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); };
    }
    private static Surface withFace(Surface source, Direction face) { return source.face == face ? source : new Surface(face, source.points); }
    private static Surface shifted(Surface source, int x, int y, int z) {
        if (x == 0 && y == 0 && z == 0) return source;
        Point[] points = new Point[source.points.length];
        for (int i = 0; i < points.length; i++) points[i] = source.points[i].shifted(x, y, z);
        return new Surface(source.face, points);
    }
    private static Edge shifted(Edge edge, float x, float y, float z) {
        if (x == 0 && y == 0 && z == 0) return edge;
        return new Edge(new Point(edge.a().x() + x, edge.a().y() + y, edge.a().z() + z),
                new Point(edge.b().x() + x, edge.b().y() + y, edge.b().z() + z));
    }
    private static Edge atHeight(Edge edge, float y) {
        return new Edge(new Point(edge.a().x(), y, edge.a().z()), new Point(edge.b().x(), y, edge.b().z()));
    }
    private static boolean inCache(int x, int y, int z) { return Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1; }

    /** Preserve whole-face source-only probes until their callers provide a texture cell. */
    private static int legacyMask(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                  SynapheiaManifest.Rule rule, Surface source,
                                  BiFunction<BlockState, ErydonSlopeModelClassifier.Family, List<Surface>> slopes) {
        return SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, state, face, rule, source, slopes);
    }
}
