package com.oliver.erydon.client.model;

import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.Direction;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Edge;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Physical partial-face geometry; veneers never include the raycast-only targeting post. */
final class SynapheiaMultifaceConnections {
    private static final float EPS = 0.0001F;
    private static final AtomicReferenceArray<Geometry> GEOMETRY = new AtomicReferenceArray<>(8 * 64);
    // Material and water state do not change these three authored stair profiles.
    private static final AtomicReferenceArray<Geometry> STAIR_GEOMETRY = new AtomicReferenceArray<>(40 + 20 + 20);

    private SynapheiaMultifaceConnections() { }

    static boolean supports(BlockState state) {
        return state.getBlock() instanceof LayerMultifaceBlock || supportsInlayStair(state);
    }

    static boolean supportsTrimStair(BlockState state) {
        return supportsInlayStair(state) && Registries.BLOCK.getId(state.getBlock()).getPath().contains("_trim_");
    }

    static boolean supportsInlayStair(BlockState state) {
        if (!(state.getBlock() instanceof StairsBlock)) return false;
        var id = Registries.BLOCK.getId(state.getBlock());
        String path = id.getPath();
        return "erydon".equals(id.getNamespace())
                && (path.contains("_trim_") || path.contains("_guilloche_")
                || path.contains("_quatrefoil_") || path.contains("_rosette_"))
                && (path.endsWith("_stairs") || path.endsWith("_stairs_shallow_bottom")
                || path.endsWith("_stairs_shallow_top"));
    }

    /** Internal step faces below the half-block cutoff stay bare, including their PBR channels. */
    static boolean isInternalInlayRiser(BlockState state, Direction face, List<Vertex> vertices) {
        if (face == null || face.getAxis() == Direction.Axis.Y || !supportsInlayStair(state) || vertices.size() < 3)
            return false;
        float plane = coordinate(vertices.get(0), face.getAxis());
        // Authored shallow-corner safety caps can sit 0.001 pixels inside the
        // outer boundary; those are exterior walls, not the half-depth riser.
        if (Math.abs(plane) <= EPS || Math.abs(plane - 1) <= EPS) return false;
        float centerS = 0, centerT = 0;
        for (Vertex vertex : vertices) {
            if (Math.abs(coordinate(vertex, face.getAxis()) - plane) > .000001F) return false;
            centerS += s(face, vertex);
            centerT += t(face, vertex);
        }
        return !onPerimeterFace(state, face, plane, centerS / vertices.size(), centerT / vertices.size());
    }

    static boolean isInternalInlayRiser(BlockState state, Direction face, QuadView quad) {
        if (face == null || face.getAxis() == Direction.Axis.Y || !supportsInlayStair(state)) return false;
        float plane = face.getAxis() == Direction.Axis.X ? quad.x(0) : quad.z(0);
        if (Math.abs(plane) <= EPS || Math.abs(plane - 1) <= EPS) return false;
        float centerS = 0, centerT = 0;
        for (int vertex = 0; vertex < 4; vertex++) {
            float value = face.getAxis() == Direction.Axis.X ? quad.x(vertex) : quad.z(vertex);
            if (Math.abs(value - plane) > .000001F) return false;
            centerS += face.getAxis() == Direction.Axis.X ? quad.z(vertex) : quad.x(vertex);
            centerT += quad.y(vertex);
        }
        return !onPerimeterFace(state, face, plane, centerS / 4, centerT / 4);
    }

    private static boolean onPerimeterFace(BlockState state, Direction face, float plane, float s, float t) {
        for (Surface surface : geometry(state).perimeterSurfaces) {
            if (surface.face == face && close(coordinate(surface.points[0], face.getAxis()), plane)
                    && bounds(face, surface).contains(s, t)) return true;
        }
        return false;
    }

    /** Measure both in-plane spans on the physical face, before the world-cell split. */
    static boolean hasPerimeterThickness(Surface surface) {
        if (surface.face == null || surface.points.length != 4 || surface.sloped()) return false;
        Bounds bounds = bounds(surface.face, surface);
        if (bounds.maxS - bounds.minS < .5F - EPS || bounds.maxT - bounds.minT < .5F - EPS) return false;
        int corners = 0;
        for (Point point : surface.points) {
            float s = s(surface.face, point), t = t(surface.face, point);
            int u = close(s, bounds.minS) ? 0 : close(s, bounds.maxS) ? 1 : -1;
            int v = close(t, bounds.minT) ? 0 : close(t, bounds.maxT) ? 2 : -1;
            if (u < 0 || v < 0) return false;
            corners |= 1 << (u | v);
        }
        return corners == 15;
    }

    static boolean hasUnitFaceSpans(Surface surface) {
        Bounds bounds = bounds(surface.face, surface);
        return close(bounds.maxS - bounds.minS, 1) && close(bounds.maxT - bounds.minT, 1);
    }

    static List<Surface> perimeterSurfaces(BlockState state) {
        return geometry(state).perimeterSurfaces;
    }

    static List<Surface> surfaces(BlockState state) {
        return supports(state) ? geometry(state).surfaces : List.of();
    }

