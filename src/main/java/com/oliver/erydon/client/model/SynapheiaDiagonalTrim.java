package com.oliver.erydon.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.oliver.erydon.client.pom.InlaySubstrateTransport;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Edge;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Experimental Trim-only borders on the actual diagonal outline of a ramp side. */
final class SynapheiaDiagonalTrim {
    static final int EDGE_TILE = 14; // Three connected sides: only the top border remains.
    static final float RIBBON_WIDTH = 3.0F / 16.0F;
    private static final float EPS = 0.00001F;
    private static final float MIN_JOIN_EDGE = 1.0F / 256.0F;
    private static final boolean ENABLED = Boolean.parseBoolean(
            System.getProperty("erydon.debug.diagonalTrim", "true"));
    private static final ConcurrentHashMap<FragmentKey, List<List<Vertex>>> FRAGMENTS = new ConcurrentHashMap<>();
    static final int MAX_COMPOSITIONS=4096;
    // Guava's segmented cache has lock-free ordinary reads and a fixed retention limit;
    // varied surrounding slopes cannot accumulate plans for the lifetime of a world.
    private static final LoadingCache<CompositionKey,List<List<Vertex>>> COMPOSITIONS=CacheBuilder.newBuilder()
            .maximumSize(MAX_COMPOSITIONS).concurrencyLevel(4)
            .build(new CacheLoader<CompositionKey,List<List<Vertex>>>() {
                @Override public List<List<Vertex>> load(CompositionKey key) { return buildComposition(key); }
            });
    private static final LoadingCache<VisibilityKey,List<SynapheiaSlopeConnections.Surface>> VISIBLE_PARTS =
            CacheBuilder.newBuilder().maximumSize(MAX_COMPOSITIONS).concurrencyLevel(4)
                    .build(new CacheLoader<VisibilityKey,List<SynapheiaSlopeConnections.Surface>>() {
                        @Override public List<SynapheiaSlopeConnections.Surface> load(VisibilityKey key) {
                            return subtractCovers(key);
                        }
                    });
    private static final LoadingCache<SourceClipKey,List<List<Vertex>>> SOURCE_CLIPS =
            CacheBuilder.newBuilder().maximumSize(MAX_COMPOSITIONS).concurrencyLevel(4)
                    .build(new CacheLoader<SourceClipKey,List<List<Vertex>>>() {
                        @Override public List<List<Vertex>> load(SourceClipKey key) {
                            return buildSourceClip(key);
                        }
                    });

    private SynapheiaDiagonalTrim() { }

    static boolean eligible(Identifier block, SynapheiaManifest.Rule rule, Direction face) {
        if (!supportsRule(block,rule,face)) return false;
        var family = ErydonSlopeModelClassifier.familyForId(block);
        return family == ErydonSlopeModelClassifier.Family.STANDARD
                || family == ErydonSlopeModelClassifier.Family.SHALLOW_LOWER
                || family == ErydonSlopeModelClassifier.Family.SHALLOW_UPPER
                || family == ErydonSlopeModelClassifier.Family.STEEP_LOWER
                || family == ErydonSlopeModelClassifier.Family.STEEP_UPPER;
    }

    static boolean supportsRule(Identifier block, SynapheiaManifest.Rule rule, Direction face) {
        return face.getAxis() != Direction.Axis.Y && supportsPerimeter(block, rule);
    }

    static boolean supportsPerimeter(Identifier block, SynapheiaManifest.Rule rule) {
        if (!ENABLED || rule.tiles().size() != 47
                || rule.method() != SynapheiaManifest.Method.OVERLAY_CTM
                || rule.overlayShape() != SynapheiaManifest.OverlayShape.SOURCE
                || !block.getPath().contains("_trim_")) return false;
        // Both the native resources and current Collection rules use these shared tiles.
        // Do not rotate any of the detailed motifs or a third-party replacement rule.
        String tile = rule.tiles().get(EDGE_TILE).getPath();
        return tile.endsWith("/overlay/trim/bronze/14") || tile.endsWith("/overlay/trim/silver/14");
    }

    static void clear() {
        FRAGMENTS.clear(); COMPOSITIONS.invalidateAll(); COMPOSITIONS.cleanUp();
        VISIBLE_PARTS.invalidateAll(); VISIBLE_PARTS.cleanUp();
        SOURCE_CLIPS.invalidateAll(); SOURCE_CLIPS.cleanUp();
    }
    static int cachedFragmentCount() { return FRAGMENTS.size(); }
    static long cachedCompositionCount() { COMPOSITIONS.cleanUp(); return COMPOSITIONS.size(); }
    static long cachedVisibilityCount() { VISIBLE_PARTS.cleanUp(); return VISIBLE_PARTS.size(); }
    static long cachedSourceClipCount() { SOURCE_CLIPS.cleanUp(); return SOURCE_CLIPS.size(); }

    record PlacedSurface(SynapheiaSlopeConnections.Surface surface, int x, int y, int z) { }

    /** Compose the coplanar union locally, including the inset line crossing a raised cube corner. */
    static List<List<Vertex>> compose(Direction face, SynapheiaSlopeConnections.Surface target,
                                      List<PlacedSurface> neighbours) {
        return compose(face, target, neighbours, List.of());
    }

    static List<List<Vertex>> compose(Direction face, SynapheiaSlopeConnections.Surface target,
                                      List<PlacedSurface> neighbours, List<Edge> joinedEdges) {
        return COMPOSITIONS.getUnchecked(new CompositionKey(face, target, List.copyOf(neighbours),
                List.copyOf(joinedEdges)));
    }