    /** A folded underside has two physical triangles but one continuous X/Z texture cell. */
    static Surface completeUnderside(BlockState state, Direction face, Surface source) {
        if (face != Direction.DOWN || !source.sloped()
                || !(state.getBlock() instanceof ShallowStairsBottomBlock
                || state.getBlock() instanceof ShallowStairsTopBlock)) return source;
        return stairGeometry(state).undersideOutline;
    }

    /** Stable exterior patches confined to one world texture cell, shared across materials. */
    static List<Surface> cellSurfaces(BlockState state) {
        return supports(state) ? geometry(state).cellSurfaces : List.of();
    }

    /** A whole boundary plane can be authored as several coplanar cuboid faces. */
    static Surface fullBoundarySurface(BlockState state, Direction face) {
        return face != null && supports(state) ? geometry(state).fullBoundarySurfaces[face.ordinal()] : null;
    }

    static Surface trimCellSurface(BlockState state, Direction face, Surface source) {
        if (!supportsTrimStair(state) || !source.onBoundary(face)) return null;
        float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        for (Point p : source.points)
            if (Math.abs(coordinate(p, face.getAxis()) - plane) > .000001F) return null;
        for (Surface candidate : cellSurfaces(state)) {
            if (candidate.face != face
                    || Math.abs(coordinate(candidate.points[0], face.getAxis()) - plane) > .000001F) continue;
            float minS = Float.POSITIVE_INFINITY, maxS = Float.NEGATIVE_INFINITY;
            float minT = Float.POSITIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
            for (Point p : candidate.points) {
                minS = Math.min(minS, s(face, p)); maxS = Math.max(maxS, s(face, p));
                minT = Math.min(minT, t(face, p)); maxT = Math.max(maxT, t(face, p));
            }
            boolean contains = true;
            for (Point p : source.points) {
                contains &= s(face, p) >= minS - .000001F && s(face, p) <= maxS + .000001F
                        && t(face, p) >= minT - .000001F && t(face, p) <= maxT + .000001F;
            }
            if (contains && diagonalSide(candidate)) {
                for (Point p : source.points) {
                    if (SynapheiaTrimHinges.inside(face, candidate, new Edge(p, p)) == null) {
                        contains = false;
                        break;
                    }
                }
            }
            if (contains) return candidate;
        }
        return null;
    }

    /** Side walls of the stair are trapezoids, or triangles after clipping at the cell edge. */
    private static boolean diagonalSide(Surface surface) {
        if (surface.face.getAxis() == Direction.Axis.Y) return false;
        for (int i = 0; i < surface.points.length; i++) {
            Point a = surface.points[i], b = surface.points[(i + 1) % surface.points.length];
            if (!close(a.y(), b.y()) && !close(s(surface.face, a), s(surface.face, b))) return true;
        }
        return false;
    }

    static Surface containingFace(Direction face, Surface source, List<Surface> candidates) {
        for (Surface candidate : candidates) {
            if (candidate.face != face) continue;
            float plane = coordinate(candidate.points[0], face.getAxis());
            Bounds bounds = bounds(face, candidate);
            boolean contains = true;
            for (Point p : source.points) {
                if (!close(coordinate(p, face.getAxis()), plane) || !bounds.contains(s(face, p), t(face, p))) {
                    contains = false;
                    break;
                }
            }
            if (contains) return candidate;
        }
        return null;
    }

    private static Bounds bounds(Direction face, Surface surface) {
        float minS = Float.POSITIVE_INFINITY, maxS = Float.NEGATIVE_INFINITY;
        float minT = Float.POSITIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
        for (Point p : surface.points) {
            minS = Math.min(minS, s(face, p)); maxS = Math.max(maxS, s(face, p));
            minT = Math.min(minT, t(face, p)); maxT = Math.max(maxT, t(face, p));
        }
        return new Bounds(minS, maxS, minT, maxT);
    }

    /** Unlike an overlap test, every part of the queried border must have a neighbour. */
    static boolean coversEdge(Direction projection, Surface source, List<Surface> targets,
                              Edge edge, int dx, int dy, int dz, Set<Direction> allowedFaces) {
        List<Interval> coverage = new ArrayList<>();
        Point a = edge.a().shifted(-dx, -dy, -dz), b = edge.b().shifted(-dx, -dy, -dz);
        for (Surface target : targets) {
            if (!allowedFaces.contains(target.face)) continue;
            connectionIntervals(projection, source, target, edge, dx, dy, dz, a, b, coverage);
        }
        return complete(coverage);
    }

    /** Covering a whole edge requires real solid volume on its visible side. */
    static boolean occludesEdge(BlockState state, Edge edge, int dx, int dy, int dz, Direction face) {
        if (!supports(state)) return false;
        return complete(volumeIntervals(state, edge, dx, dy, dz, face));
    }