    /** Positive-area overlap or a real shared edge; a corner alone does not join. */
    static boolean touches(Direction face, SynapheiaSlopeConnections.Surface target, PlacedSurface neighbour) {
        if (!samePlane(face, target, neighbour)) return false;
        List<Vertex> a = outline(target), b = shiftedOutline(neighbour);
        if (Math.abs(projectedArea(face, intersection(face, a, b))) > EPS * EPS) return true;
        for (int i = 0; i < target.points.length; i++) {
            var edge = new SynapheiaSlopeConnections.Edge(target.points[i], target.points[(i + 1) % target.points.length]);
            for (int j = 0; j < neighbour.surface.points.length; j++) {
                Point c = shift(neighbour.surface.points[j], neighbour);
                Point d = shift(neighbour.surface.points[(j + 1) % neighbour.surface.points.length], neighbour);
                if (edge.overlaps(new SynapheiaSlopeConnections.Edge(c, d))) return true;
            }
        }
        return false;
    }

    /**
     * Cached convex pieces of the visible face after coplanar foreground covers.
     * Only geometry is cached: source cell UVs, lighting and substrate records stay
     * with the eventual source emission. The original identity survives no overlap.
     */
    static List<SynapheiaSlopeConnections.Surface> visibleParts(Direction face,
            SynapheiaSlopeConnections.Surface target, List<PlacedSurface> covers) {
        if (covers.isEmpty()) return List.of(target);
        return VISIBLE_PARTS.getUnchecked(new VisibilityKey(face, target, List.copyOf(covers)));
    }

    /** Geometry-only clipping; each source keeps its own lighting and substrate record. */
    static List<List<Vertex>> clipToSource(Direction face, List<List<Vertex>> composed,
                                          List<SpiralStairCtmGeometry.Vertex> source) {
        if (composed.isEmpty()) return composed;
        List<Point> positions = new ArrayList<>(source.size());
        for (var p : source) {
            Point point = new Point(p.x(), p.y(), p.z());
            if (positions.stream().noneMatch(other -> samePoint(other, point))) positions.add(point);
        }
        if (positions.size() < 3) return List.of();
        return SOURCE_CLIPS.getUnchecked(new SourceClipKey(face, composed, List.copyOf(positions)));
    }

    static List<List<Vertex>> clipToVisibleFace(Direction face, List<List<Vertex>> composed,
                                                 SynapheiaSlopeConnections.Surface visible) {
        return SOURCE_CLIPS.getUnchecked(new SourceClipKey(face, composed, List.of(visible.points)));
    }

    private static List<List<Vertex>> buildSourceClip(SourceClipKey key) {
        List<Vertex> boundary = new ArrayList<>(key.source.size());
        for (Point p : key.source) boundary.add(point(p, 0, 0));
        if (Math.abs(projectedArea(key.face, boundary)) <= EPS * EPS) return List.of();
        float plane = normalCoordinate(key.face, key.source.get(0));
        for (Point p : key.source)
            if (Math.abs(normalCoordinate(key.face, p) - plane) > EPS) return List.of();
        List<List<Vertex>> result = new ArrayList<>();
        for (List<Vertex> primitive : key.composed) {
            List<Vertex> visible = new ArrayList<>(primitive.size());
            boolean coplanar = true;
            for (Vertex p : primitive) {
                if (Math.abs(normalCoordinate(key.face, new Point(p.x, p.y, p.z)) - plane) > EPS) {
                    coplanar = false;
                    break;
                }
                // The fourth Iris triangle corner has a duplicated position and
                // a synthetic bounding UV. Remove it before geometric clipping.
                if (visible.stream().noneMatch(other -> other.near(p))) visible.add(p);
            }
            if (!coplanar || visible.size() < 3) continue;
            List<Vertex> clipped = intersection(key.face, visible, boundary);
            if (clipped.size() >= 3 && Math.abs(projectedArea(key.face, clipped)) > EPS * EPS)
                result.addAll(primitives(clipped));
        }
        return List.copyOf(result);
    }

    private static List<SynapheiaSlopeConnections.Surface> subtractCovers(VisibilityKey key) {
        List<List<Vertex>> remaining = new ArrayList<>();
        remaining.add(outline(key.target));
        boolean changed = false;
        for (PlacedSurface cover : key.covers) {
            if (!samePlane(key.face, key.target, cover)) continue;
            List<Vertex> polygon = shiftedOutline(cover);
            float winding = Math.signum(projectedArea(key.face, polygon));
            if (winding == 0) continue;
            List<List<Vertex>> next = new ArrayList<>();
            for (List<Vertex> part : remaining) {
                if (Math.abs(projectedArea(key.face, intersection(key.face, part, polygon))) <= EPS * EPS) {
                    next.add(part);
                    continue;
                }
                changed = true;
                List<Vertex> inside = part;
                for (int edge = 0; edge < polygon.size() && !inside.isEmpty(); edge++) {
                    Vertex a = polygon.get(edge), b = polygon.get((edge + 1) % polygon.size());
                    if (projectedLength(key.face, a, b) < EPS) continue;
                    List<Vertex> outside = deduplicate(clipDistance(inside,
                            p -> -winding * projectedDistance(key.face, a, b, p)));
                    if (outside.size() >= 3 && Math.abs(projectedArea(key.face, outside)) > EPS * EPS)
                        next.add(outside);
                    inside = deduplicate(clipDistance(inside,
                            p -> winding * projectedDistance(key.face, a, b, p)));
                }
            }
            remaining = next;
            if (remaining.isEmpty()) return List.of();
        }
        if (!changed) return List.of(key.target);
        List<SynapheiaSlopeConnections.Surface> result = new ArrayList<>(remaining.size());
        for (List<Vertex> part : remaining) {
            Point[] points = new Point[part.size()];
            for (int i = 0; i < points.length; i++) {
                Vertex p = part.get(i);
                points[i] = new Point(p.x, p.y, p.z);
            }
            result.add(new SynapheiaSlopeConnections.Surface(key.face, points));
        }
        return List.copyOf(result);
    }

    static boolean samePlane(Direction face, SynapheiaSlopeConnections.Surface target, PlacedSurface neighbour) {
        if (target.points.length < 3 || neighbour.surface.points.length < 3) return false;
        float plane = normalCoordinate(face, target.points[0]);
        for (Point point : target.points)
            if (Math.abs(normalCoordinate(face, point) - plane) > EPS) return false;
        for (Point point : neighbour.surface.points)
            if (Math.abs(normalCoordinate(face, shift(point, neighbour)) - plane) > EPS) return false;
        return true;
    }

    private static float normalCoordinate(Direction face, Point p) {
        return switch (face.getAxis()) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); };
    }

    private static List<Vertex> shiftedOutline(PlacedSurface placed) {
        List<Vertex> result = new ArrayList<>(placed.surface.points.length);
        for (Point p : placed.surface.points) result.add(point(shift(p, placed), 0, 0));
        return result;
    }

    private static float projectedT(Direction face, Vertex p) {
        return face.getAxis() == Direction.Axis.Y ? p.z : p.y;
    }

    private static float projectedArea(Direction face, List<Vertex> points) {
        float sum = 0;
        for (int i = 0; i < points.size(); i++) {
            Vertex a = points.get(i), b = points.get((i + 1) % points.size());
            sum += s(face, a) * projectedT(face, b) - s(face, b) * projectedT(face, a);
        }
        return sum * .5F;
    }

    private static float projectedTurn(Direction face, Vertex a, Vertex b, Vertex p) {
        return (s(face, b) - s(face, a)) * (projectedT(face, p) - projectedT(face, a))
                - (projectedT(face, b) - projectedT(face, a)) * (s(face, p) - s(face, a));
    }

    private static float projectedLength(Direction face, Vertex a, Vertex b) {
        return (float) Math.hypot(s(face, b) - s(face, a), projectedT(face, b) - projectedT(face, a));
    }

    private static float projectedDistance(Direction face, Vertex a, Vertex b, Vertex p) {
        return projectedTurn(face, a, b, p) / projectedLength(face, a, b);
    }

    private static List<Vertex> intersection(Direction face, List<Vertex> source, List<Vertex> boundary) {
        float winding = Math.signum(projectedArea(face, boundary));
        if (winding == 0) return List.of();
        for (int i = 0; i < boundary.size() && !source.isEmpty(); i++) {
            Vertex a = boundary.get(i), b = boundary.get((i + 1) % boundary.size());
            if (projectedLength(face, a, b) < EPS) continue;
            source = clipDistance(source, p -> winding * projectedDistance(face, a, b, p));
        }
        return deduplicate(source);
    }

    /** A partial level contact or an inset diagonal reaching the cube needs the physical outline. */
    static boolean affects(Direction face,SynapheiaSlopeConnections.Surface target,
                           PlacedSurface neighbour) {
        var points=borderPoints(face,neighbour.surface);
        float centreS=0,centreY=0;
        for(var p:points) { centreS+=s(face,p)+horizontalShift(face,neighbour); centreY+=p.y()+neighbour.y; }
        centreS/=points.length;centreY/=points.length;
        for(int index=0;index<points.length;index++) {
            Point a=shift(points[index],neighbour),b=shift(points[(index+1)%points.length],neighbour);
            float ds=s(face,b)-s(face,a),dy=b.y()-a.y();
            // A steep upper ledge covers half the cube edge even when its diagonal
            // slopes away from the cube. A tip alone must leave the whole border.
            if (neighbour.x == 0 && neighbour.z == 0 && Math.abs(neighbour.y) == 1
                    && Math.abs(dy) < EPS && Math.abs(ds) > MIN_JOIN_EDGE && Math.abs(ds) < 1 - EPS
                    && Math.abs(a.y() - (neighbour.y > 0 ? 1 : 0)) < EPS) return true;
            if(Math.abs(ds)<EPS || Math.abs(dy)<EPS) continue;
            float length=(float)Math.sqrt(ds*ds+dy*dy),ns=-dy/length,ny=ds/length;
            if(ns*(centreS-s(face,a))+ny*(centreY-a.y())<0) { ns=-ns;ny=-ny; }
            var band=clip(face,List.of(point(a,0,0),point(b,1,0),inset(face,b,ns,ny,1),inset(face,a,ns,ny,0)),outline(target));
            if(Math.abs(area(face,band))>EPS*EPS) return true;
        }
        return false;
    }

    private static List<List<Vertex>> buildComposition(CompositionKey key) {
        if (key.face.getAxis() == Direction.Axis.Y) {
            // Rotate the horizontal plane into the same 2D basis used by the
            // side solver. Invert that rotation on the resulting vertices.
            Direction rotatedFace = key.face == Direction.UP ? Direction.NORTH : Direction.SOUTH;
            var neighbours = key.neighbours.stream().map(p -> new PlacedSurface(
                    vertical(p.surface, rotatedFace), p.x, p.z, -p.y)).toList();
            var joins = key.joinedEdges.stream().map(e -> new Edge(vertical(e.a()), vertical(e.b()))).toList();
            return buildComposition(new CompositionKey(rotatedFace, vertical(key.target, rotatedFace), neighbours, joins))
                    .stream().map(quad -> quad.stream().map(v -> new Vertex(v.x, -v.z, v.y, v.u, v.v)).toList())
                    .toList();
        }
        List<Segment> boundary = new ArrayList<>();
        List<Point[]> outlines = uniqueOutlines(key);
        int[] components = connectedComponents(key.face, outlines);
        for (int owner = 0; owner < outlines.size(); owner++) {
            var points = outlines.get(owner);
            float centreS=0,centreY=0;
            for(var p:points) { centreS+=s(key.face,p); centreY+=p.y(); }
            centreS/=points.length; centreY/=points.length;
            for(int index=0;index<points.length;index++) {
                Point a=points[index],b=points[(index+1)%points.length];
                float ds=s(key.face,b)-s(key.face,a),dy=b.y()-a.y();
                float length=(float)Math.sqrt(ds*ds+dy*dy);
                if(length<EPS) continue;
                float ns=-dy/length,ny=ds/length;
                if(ns*(centreS-s(key.face,a))+ny*(centreY-a.y())<0) { ns=-ns; ny=-ny; }
                List<float[]> uncovered=new ArrayList<>(); uncovered.add(new float[]{0,1});
                for(int other=0;other<outlines.size() && !uncovered.isEmpty();other++) {
                    if(other==owner) continue;
                    Coverage coverage = coveredInterval(key.face, a, b, ns, ny, outlines.get(other));
                    if(coverage == null) continue;
                    // Same-side coincident boundary belongs to one deterministic
                    // polygon. Opposite sides and strict interior are union seams.
                    if(!coverage.sameSide || other<owner)
                        uncovered=subtract(uncovered,coverage.lo,coverage.hi);
                }
                for (Edge joined : key.joinedEdges) {
                    if (uncovered.isEmpty()) break;
                    uncovered = subtractJoin(uncovered, a, b, joined);
                }
                for(var interval:uncovered) if(interval[1]-interval[0]>EPS)
                    boundary.add(new Segment(interpolate(a,b,interval[0]),interpolate(a,b,interval[1]),ns,ny,components[owner]));
            }
        }
        List<List<Vertex>> result=new ArrayList<>();
        List<Vertex> target=outline(key.target);
        for(var edge:boundary) {
            float ds=s(key.face,edge.b)-s(key.face,edge.a),dy=edge.b.y()-edge.a.y();
            float length=(float)Math.sqrt(ds*ds+dy*dy),extension=RIBBON_WIDTH*4;
            Point a=move(key.face,edge.a,-ds/length*extension,-dy/length*extension);
            Point b=move(key.face,edge.b,ds/length*extension,dy/length*extension);
            List<Vertex> ribbon=List.of(point(a,0,0),point(b,1,0),
                    inset(key.face,b,edge.ns,edge.ny,1),inset(key.face,a,edge.ns,edge.ny,0));
            for(int end=0;end<2;end++) {
                Point corner=end==0?edge.a:edge.b;
                float intoS=(end==0?ds:-ds)/length,intoY=(end==0?dy:-dy)/length;
                boolean mitred=false;
                for(var adjacent:boundary) {
                    if(adjacent==edge || adjacent.component!=edge.component
                            || !(adjacent.a.near(corner)||adjacent.b.near(corner))) continue;
                    float convex=adjacent.ns*intoS+adjacent.ny*intoY;
                    if(Math.abs(convex)<EPS) continue; // Straight continuation owns its own half.
                    float sign=convex>0?1:-1;
                    ribbon=clipDistance(ribbon,v -> sign*(distance(key.face,adjacent,v)-distance(key.face,edge,v)));
                    mitred=true;
                }
                if(!mitred) ribbon=clipDistance(ribbon,v ->
                        (s(key.face,v)-s(key.face,corner))*intoS+(v.y-corner.y())*intoY);
            }
            ribbon=deduplicate(clip(key.face,ribbon,target));
            if(ribbon.size()<3 || Math.abs(area(key.face,ribbon))<EPS*EPS) continue;
            float winding=(key.face.getAxis()==Direction.Axis.X?-1:1)
                    *(key.face.getDirection()==Direction.AxisDirection.POSITIVE?1:-1);
            if(area(key.face,ribbon)*winding<0) { var reverse=new ArrayList<>(ribbon); java.util.Collections.reverse(reverse); ribbon=reverse; }
            result.addAll(primitives(ribbon));
        }
        return List.copyOf(result);
    }

    private static Point vertical(Point p) {
        return new Point(p.x(), p.z(), -p.y());
    }

    private static SynapheiaSlopeConnections.Surface vertical(SynapheiaSlopeConnections.Surface face,
                                                               Direction rotatedFace) {
        var points = new Point[face.points.length];
        for (int i = 0; i < points.length; i++) points[i] = vertical(face.points[i]);
        return new SynapheiaSlopeConnections.Surface(rotatedFace, points);
    }

    private static List<float[]> subtractJoin(List<float[]> intervals, Point a, Point b, Edge joined) {
        Point along = b.minus(a);
        float length = along.dot(along);
        Point start = joined.a().minus(a), end = joined.b().minus(a);
        Point startCross = along.cross(start), endCross = along.cross(end);
        if (startCross.dot(startCross) > EPS * EPS * length || endCross.dot(endCross) > EPS * EPS * length)
            return intervals;
        float t = start.dot(along) / length, u = end.dot(along) / length;
        return subtract(intervals, Math.min(t, u), Math.max(t, u));
    }

    /** Point-touching islands keep independent mitres, even inside one clip target. */
    private static int[] connectedComponents(Direction face, List<Point[]> outlines) {
        int[] components = new int[outlines.size()];
        SynapheiaSlopeConnections.Surface[] polygons = new SynapheiaSlopeConnections.Surface[outlines.size()];
        for (int i = 0; i < components.length; i++) {
            components[i] = i;
            polygons[i] = new SynapheiaSlopeConnections.Surface(face, outlines.get(i));
        }
        for (int i = 0; i < components.length; i++) for (int j = 0; j < i; j++) {
            int first = component(components, i), second = component(components, j);
            if (first != second && touches(face, polygons[i], new PlacedSurface(polygons[j], 0, 0, 0)))
                components[first] = second;
        }
        for (int i = 0; i < components.length; i++) components[i] = component(components, i);
        return components;
    }

    private static int component(int[] components, int index) {
        while (components[index] != index) {
            components[index] = components[components[index]];
            index = components[index];
        }
        return index;
    }

    private static List<Point[]> uniqueOutlines(CompositionKey key) {
        List<Point[]> result = new ArrayList<>();
        for (PlacedSurface placed : key.neighbours) {
            if (!samePlane(key.face, key.target, placed)) continue;
            Point[] original = borderPoints(key.face, placed.surface);
            List<Point> points = new ArrayList<>(original.length);
            for (Point point : original) {
                Point moved = shift(point, placed);
                if (points.isEmpty() || !samePoint(points.get(points.size() - 1), moved)) points.add(moved);
            }
            if (points.size() > 1 && samePoint(points.get(0), points.get(points.size() - 1)))
                points.remove(points.size() - 1);
            if (points.size() < 3) continue;
            Point[] polygon = points.toArray(Point[]::new);
            if (Math.abs(outlineArea(key.face, polygon)) <= EPS * EPS) continue;
            boolean duplicate = false;
            for (Point[] other : result) if (samePolygon(polygon, other)) { duplicate = true; break; }
            if (!duplicate) result.add(polygon);
        }
        return result;
    }

    private static boolean samePoint(Point a, Point b) {
        return Math.abs(a.x() - b.x()) < EPS && Math.abs(a.y() - b.y()) < EPS
                && Math.abs(a.z() - b.z()) < EPS;
    }

    private static boolean samePolygon(Point[] a, Point[] b) {
        if (a.length != b.length) return false;
        for (int start = 0; start < b.length; start++) {
            if (!samePoint(a[0], b[start])) continue;
            for (int sign : new int[]{1, -1}) {
                boolean same = true;
                for (int i = 1; i < a.length; i++)
                    if (!samePoint(a[i], b[(start + sign * i + b.length) % b.length])) { same = false; break; }
                if (same) return true;
            }
        }
        return false;
    }

    private static float outlineArea(Direction face, Point[] points) {
        float sum = 0;
        for (int i = 0; i < points.length; i++) {
            Point a = points[i], b = points[(i + 1) % points.length];
            sum += s(face, a) * b.y() - s(face, b) * a.y();
        }
        return sum * .5F;
    }

    /** Interval of this edge covered by a convex union contributor. */
    private static Coverage coveredInterval(Direction face, Point a, Point b, float inwardS,
                                             float inwardY, Point[] polygon) {
        float winding = Math.signum(outlineArea(face, polygon));
        if (winding == 0) return null;
        float lo = 0, hi = 1;
        boolean sameSide = false;
        for (int i = 0; i < polygon.length; i++) {
            Point c = polygon[i], d = polygon[(i + 1) % polygon.length];
            float ds = s(face, d) - s(face, c), dy = d.y() - c.y();
            float length = (float) Math.hypot(ds, dy);
            if (length < EPS) continue;
            float first = winding * (ds * (a.y() - c.y()) - dy * (s(face, a) - s(face, c))) / length;
            float second = winding * (ds * (b.y() - c.y()) - dy * (s(face, b) - s(face, c))) / length;
            if (Math.abs(first) < EPS) first = 0;
            if (Math.abs(second) < EPS) second = 0;
            if (first < 0 && second < 0) return null;
            if (first < 0) lo = Math.max(lo, first / (first - second));
            if (second < 0) hi = Math.min(hi, first / (first - second));
            if (hi - lo <= EPS) return null;
            if (first == 0 && second == 0) {
                // The outward side of the owner edge lies outside this polygon
                // too: both polygons own the same outside boundary, not a seam.
                float outwardDerivative = winding * (dy * inwardS - ds * inwardY) / length;
                if (outwardDerivative < -EPS) sameSide = true;
            }
        }
        return new Coverage(lo, hi, sameSide);
    }

    private record Coverage(float lo, float hi, boolean sameSide) { }
    private record VisibilityKey(Direction face, SynapheiaSlopeConnections.Surface target,
                                 List<PlacedSurface> covers) { }

    /** Composition plans already have stable identities; do not hash all their quads per source. */
    private static final class SourceClipKey {
        private final Direction face;
        private final List<List<Vertex>> composed;
        private final List<Point> source;
        private final int hash;
        private SourceClipKey(Direction face, List<List<Vertex>> composed, List<Point> source) {
            this.face = face; this.composed = composed; this.source = source;
            this.hash = 31 * (31 * face.hashCode() + System.identityHashCode(composed)) + source.hashCode();
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            return other instanceof SourceClipKey key && face == key.face && composed == key.composed
                    && source.equals(key.source);
        }
    }

    /** The native ramp keeps a 0.001-high end for non-degenerate POM bounds. That
     * safety edge is not a separate architectural corner at the visible Trim inset. */
    private static Point[] borderPoints(Direction face,SynapheiaSlopeConnections.Surface surface) {
        Point[] original=surface.points;
        List<Point> cleaned=null;
        for(int index=0;index<original.length;index++) {
            Point a=original[index],b=original[(index+1)%original.length];
            float ds=s(face,b)-s(face,a),dy=b.y()-a.y();
            if(ds*ds+dy*dy>MIN_JOIN_EDGE*MIN_JOIN_EDGE || (!axisAligned(face,a,b))) continue;
            if(cleaned==null) cleaned=new ArrayList<>(List.of(original));
        }
        if(cleaned==null) return original;
        boolean changed;
        do {
            changed=false;
            for(int index=0;index<cleaned.size() && cleaned.size()>3;index++) {
                int nextIndex=(index+1)%cleaned.size();
                Point a=cleaned.get(index),b=cleaned.get(nextIndex);
                float ds=s(face,b)-s(face,a),dy=b.y()-a.y();
                if(ds*ds+dy*dy>MIN_JOIN_EDGE*MIN_JOIN_EDGE || !axisAligned(face,a,b)) continue;
                Point previous=cleaned.get((index+cleaned.size()-1)%cleaned.size());
                Point next=cleaned.get((index+2)%cleaned.size());
                boolean previousAxis=axisAligned(face,previous,a),nextAxis=axisAligned(face,b,next);
                if(previousAxis==nextAxis) continue;
                // Preserve the endpoint on the real horizontal/vertical boundary;
                // the diagonal mitres to that boundary instead of the subpixel step.
                cleaned.remove(previousAxis?nextIndex:index);
                changed=true;break;
            }
        } while(changed);
        return cleaned.toArray(Point[]::new);
    }

    private static boolean axisAligned(Direction face,Point a,Point b) {
        return Math.abs(s(face,a)-s(face,b))<EPS || Math.abs(a.y()-b.y())<EPS;
    }

    private static List<float[]> subtract(List<float[]> source,float lo,float hi) {
        List<float[]> result=new ArrayList<>();
        for(var interval:source) {
            if(hi<=interval[0]+EPS || lo>=interval[1]-EPS) { result.add(interval); continue; }
            if(lo>interval[0]+EPS) result.add(new float[]{interval[0],Math.min(lo,interval[1])});
            if(hi<interval[1]-EPS) result.add(new float[]{Math.max(hi,interval[0]),interval[1]});
        }
        return result;
    }

    private static List<Vertex> clipDistance(List<Vertex> source, java.util.function.ToDoubleFunction<Vertex> distance) {
        if(source.isEmpty()) return source;
        List<Vertex> result=new ArrayList<>();
        Vertex previous=source.get(source.size()-1); float pd=(float)distance.applyAsDouble(previous);
        for(var current:source) {
            float cd=(float)distance.applyAsDouble(current);
            if((pd>=-EPS)!=(cd>=-EPS)) result.add(previous.lerp(current,Math.max(0,Math.min(1,pd/(pd-cd)))));
            if(cd>=-EPS) result.add(current);
            previous=current;pd=cd;
        }
        return result;
    }

    private static float distance(Direction face,Segment edge,Vertex v) {
        return edge.ns*(s(face,v)-s(face,edge.a))+edge.ny*(v.y-edge.a.y());
    }
    private static float horizontalShift(Direction face,PlacedSurface p) { return face.getAxis()==Direction.Axis.X?p.z:p.x; }
    private static Point shift(Point p,PlacedSurface placed) { return p.shifted(placed.x,placed.y,placed.z); }
    private static Point interpolate(Point a,Point b,float t) { return new Point(a.x()+(b.x()-a.x())*t,a.y()+(b.y()-a.y())*t,a.z()+(b.z()-a.z())*t); }
    private static Point move(Direction face,Point p,float ds,float dy) { return new Point(p.x()+(face.getAxis()==Direction.Axis.Z?ds:0),p.y()+dy,p.z()+(face.getAxis()==Direction.Axis.X?ds:0)); }
    private record Segment(Point a,Point b,float ns,float ny,int component) { }
    private record CompositionKey(Direction face, SynapheiaSlopeConnections.Surface target,
                                  List<PlacedSurface> neighbours, List<Edge> joinedEdges) { }

    static void emit(QuadEmitter emitter, List<List<Vertex>> fragments,
                     List<SpiralStairCtmGeometry.Vertex> source, Direction face, boolean legacyInlay,
                     Direction cullFace, Direction nominalFace, int tag,
                     RenderMaterial material, Sprite sprite,int substrateRecord) {
        var lighting = source.get(0);
        // The source composite can already be 1/1024 above the stone. Keep this narrow
        // transparent ribbon just above it without replacing its world-phased interior.
        float offset = legacyInlay ? 2.0F / 1024.0F : 0.0F;
        for (var primitive : fragments) {
            emitter.material(material);
            emitter.cullFace(cullFace);
            emitter.nominalFace(nominalFace);
            emitter.colorIndex(-1);
            emitter.tag(tag);
            for (int index = 0; index < 4; index++) {
                var vertex = primitive.get(index);
                emitter.pos(index, vertex.x + face.getOffsetX() * offset,
                        vertex.y + face.getOffsetY() * offset, vertex.z + face.getOffsetZ() * offset);
                emitter.uv(index, vertex.u, vertex.v);
                emitter.color(index, -1);
                emitter.lightmap(index, lighting.lightmap());
                if (lighting.hasNormal()) emitter.normal(index, lighting.normalX(), lighting.normalY(), lighting.normalZ());
            }
            emitter.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);
            InlaySubstrateTransport.emitRibbon(emitter,substrateRecord);
        }
    }

    /** Uses at most the already cached block immediately across the face's grid plane. */
    static int exposedEdges(Direction face, SynapheiaSlopeConnections.Surface surface,
                            SynapheiaSlopeConnections.Lookup lookup) {
        if (!surface.onBoundary(face) || surface.points.length > 30) return 0;
        int result = 0;
        for (int index = 0; index < surface.points.length; index++) {
            var a = surface.points[index];
            var b = surface.points[(index + 1) % surface.points.length];
            // A horizontal/vertical CTM edge is already drawn by the existing 47-tile path.
            if (Math.abs(s(face, a) - s(face, b)) < EPS || Math.abs(a.y() - b.y()) < EPS) continue;
            var edge = new SynapheiaSlopeConnections.Edge(a, b);
            if (!lookup.connects(face.getOffsetX(), face.getOffsetY(), face.getOffsetZ(), edge))
                result |= 1 << index;
        }
        return result;
    }

    /** The merged physical face gets one ribbon; its internal source strips add no borders. */
    static List<List<Vertex>> fragments(Direction face, SynapheiaSlopeConnections.Surface whole,
                                        int exposedEdges) {
        if (exposedEdges == 0) return List.of();
        var key = new FragmentKey(whole, face, exposedEdges);
        return FRAGMENTS.computeIfAbsent(key, SynapheiaDiagonalTrim::build);
    }

    private static List<List<Vertex>> build(FragmentKey key) {
        Direction face = key.face;
        List<Vertex> source = outline(key.surface);
        if (source.size() < 3) return List.of();
        float centreS = 0, centreT = 0;
        for (var point : key.surface.points) { centreS += s(face, point); centreT += point.y(); }
        centreS /= key.surface.points.length;
        centreT /= key.surface.points.length;
        List<List<Vertex>> result = new ArrayList<>();
        for (int index = 0; index < key.surface.points.length; index++) {
            if ((key.edges & (1 << index)) == 0) continue;
            var a = key.surface.points[index];
            var b = key.surface.points[(index + 1) % key.surface.points.length];
            float ds = s(face, b) - s(face, a), dt = b.y() - a.y();
            float length = (float) Math.sqrt(ds * ds + dt * dt);
            if (length < EPS) continue;
            float inwardS = -dt / length, inwardT = ds / length;
            if (inwardS * (centreS - s(face, a)) + inwardT * (centreT - a.y()) < 0) {
                inwardS = -inwardS; inwardT = -inwardT;
            }
            // Trim is uniform along the straight edge. Its normal maps follow this UV basis,
            // while the existing interior continues to use its original world projection.
            List<Vertex> ribbon = List.of(point(a, 0, 0), point(b, 1, 0),
                    inset(face, b, inwardS, inwardT, 1), inset(face, a, inwardS, inwardT, 0));
            ribbon = clip(face, ribbon, source);
            ribbon = deduplicate(ribbon);
            if (ribbon.size() < 3 || Math.abs(area(face, ribbon)) < EPS * EPS) continue;
            // A hull is sorted in the same 2-D order for both sides. Restore the actual
            // outward 3-D winding, including X-axis faces and upside-down ramps.
            float outwardWinding = (face.getAxis() == Direction.Axis.X ? -1 : 1)
                    * (face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1);
            if (area(face, ribbon) * outwardWinding < 0) {
                List<Vertex> reversed = new ArrayList<>(ribbon);
                java.util.Collections.reverse(reversed);
                ribbon = reversed;
            }
            result.addAll(primitives(ribbon));
        }
        return List.copyOf(result);
    }

    private static List<Vertex> outline(SynapheiaSlopeConnections.Surface surface) {
        List<Vertex> result = new ArrayList<>(surface.points.length);
        for (var point : surface.points) result.add(point(point, 0, 0));
        return result;
    }

    private static List<List<Vertex>> primitives(List<Vertex> polygon) {
        polygon = alignedRibbonU(polygon);
        List<SpiralStairCtmGeometry.CellVertex> projected = new ArrayList<>(polygon.size());
        for (var vertex : polygon) projected.add(new SpiralStairCtmGeometry.CellVertex(
                new SpiralStairCtmGeometry.Vertex(vertex.x, vertex.y, vertex.z, -1, 0, false, 0, 0, 0), vertex.u, vertex.v));
        List<List<Vertex>> result = new ArrayList<>();
        for (var primitive : ArchRepeatCtmRenderer.pomSafePrimitives(projected)) {
            List<Vertex> quad = new ArrayList<>(4);
            boolean triangle = primitive.size() == 3;
            int row = ribbonRowStart(primitive);
            var a = primitive.get(row);
            var b = primitive.get((row + 1) % primitive.size());
            var c = primitive.get((row + 2) % primitive.size());
            var d = triangle ? c : primitive.get((row + 3) % 4);
            // The splitter uses a full U tile even for a tiny clipped fragment. That
            // inflates both the mask footprint and the albedo/normal/specular mip.
            // Tile 14 is uniform along U. Limit its span to the physical altitude
            // across the longer equal-U side, covering either triangle diagonal.
            float side2 = Math.max(lengthSquared(a, d), lengthSquared(b, c));
            float span = side2 > 0 ? Math.abs(c.localT() - b.localT())
                    * (float) Math.sqrt(lengthSquared(a, b) / side2) : 0;
            float half = .5F * Math.min(1, span);
            float mid = (a.localS() + b.localS()) * .5F;
            // Indium sends 0-1-2-3 or 1-2-3-0 to Iris, which forms its tangent
            // from the first three positions. Put the duplicated apex at BOTH
            // ends so that neither order starts with a collapsed triangle.
            int start = triangle ? (row + 2) % 3 : 0;
            for (int index = 0; index < primitive.size(); index++) {
                var cell = primitive.get((start + index) % primitive.size());
                var vertex = cell.vertex();
                float u = cell.localS() < mid ? .5F - half : .5F + half;
                quad.add(new Vertex(vertex.x(), vertex.y(), vertex.z(), u, cell.localT()));
            }
            if (triangle) {
                Vertex apex = quad.get(0);
                quad.add(new Vertex(apex.x, apex.y, apex.z, 1 - apex.u, apex.v));
            }
            result.add(List.copyOf(quad));
        }
        return List.copyOf(result);
    }

    private static float lengthSquared(SpiralStairCtmGeometry.CellVertex a, SpiralStairCtmGeometry.CellVertex b) {
        float x = b.vertex().x() - a.vertex().x();
        float y = b.vertex().y() - a.vertex().y();
        float z = b.vertex().z() - a.vertex().z();
        return x * x + y * y + z * z;
    }

    /** Find two adjacent vertices on the same V row of the POM rectangle or triangle. */
    private static int ribbonRowStart(List<SpiralStairCtmGeometry.CellVertex> primitive) {
        float a = primitive.get(0).localT();
        float b = primitive.get(1).localT();
        float c = primitive.get(2).localT();
        float ab = Math.abs(a - b), bc = Math.abs(b - c), ca = Math.abs(c - a);
        if (primitive.size() == 4) return ab <= bc ? 0 : 1;
        if (ab <= bc && ab <= ca) return 0;
        return bc <= ca ? 1 : 2;
    }

    /**
     * A clipped leaning triangle can have an apex U outside every other V row,
     * forcing the generic POM splitter to subdivide indefinitely. Tile 14 is
     * constant along U in all native albedo/normal/specular rows. Shear that
     * uniform coordinate so the centers of the end rows align, then normalize U.
     * Convexity gives every row a common U, so a finite set of POM bands suffices.
     * Positions and V (the actual Trim inset) stay exact. At constant V the U
     * tangent and its handedness are unchanged, including normal-map orientation.
     */
    private static List<Vertex> alignedRibbonU(List<Vertex> polygon) {
        if (polygon.size() < 3) return polygon;
        float minV = Float.POSITIVE_INFINITY, maxV = Float.NEGATIVE_INFINITY;
        for (Vertex p : polygon) { minV = Math.min(minV, p.v); maxV = Math.max(maxV, p.v); }
        double spanV = (double) maxV - minV;
        if (spanV <= EPS) return polygon;
        float lowMin = Float.POSITIVE_INFINITY, lowMax = Float.NEGATIVE_INFINITY;
        float highMin = Float.POSITIVE_INFINITY, highMax = Float.NEGATIVE_INFINITY;
        for (Vertex p : polygon) {
            if (p.v == minV) { lowMin = Math.min(lowMin, p.u); lowMax = Math.max(lowMax, p.u); }
            if (p.v == maxV) { highMin = Math.min(highMin, p.u); highMax = Math.max(highMax, p.u); }
        }
        double shear = ((double) highMin + highMax - lowMin - lowMax) * .5D / spanV;
        double minU = Double.POSITIVE_INFINITY, maxU = Double.NEGATIVE_INFINITY;
        for (Vertex p : polygon) {
            double u = p.u - shear * (p.v - (double) minV);
            minU = Math.min(minU, u); maxU = Math.max(maxU, u);
        }
        double spanU = maxU - minU;
        if (spanU <= 0) return polygon;
        List<Vertex> result = new ArrayList<>(polygon.size());
        for (Vertex p : polygon) {
            float u = (float) ((p.u - shear * (p.v - (double) minV) - minU) / spanU);
            result.add(new Vertex(p.x, p.y, p.z, Math.max(0, Math.min(1, u)), p.v));
        }
        return result;
    }

    private static List<Vertex> clip(Direction face, List<Vertex> polygon, List<Vertex> boundary) {
        float winding = Math.signum(area(face, boundary));
        if (winding == 0) return List.of();
        for (int edge = 0; edge < boundary.size() && !polygon.isEmpty(); edge++) {
            Vertex a = boundary.get(edge), b = boundary.get((edge + 1) % boundary.size());
            List<Vertex> output = new ArrayList<>();
            Vertex previous = polygon.get(polygon.size() - 1);
            float previousDistance = turn(face, a, b, previous) * winding;
            for (Vertex current : polygon) {
                float distance = turn(face, a, b, current) * winding;
                if ((distance >= -EPS) != (previousDistance >= -EPS)) {
                    float amount = previousDistance / (previousDistance - distance);
                    output.add(previous.lerp(current, Math.max(0, Math.min(1, amount))));
                }
                if (distance >= -EPS) output.add(current);
                previous = current; previousDistance = distance;
            }
            polygon = output;
        }
        return polygon;
    }

    private static List<Vertex> deduplicate(List<Vertex> vertices) {
        List<Vertex> result = new ArrayList<>();
        for (var vertex : vertices) if (result.isEmpty() || !result.get(result.size() - 1).near(vertex)) result.add(vertex);
        if (result.size() > 1 && result.get(0).near(result.get(result.size() - 1))) result.remove(result.size() - 1);
        return result;
    }

    private static float area(Direction face, List<Vertex> vertices) {
        float area = 0;
        for (int index = 0; index < vertices.size(); index++) {
            Vertex a = vertices.get(index), b = vertices.get((index + 1) % vertices.size());
            area += s(face, a) * b.y - s(face, b) * a.y;
        }
        return area * .5F;
    }

    private static float turn(Direction face, Vertex a, Vertex b, Vertex c) {
        return (s(face, b) - s(face, a)) * (c.y - a.y) - (b.y - a.y) * (s(face, c) - s(face, a));
    }

    private static float s(Direction face, SynapheiaSlopeConnections.Point point) {
        return face.getAxis() == Direction.Axis.X ? point.z() : point.x();
    }
    private static float s(Direction face, Vertex point) { return face.getAxis() == Direction.Axis.X ? point.z : point.x; }
    private static Vertex point(SynapheiaSlopeConnections.Point p, float u, float v) {
        return new Vertex(p.x(), p.y(), p.z(), u, v);
    }
    private static Vertex inset(Direction face, SynapheiaSlopeConnections.Point p, float ds, float dt, float u) {
        return new Vertex(p.x() + (face.getAxis() == Direction.Axis.Z ? ds * RIBBON_WIDTH : 0),
                p.y() + dt * RIBBON_WIDTH,
                p.z() + (face.getAxis() == Direction.Axis.X ? ds * RIBBON_WIDTH : 0), u, RIBBON_WIDTH);
    }

    record Vertex(float x, float y, float z, float u, float v) {
        private Vertex lerp(Vertex other, float t) {
            return new Vertex(x + (other.x - x) * t, y + (other.y - y) * t,
                    z + (other.z - z) * t, u + (other.u - u) * t, v + (other.v - v) * t);
        }
        private boolean near(Vertex other) {
            return Math.abs(x - other.x) < EPS && Math.abs(y - other.y) < EPS && Math.abs(z - other.z) < EPS;
        }
    }

    private record FragmentKey(SynapheiaSlopeConnections.Surface surface, Direction face, int edges) { }
}