    /**
     * Null retains the existing renderer path. Only a supported partial-block interaction creates
     * fragments, and cuts retain the original world-cell coordinates and vertex attributes.
     * A shallow wall may be triangular or trapezoidal. Only cut it on a real partial join.
     */
    static List<List<Vertex>> fragments(SynapheiaNeighbourCache cache, BlockState state,
                                       Direction face, SynapheiaManifest.Rule rule, List<Vertex> source) {
        if (source.size() != 4 || face == null) return null;
        float minS = Float.POSITIVE_INFINITY, minT = Float.POSITIVE_INFINITY;
        float maxS = Float.NEGATIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
        float plane = coordinate(source.get(0), face.getAxis());
        for (Vertex vertex : source) {
            if (Math.abs(coordinate(vertex, face.getAxis()) - plane) > EPS) return null;
            minS = Math.min(minS, s(face, vertex)); maxS = Math.max(maxS, s(face, vertex));
            minT = Math.min(minT, t(face, vertex)); maxT = Math.max(maxT, t(face, vertex));
        }
        if (maxS - minS <= EPS || maxT - minT <= EPS) return null;
        int corners = 0;
        for (Vertex vertex : source) {
            float s = s(face, vertex), t = t(face, vertex);
            if ((!close(s, minS) && !close(s, maxS)) || (!close(t, minT) && !close(t, maxT))) break;
            corners |= 1 << ((close(s, maxS) ? 1 : 0) | (close(t, maxT) ? 2 : 0));
        }
        boolean diagonal = corners != 15;
        if (diagonal && (face.getAxis() == Direction.Axis.Y
                || !(state.getBlock() instanceof ShallowStairsBottomBlock
                || state.getBlock() instanceof ShallowStairsTopBlock))) return null;

        boolean own = supports(state), physical = own && !diagonal;
        Surface surface = null;
        TreeSet<Float> cutsS = null, cutsT = null;
        if (own && !diagonal) {
            surface = SynapheiaSlopeConnections.surface(source);
            cutsS = cuts(minS, maxS); cutsT = cuts(minT, maxT);
            for (Surface part : surfaces(state)) {
                if (part.face != face || !close(coordinate(part.points[0], face.getAxis()), plane)) continue;
                addSurfaceCuts(part, face, 0, 0, 0, cutsS, cutsT, minS, maxS, minT, maxT);
            }
        }
        var sourceId = Registries.BLOCK.getId(state.getBlock());
        // These are the same cardinal/seam cells used by ordinary axis-face CTM.
        // Diagonal cells cannot introduce a breakpoint inside an axis rectangle edge.
        for (int i = 0; i < 4; i++) {
            var offset = SynapheiaRepeatBakedModel.tangentOffset(face, i);
            float bound = offset.x() + offset.y() + offset.z() > 0 ? 1 : 0;
            boolean alongS = face.getAxis() == Direction.Axis.X ? offset.z() != 0 : offset.x() != 0;
            if (!close(bound, alongS ? (bound == 0 ? minS : maxS) : (bound == 0 ? minT : maxT))) continue;
            BlockState neighbour = cache.get(offset.x(), offset.y(), offset.z());
            if (!SynapheiaRepeatBakedModel.overlayBlocksConnect(rule, sourceId,
                    Registries.BLOCK.getId(neighbour.getBlock()))) continue;
            int sx = offset.x() + face.getOffsetX(), sy = offset.y() + face.getOffsetY();
            int sz = offset.z() + face.getOffsetZ();
            BlockState seam = rule.innerSeams() ? cache.get(sx, sy, sz) : null;
            boolean partialNeighbour = supports(neighbour);
            boolean partialSeam = seam != null && supports(seam)
                    && SynapheiaRepeatBakedModel.overlayBlocksConnect(rule, sourceId,
                    Registries.BLOCK.getId(seam.getBlock()));
            if (!partialNeighbour && !partialSeam) continue;
            if (!physical) {
                physical = true; surface = SynapheiaSlopeConnections.surface(source);
                cutsS = cuts(minS, maxS); cutsT = cuts(minT, maxT);
            }
            Edge edge = surface.boundary(offset);
            if (edge == null) continue;
            if (partialNeighbour) {
                Point a = edge.a().shifted(-offset.x(), -offset.y(), -offset.z());
                Point b = edge.b().shifted(-offset.x(), -offset.y(), -offset.z());
                for (Surface target : surfaces(neighbour)) {
                    if (!rule.faces().contains(target.face)) continue;
                    List<Interval> intervals = new ArrayList<>();
                    connectionIntervals(face, surface, target, edge, offset.x(), offset.y(), offset.z(), a, b, intervals);
                    addIntervalCuts(intervals, edge, face, cutsS, cutsT, minS, maxS, minT, maxT);
                }
            }
            if (partialSeam) addIntervalCuts(volumeIntervals(seam, edge, sx, sy, sz, face),
                    edge, face, cutsS, cutsT, minS, maxS, minT, maxT);
        }
        if (!physical || diagonal && cutsS.size() == 2 && cutsT.size() == 2) return null;
        List<Float> ss = new ArrayList<>(cutsS), ts = new ArrayList<>(cutsT);
        List<List<Vertex>> result = new ArrayList<>();
        for (int si = 0; si + 1 < ss.size(); si++) for (int ti = 0; ti + 1 < ts.size(); ti++) {
            float loS = ss.get(si), hiS = ss.get(si + 1), loT = ts.get(ti), hiT = ts.get(ti + 1);
            if (diagonal) {
                var clipped = SpiralStairCtmGeometry.clipToBounds(face, source, loS, hiS, loT, hiT);
                if (clipped.size() == 4) result.add(clipped);
                else for (int i = 1; i + 1 < clipped.size(); i++)
                    result.add(SynapheiaRepeatBakedModel.padTriangle(clipped.get(0), clipped.get(i), clipped.get(i + 1)));
                continue;
            }
            if (own && !exposed(state, face, plane, (loS + hiS) / 2, (loT + hiT) / 2)) continue;
            if (ss.size() == 2 && ts.size() == 2) { result.add(source); continue; }
            List<Vertex> fragment = new ArrayList<>(4);
            for (Vertex original : source) fragment.add(interpolate(source, face,
                    close(s(face, original), minS) ? loS : hiS,
                    close(t(face, original), minT) ? loT : hiT, minS, maxS, minT, maxT));
            result.add(List.copyOf(fragment));
        }
        return List.copyOf(result);
    }

    private static Geometry geometry(BlockState state) {
        // Callers already checked supports(); avoid another registry lookup per fragment.
        if (!(state.getBlock() instanceof LayerMultifaceBlock)) return stairGeometry(state);
        int layers = state.get(LayerMultifaceBlock.LAYERS), mask = 0;
        if (state.get(LayerMultifaceBlock.NORTH)) mask |= 1;
        if (state.get(LayerMultifaceBlock.SOUTH)) mask |= 2;
        if (state.get(LayerMultifaceBlock.EAST)) mask |= 4;
        if (state.get(LayerMultifaceBlock.WEST)) mask |= 8;
        if (state.get(LayerMultifaceBlock.UP)) mask |= 16;
        if (state.get(LayerMultifaceBlock.DOWN)) mask |= 32;
        int index = (layers - 1) * 64 + mask;
        Geometry cached = GEOMETRY.get(index);
        if (cached != null) return cached;
        Geometry created = build(layers, mask);
        GEOMETRY.compareAndSet(index, null, created);
        return GEOMETRY.get(index);
    }

    private static Geometry stairGeometry(BlockState state) {
        int orientation = state.get(StairsBlock.FACING).getHorizontal() * 5
                + state.get(StairsBlock.SHAPE).ordinal();
        int index = state.getBlock() instanceof ShallowStairsBottomBlock ? 40 + orientation
                : state.getBlock() instanceof ShallowStairsTopBlock ? 60 + orientation
                : 2 * orientation + (state.get(StairsBlock.HALF) == BlockHalf.TOP ? 1 : 0);
        Geometry cached = STAIR_GEOMETRY.get(index);
        if (cached != null) return cached;
        Geometry created;
        StairShape shape = state.get(StairsBlock.SHAPE);
        Direction facing = state.get(StairsBlock.FACING);
        if (state.getBlock() instanceof ShallowStairsBottomBlock || state.getBlock() instanceof ShallowStairsTopBlock) {
            boolean upper = state.getBlock() instanceof ShallowStairsTopBlock;
            created = shallowGeometry(upper, facing, shape);
        } else {
            List<Box> boxes = new ArrayList<>();
            boolean upper = state.get(StairsBlock.HALF) == BlockHalf.TOP;
            int turns = facing.getHorizontal() + 1;
            if (!upper && (shape == StairShape.INNER_LEFT || shape == StairShape.OUTER_LEFT)) turns--;
            else if (upper && (shape == StairShape.INNER_RIGHT || shape == StairShape.OUTER_RIGHT)) turns++;
            // The authored east/top/inner-right variant has y=270, unlike the
            // vanilla collision profile. Connections follow its actual mesh.
            if (upper && shape == StairShape.INNER_RIGHT && facing == Direction.EAST) turns = 3;
            for (Box box : regularBoxes(shape)) boxes.add(rotateY(upper ? rotateXHalfTurn(box) : box, turns & 3));
            created = build(boxes);
        }
        STAIR_GEOMETRY.compareAndSet(index, null, created);
        return STAIR_GEOMETRY.get(index);
    }

    /** Cuboids from Minecraft's stairs, inner_stairs and outer_stairs templates. */
    private static List<Box> regularBoxes(StairShape shape) {
        Box base = pixels(0,0,0,16,8,16);
        return switch (shape) {
            case STRAIGHT -> List.of(base, pixels(8,8,0,16,16,16));
            case INNER_LEFT, INNER_RIGHT -> List.of(base, pixels(8,8,0,16,16,16), pixels(0,8,8,8,16,16));
            case OUTER_LEFT, OUTER_RIGHT -> List.of(base, pixels(8,8,8,16,16,16));
        };
    }

    /**
     * Match the actual sloping underside, including the portion below the owning cell.
     * A tread bounds an upright prism. Cut it with one plane for straight stairs, the
     * intersection of two half-spaces for inner bends, or their union for outer bends.
     * Keep the whole physical bands for Trim, but sample the renderer's split faces for UVs.
     */
    private static Geometry shallowGeometry(boolean upper, Direction facing, StairShape shape) {
        var surfaces = ShallowStairGeometry.physicalSurfaces(upper, facing, shape);
        var cells = ShallowStairGeometry.surfaces(upper, facing, shape);
        var underside = surfaces.stream().filter(s -> s.face == Direction.DOWN).toArray(Surface[]::new);
        float base = Float.POSITIVE_INFINITY;
        for (Surface plane : underside) for (Point p : plane.points) base = Math.min(base, p.y());
        List<Box> prisms = new ArrayList<>(3);
        for (Surface tread : surfaces) if (tread.face == Direction.UP) {
            Bounds b = bounds(Direction.UP, tread);
            prisms.add(new Box(b.minS, base, b.minT, b.maxS, tread.points[0].y(), b.maxT));
        }
        // Join the corner triangles at their shared diagonal for mask selection only.
        // Keep the physical triangles for visibility, normals and actual rendering.
        Surface outline = underside[0];
        if (underside.length == 2) {
            // The mesh emits ABC and ACD in every rotation. Starting at A also
            // keeps the normal from ABC, avoiding the three level corners of a bend.
            Point[] first = underside[0].points;
            outline = new Surface(Direction.DOWN, first[0], first[1], first[2], underside[1].points[2]);
        }
        return new Geometry(List.copyOf(prisms), surfaces, cells,
                surfaces.stream().filter(SynapheiaMultifaceConnections::hasPerimeterThickness).toList(),
                fullBoundarySurfaces(surfaces), underside, outline,
                shape == StairShape.OUTER_LEFT || shape == StairShape.OUTER_RIGHT);
    }

    private static Box pixels(float x0, float y0, float z0, float x1, float y1, float z1) {
        return new Box(x0 / 16, y0 / 16, z0 / 16, x1 / 16, y1 / 16, z1 / 16);
    }

    private static Box rotateY(Box box, int turns) {
        for (int i = 0; i < turns; i++)
            box = new Box(1 - box.z1, box.y0, box.x0, 1 - box.z0, box.y1, box.x1);
        return box;
    }

    private static Box rotateXHalfTurn(Box box) {
        return new Box(box.x0, 1 - box.y1, 1 - box.z1, box.x1, 1 - box.y0, 1 - box.z0);
    }

    private static Geometry build(int layers, int mask) {
        float depth = layers / 8.0F;
        List<Box> boxes = new ArrayList<>(6);
        if ((mask & 1) != 0) boxes.add(new Box(0, 0, 0, 1, 1, depth));
        if ((mask & 2) != 0) boxes.add(new Box(0, 0, 1 - depth, 1, 1, 1));
        if ((mask & 4) != 0) boxes.add(new Box(1 - depth, 0, 0, 1, 1, 1));
        if ((mask & 8) != 0) boxes.add(new Box(0, 0, 0, depth, 1, 1));
        if ((mask & 16) != 0) boxes.add(new Box(0, 1 - depth, 0, 1, 1, 1));
        if ((mask & 32) != 0) boxes.add(new Box(0, 0, 0, 1, depth, 1));
        return build(boxes);
    }

    private static Geometry build(List<Box> boxes) {
        float[] xs = grid(boxes, Direction.Axis.X), ys = grid(boxes, Direction.Axis.Y);
        float[] zs = grid(boxes, Direction.Axis.Z);
        int xCells = xs.length - 1, yCells = ys.length - 1, zCells = zs.length - 1;
        boolean[][][] filled = new boolean[xCells][yCells][zCells];
        for (int x = 0; x < xCells; x++) for (int y = 0; y < yCells; y++) for (int z = 0; z < zCells; z++) {
            Point center = new Point((xs[x] + xs[x + 1]) / 2, (ys[y] + ys[y + 1]) / 2,
                    (zs[z] + zs[z + 1]) / 2);
            for (Box box : boxes) if (box.contains(center)) { filled[x][y][z] = true; break; }
        }
        List<Surface> surfaces = new ArrayList<>();
        for (Direction face : Direction.values()) {
            float[] planes = face.getAxis() == Direction.Axis.X ? xs : face.getAxis() == Direction.Axis.Y ? ys : zs;
            float[] as = face.getAxis() == Direction.Axis.X ? ys : xs;
            float[] bs = face.getAxis() == Direction.Axis.Z ? ys : zs;
            int aCells = as.length - 1, bCells = bs.length - 1;
            for (int plane = 0; plane < planes.length; plane++) {
                boolean positive = face.getDirection() == Direction.AxisDirection.POSITIVE;
                int inside = positive ? plane - 1 : plane, outside = positive ? plane : plane - 1;
                boolean[][] tiles = new boolean[aCells][bCells];
                for (int a = 0; a < aCells; a++) for (int b = 0; b < bCells; b++) {
                    int[] p = indices(face.getAxis(), inside, a, b), q = indices(face.getAxis(), outside, a, b);
                    tiles[a][b] = occupied(filled, p) && !occupied(filled, q);
                }
                for (int a = 0; a < aCells; a++) for (int b = 0; b < bCells; b++) {
                    if (!tiles[a][b]) continue;
                    int endA = a + 1;
                    while (endA < aCells && tiles[endA][b]) endA++;
                    int endB = b + 1;
                    outer: while (endB < bCells) {
                        for (int u = a; u < endA; u++) if (!tiles[u][endB]) break outer;
                        endB++;
                    }
                    for (int u = a; u < endA; u++) for (int v = b; v < endB; v++) tiles[u][v] = false;
                    surfaces.add(new Surface(face, point(face.getAxis(), planes[plane], as[a], bs[b]),
                            point(face.getAxis(), planes[plane], as[endA], bs[b]),
                            point(face.getAxis(), planes[plane], as[endA], bs[endB]),
                            point(face.getAxis(), planes[plane], as[a], bs[endB])));
                }
            }
        }
        return new Geometry(List.copyOf(boxes), List.copyOf(surfaces), splitCells(surfaces),
                surfaces.stream().filter(SynapheiaMultifaceConnections::hasPerimeterThickness).toList(),
                fullBoundarySurfaces(surfaces), null, null, false);
    }

    private static Surface[] fullBoundarySurfaces(List<Surface> surfaces) {
        Surface[] result = new Surface[Direction.values().length];
        for (Surface surface : surfaces) {
            Direction face = surface.face;
            if (face == null || surface.points.length != 4) continue;
            float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
            int corners = 0;
            for (Point p : surface.points) {
                if (Math.abs(coordinate(p, face.getAxis()) - plane) > .000001F) { corners = 0; break; }
                float s = s(face, p), t = t(face, p);
                int first = Math.abs(s) <= .000001F ? 0 : Math.abs(s - 1) <= .000001F ? 1 : -1;
                int second = Math.abs(t) <= .000001F ? 0 : Math.abs(t - 1) <= .000001F ? 1 : -1;
                if (first < 0 || second < 0) { corners = 0; break; }
                corners |= 1 << (first | second << 1);
            }
            if (corners == 15) result[face.ordinal()] = surface;
        }
        return result;
    }

    private static List<Surface> splitCells(List<Surface> surfaces) {
        List<Surface> result = new ArrayList<>();
        for (Surface surface : surfaces) {
            Direction face = surface.face;
            float minS = Float.POSITIVE_INFINITY, maxS = Float.NEGATIVE_INFINITY;
            float minT = Float.POSITIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
            for (Point p : surface.points) {
                minS = Math.min(minS, s(face, p)); maxS = Math.max(maxS, s(face, p));
                minT = Math.min(minT, t(face, p)); maxT = Math.max(maxT, t(face, p));
            }
            List<Float> ss = cellCuts(minS, maxS), ts = cellCuts(minT, maxT);
            if (ss.size() == 2 && ts.size() == 2) { result.add(surface); continue; }
            float plane = coordinate(surface.points[0], face.getAxis());
            for (int si = 1; si < ss.size(); si++) for (int ti = 1; ti < ts.size(); ti++) {
                result.add(new Surface(face,
                        texturePoint(face, plane, ss.get(si - 1), ts.get(ti - 1)),
                        texturePoint(face, plane, ss.get(si), ts.get(ti - 1)),
                        texturePoint(face, plane, ss.get(si), ts.get(ti)),
                        texturePoint(face, plane, ss.get(si - 1), ts.get(ti))));
            }
        }
        return List.copyOf(result);
    }

    private static List<Float> cellCuts(float min, float max) {
        List<Float> result = new ArrayList<>();
        result.add(min);
        for (int boundary = (int) Math.floor(min) + 1; boundary < max - .000001F; boundary++)
            result.add((float) boundary);
        result.add(max);
        return result;
    }

    private static float[] grid(List<Box> boxes, Direction.Axis axis) {
        float[] values = new float[2 + boxes.size() * 2];
        values[0] = 0; values[1] = 1;
        int index = 2;
        for (Box box : boxes) { values[index++] = box.min(axis); values[index++] = box.max(axis); }
        return uniqueSorted(values);
    }

    private static void boundaryIntervals(Surface target, Point a, Point b, List<Interval> out) {
        Point d = b.minus(a); float length = d.dot(d);
        for (int i = 0; i < target.points.length; i++) {
            Point p = target.points[i], q = target.points[(i + 1) % target.points.length];
            Edge boundary = new Edge(p, q);
            if (length <= EPS * EPS) { if (boundary.contains(a)) out.add(new Interval(0, 1)); continue; }
            Point cp = d.cross(p.minus(a)), cq = d.cross(q.minus(a));
            if (cp.dot(cp) > EPS * EPS * length || cq.dot(cq) > EPS * EPS * length) continue;
            float u = p.minus(a).dot(d) / length, v = q.minus(a).dot(d) / length;
            float lo = Math.max(0, Math.min(u, v)), hi = Math.min(1, Math.max(u, v));
            if (hi - lo > EPS) out.add(new Interval(lo, hi));
        }
    }

    private static void connectionIntervals(Direction projection, Surface source, Surface target,
                                            Edge edge, int dx, int dy, int dz, Point a, Point b,
                                            List<Interval> out) {
        // An 8/16 stair can end exactly on a block edge. A pitched underside
        // touching the seam alone cannot extend a cube's side or top pattern.
        if (target.face == Direction.DOWN && projection != Direction.DOWN && target.sloped() && !source.sloped()) return;
        Direction.Axis axis = projection.getAxis();
        float plane = coordinate(target.points[0], axis);
        if (!source.sloped() && !target.sloped() && target.face == projection
                && close(coordinate(a, axis), plane) && close(coordinate(b, axis), plane)) {
            // A shallow mesh extends below its owning cell. A neighbour's edge
            // can meet the interior of that coplanar face, not only its outline.
            if (diagonalSide(target)) {
                var interval = SynapheiaTrimHinges.inside(projection, target, new Edge(a, b));
                if (interval != null) out.add(new Interval(interval.lo(), interval.hi()));
                return;
            }
            Point delta = b.minus(a);
            float lo = 0, hi = 1;
            for (Direction.Axis tangent : Direction.Axis.values()) {
                if (tangent == axis) continue;
                float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
                for (Point p : target.points) {
                    min = Math.min(min, coordinate(p, tangent)); max = Math.max(max, coordinate(p, tangent));
                }
                float origin = coordinate(a, tangent), step = coordinate(delta, tangent);
                if (Math.abs(step) <= EPS) {
                    if (origin < min - EPS || origin > max + EPS) return;
                } else {
                    float p = (min - origin) / step, q = (max - origin) / step;
                    lo = Math.max(lo, Math.min(p, q)); hi = Math.min(hi, Math.max(p, q));
                }
            }
            if (hi >= lo) out.add(new Interval(lo, hi));
        } else if (SynapheiaSlopeConnections.surfacesJoin(projection, source, target, edge, dx, dy, dz)) {
            boundaryIntervals(target, a, b, out);
        }
    }

    private static List<Interval> volumeIntervals(BlockState state, Edge edge,
                                                 int dx, int dy, int dz, Direction face) {
        Point n = new Point(face.getOffsetX() * EPS * 4, face.getOffsetY() * EPS * 4, face.getOffsetZ() * EPS * 4);
        Point originPoint = edge.a().shifted(-dx, -dy, -dz);
        Point a = new Point(originPoint.x() + n.x(), originPoint.y() + n.y(), originPoint.z() + n.z());
        Point d = edge.b().minus(edge.a());
        List<Interval> result = new ArrayList<>();
        Geometry geometry = geometry(state);
        for (Box box : geometry.boxes) {
            float lo = 0, hi = 1;
            for (Direction.Axis axis : Direction.Axis.values()) {
                float origin = coordinate(a, axis), delta = coordinate(d, axis);
                float min = box.min(axis), max = box.max(axis);
                if (Math.abs(delta) <= EPS) {
                    if (origin < min - EPS || origin > max + EPS) { hi = -1; break; }
                } else {
                    float p = (min - origin) / delta, q = (max - origin) / delta;
                    lo = Math.max(lo, Math.min(p, q)); hi = Math.min(hi, Math.max(p, q));
                }
            }
            if (hi < lo) continue;
            if (geometry.underside != null) {
                float start = lo, end = hi;
                // When two side faces meet vertically, sample inside the neighbouring
                // row as well as behind its face. At the start of a slope the exact
                // floor line alone sits below the solid for any inward displacement.
                float insetY = face.getAxis().isHorizontal() && dy != 0 && Math.abs(d.y()) <= EPS
                        ? dy * EPS * 4 : 0;
                for (Surface plane : geometry.underside) {
                    Point normal = plane.normal(Direction.DOWN);
                    // Test which side is solid just inside the owner, but put cuts on
                    // the true slope. Offsetting the cut creates thin duplicate seams.
                    float step = d.dot(normal);
                    if (Math.abs(step) <= 1e-7F) {
                        if (a.minus(plane.points[0]).dot(normal) + insetY * normal.y() > 1e-6F) hi = -1;
                    } else {
                        float cut = plane.points[0].minus(originPoint).dot(normal) / step;
                        if (step > 0) hi = Math.min(hi, cut);
                        else lo = Math.max(lo, cut);
                    }
                    if (geometry.outer) {
                        if (hi >= lo) result.add(new Interval(lo, hi));
                        lo = start;
                        hi = end;
                    }
                }
                if (geometry.outer) continue;
            }
            if (hi >= lo) result.add(new Interval(lo, hi));
        }
        return result;
    }

    private static boolean complete(List<Interval> intervals) {
        if (intervals.isEmpty()) return false;
        intervals.sort(Comparator.comparingDouble(Interval::lo));
        float reached = 0;
        for (Interval interval : intervals) {
            if (interval.lo > reached + EPS) return false;
            reached = Math.max(reached, interval.hi);
            if (reached >= 1 - EPS) return true;
        }
        return false;
    }

    private static boolean exposed(BlockState state, Direction face, float plane, float s, float t) {
        for (Surface surface : surfaces(state)) {
            // A shallow model's 0.001-pixel safety cap is a distinct plane. The
            // broader edge-welding tolerance must not expose a buried cap by
            // borrowing the visible face immediately above it.
            if (surface.face != face || Math.abs(coordinate(surface.points[0], face.getAxis()) - plane) > .000001F) continue;
            float minS = Float.POSITIVE_INFINITY, minT = Float.POSITIVE_INFINITY;
            float maxS = Float.NEGATIVE_INFINITY, maxT = Float.NEGATIVE_INFINITY;
            for (Point p : surface.points) { minS = Math.min(minS, s(face, p)); maxS = Math.max(maxS, s(face, p));
                minT = Math.min(minT, t(face, p)); maxT = Math.max(maxT, t(face, p)); }
            if (s >= minS - .000001F && s <= maxS + .000001F && t >= minT - .000001F && t <= maxT + .000001F) return true;
        }
        return false;
    }

    private static void addSurfaceCuts(Surface surface, Direction face, int dx, int dy, int dz,
                                       TreeSet<Float> ss, TreeSet<Float> ts,
                                       float minS, float maxS, float minT, float maxT) {
        for (Point p : surface.points) {
            Point moved = p.shifted(dx, dy, dz);
            addCut(ss, s(face, moved), minS, maxS); addCut(ts, t(face, moved), minT, maxT);
        }
    }

    private static void addIntervalCuts(List<Interval> intervals, Edge edge, Direction face,
                                        TreeSet<Float> ss, TreeSet<Float> ts,
                                        float minS, float maxS, float minT, float maxT) {
        Point a = edge.a(), d = edge.b().minus(a);
        for (Interval interval : intervals) for (float amount : new float[]{interval.lo, interval.hi}) {
            Point p = new Point(a.x() + amount * d.x(), a.y() + amount * d.y(), a.z() + amount * d.z());
            addCut(ss, s(face, p), minS, maxS); addCut(ts, t(face, p), minT, maxT);
        }
    }

    private static Vertex interpolate(List<Vertex> source, Direction face, float s, float t,
                                      float minS, float maxS, float minT, float maxT) {
        Vertex[] corners = new Vertex[4];
        for (Vertex v : source) corners[(close(s(face, v), maxS) ? 1 : 0) | (close(t(face, v), maxT) ? 2 : 0)] = v;
        float u = (s - minS) / (maxS - minS), v = (t - minT) / (maxT - minT);
        if ((u == 0 || u == 1) && (v == 0 || v == 1)) return corners[(u == 1 ? 1 : 0) | (v == 1 ? 2 : 0)];
        return Vertex.interpolate(Vertex.interpolate(corners[0], corners[1], u),
                Vertex.interpolate(corners[2], corners[3], u), v);
    }

    private static TreeSet<Float> cuts(float min, float max) { TreeSet<Float> result = new TreeSet<>(); result.add(min); result.add(max); return result; }
    private static void addCut(TreeSet<Float> cuts, float value, float min, float max) { if (value > min + EPS && value < max - EPS) cuts.add(value); }
    private static float[] uniqueSorted(float[] values) { Arrays.sort(values); int n = 0; for (float v : values) if (n == 0 || values[n - 1] != v) values[n++] = v; return Arrays.copyOf(values, n); }
    private static boolean occupied(boolean[][][] cells, int[] p) { return p[0] >= 0 && p[1] >= 0 && p[2] >= 0 && p[0] < cells.length && p[1] < cells[0].length && p[2] < cells[0][0].length && cells[p[0]][p[1]][p[2]]; }
    private static int[] indices(Direction.Axis axis, int plane, int a, int b) { return switch (axis) { case X -> new int[]{plane, a, b}; case Y -> new int[]{a, plane, b}; case Z -> new int[]{a, b, plane}; }; }
    private static Point point(Direction.Axis axis, float plane, float a, float b) { return switch (axis) { case X -> new Point(plane, a, b); case Y -> new Point(a, plane, b); case Z -> new Point(a, b, plane); }; }
    private static Point texturePoint(Direction face, float plane, float s, float t) { return switch (face.getAxis()) { case X -> new Point(plane, t, s); case Y -> new Point(s, plane, t); case Z -> new Point(s, t, plane); }; }
    private static float coordinate(Vertex p, Direction.Axis axis) { return switch (axis) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); }; }
    private static float coordinate(Point p, Direction.Axis axis) { return switch (axis) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); }; }
    private static float s(Direction face, Vertex p) { return SpiralStairCtmGeometry.textureS(face, p.x(), p.y(), p.z()); }
    private static float t(Direction face, Vertex p) { return SpiralStairCtmGeometry.textureT(face, p.x(), p.y(), p.z()); }
    private static float s(Direction face, Point p) { return face.getAxis() == Direction.Axis.X ? p.z() : p.x(); }
    private static float t(Direction face, Point p) { return face.getAxis() == Direction.Axis.Y ? p.z() : p.y(); }
    private static boolean close(float a, float b) { return Math.abs(a - b) <= EPS; }
    private record Interval(float lo, float hi) { }
    private record Bounds(float minS, float maxS, float minT, float maxT) {
        boolean contains(float s, float t) {
            return s >= minS - EPS && s <= maxS + EPS && t >= minT - EPS && t <= maxT + EPS;
        }
    }
    private record Geometry(List<Box> boxes, List<Surface> surfaces, List<Surface> cellSurfaces,
                            List<Surface> perimeterSurfaces, Surface[] fullBoundarySurfaces,
                            Surface[] underside, Surface undersideOutline, boolean outer) { }
    private record Box(float x0, float y0, float z0, float x1, float y1, float z1) {
        boolean contains(Point p) { return p.x() >= x0 && p.x() <= x1 && p.y() >= y0 && p.y() <= y1 && p.z() >= z0 && p.z() <= z1; }
        float min(Direction.Axis a) { return switch (a) { case X -> x0; case Y -> y0; case Z -> z0; }; }
        float max(Direction.Axis a) { return switch (a) { case X -> x1; case Y -> y1; case Z -> z1; }; }
    }
}
