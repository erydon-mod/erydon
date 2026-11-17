package com.oliver.erydon.client.model;

import com.oliver.erydon.block.EktabronLayout;
import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.MeshBuilder;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Material-independent, cell-owned carved geometry, prepared once per resource reload. */
final class EktabronMeshGeometry {
    static final double LIP_HEIGHT = 2.0 / 16;
    static final double BODY_SETBACK = 1.0 / 16;
    static final double GROOVE_DEPTH = 1.0 / 32;
    private static final double EPSILON = 1.e-10;
    private static final double AREA_EPSILON = 1.e-22;
    private static final double SMOOTH_DOT = Math.cos(Math.toRadians(40));
    static final int ROLE_COUNT = 4;
    // Six circular-arc facets inside a scoop, with narrow uncut lands either side.
    private static final double[] SCOOP_PHASES = {0, .1, .15358983848622454, .3, .5, .7, .8464101615137755, .9};
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    enum Role {
        SINGLE(true, true), BOTTOM(true, false), MIDDLE(false, false), TOP(false, true);
        final boolean bottom;
        final boolean top;
        Role(boolean bottom, boolean top) { this.bottom = bottom; this.top = top; }
    }

    record Vertex(double x, double y, double z, double nx, double ny, double nz) {
        double coordinate(int axis) { return axis == 0 ? x : axis == 1 ? y : z; }
        Vertex interpolate(Vertex other, double t, int axis, double plane) {
            return new Vertex(axis == 0 ? plane : x + (other.x - x) * t,
                    axis == 1 ? plane : y + (other.y - y) * t,
                    axis == 2 ? plane : z + (other.z - z) * t,
                    nx + (other.nx - nx) * t, ny + (other.ny - ny) * t, nz + (other.nz - nz) * t);
        }
    }

    record Face(List<Vertex> vertices, Direction projection, Direction lighting, Direction cullFace) { }
    record Faces(List<Face> shell, List<List<Face>> cuts) {
        Faces { shell = List.copyOf(shell); cuts = cuts.stream().map(List::copyOf).toList(); }
        List<Face> complete() {
            List<Face> all = new ArrayList<>(shell);
            for (List<Face> cut : cuts) all.addAll(cut);
            return List.copyOf(all);
        }
    }
    record Cell(Mesh shell, Mesh[] cuts) { }
    record Prepared(Cell[] cells) { Cell cell(int part, Role role) { return cells[key(part, role)]; } }
    private record Point(double x, double z) { }
    private record Contour(List<Point> outer, List<Point> body) { }

    private final Faces[] faces = new Faces[EktabronLayout.PART_COUNT * ROLE_COUNT];
    private volatile Prepared prepared;

    EktabronMeshGeometry() {
        for (int diameter = 1; diameter <= 8; diameter++) {
            Contour contour = contour(diameter);
            for (EktabronLayout.Part part : EktabronLayout.parts(diameter)) {
                int index = EktabronLayout.partIndex(diameter, part.x(), part.z());
                for (Role role : Role.values()) faces[key(index, role)] = build(part, role, contour);
            }
        }
    }

    static int key(int part, Role role) { return part * ROLE_COUNT + role.ordinal(); }
    static Direction horizontal(int index) { return HORIZONTAL[index]; }
    Faces faces(int part, Role role) { return faces[key(part, role)]; }

    /** Runs at model loading, never from terrain emission. Topology is shared across materials. */
    Prepared prepare(Renderer renderer) {
        Prepared result = prepared;
        if (result == null) synchronized (this) {
            result = prepared;
            if (result == null) {
                Cell[] cells = new Cell[faces.length];
                for (int index = 0; index < faces.length; index++) {
                    Faces source = faces[index];
                    Mesh[] cuts = new Mesh[4];
                    for (int side = 0; side < cuts.length; side++) cuts[side] = mesh(renderer, source.cuts.get(side));
                    cells[index] = new Cell(mesh(renderer, source.shell), cuts);
                }
                prepared = result = new Prepared(cells);
            }
        }
        return result;
    }

    static List<BakedQuad> baked(List<Face> faces, Sprite sprite) {
        List<BakedQuad> result = new ArrayList<>(faces.size());
        for (Face face : faces) {
            int[] data = new int[32];
            for (int vertex = 0; vertex < 4; vertex++) {
                Vertex v = face.vertices.get(vertex % face.vertices.size());
                int at = vertex * 8;
                data[at] = Float.floatToRawIntBits((float) v.x);
                data[at + 1] = Float.floatToRawIntBits((float) v.y);
                data[at + 2] = Float.floatToRawIntBits((float) v.z);
                data[at + 3] = -1;
                data[at + 4] = Float.floatToRawIntBits(sprite.getFrameU(u(face.projection, v) * 16));
                data[at + 5] = Float.floatToRawIntBits(sprite.getFrameV(v(face.projection, v) * 16));
                data[at + 7] = (Math.round((float) v.nx * 127) & 255)
                        | (Math.round((float) v.ny * 127) & 255) << 8
                        | (Math.round((float) v.nz * 127) & 255) << 16;
            }
            result.add(new BakedQuad(data, -1, face.projection, sprite, true));
        }
        return List.copyOf(result);
    }

    private static Mesh mesh(Renderer renderer, List<Face> faces) {
        MeshBuilder builder = renderer.meshBuilder();
        QuadEmitter emitter = builder.getEmitter();
        var material = renderer.materialFinder().ambientOcclusion(TriState.FALSE).find();
        for (Face face : faces) {
            for (int vertex = 0; vertex < 4; vertex++) {
                // A-B-C-A keeps both native triangle orientations non-degenerate.
                Vertex v = face.vertices.get(vertex % face.vertices.size());
                emitter.pos(vertex, (float) v.x, (float) v.y, (float) v.z);
                emitter.uv(vertex, u(face.projection, v), v(face.projection, v));
                emitter.normal(vertex, (float) v.nx, (float) v.ny, (float) v.nz);
                emitter.color(vertex, -1);
                emitter.lightmap(vertex, 0);
            }
            emitter.nominalFace(face.lighting).cullFace(face.cullFace).material(material)
                    .tag(ColumnMeshNormalTransport.tag(face.projection)).emit();
        }
        return builder.build();
    }

    private static Contour contour(int diameter) {
        int grooves = Math.max(12, (int) Math.round(Math.PI * diameter) * 4);
        double radius = diameter / 2.0;
        List<Point> outer = new ArrayList<>(grooves * SCOOP_PHASES.length);
        List<Point> body = new ArrayList<>(grooves * SCOOP_PHASES.length);
        for (int groove = 0; groove < grooves; groove++) for (double phase : SCOOP_PHASES) {
            // Cardinal axes land in scoop centres. The half-pitch offset also
            // retains real body lands inside D6's very small diagonal cells.
            double angle = Math.PI * 2 * (groove + phase - .5) / grooves;
            double scoop = 0;
            if (phase >= .1 && phase <= .9) {
                double t = (phase - .5) / .4;
                scoop = GROOVE_DEPTH * Math.sqrt(Math.max(0, 1 - t * t));
            }
            outer.add(new Point(.5 + radius * Math.cos(angle), .5 + radius * Math.sin(angle)));
            double bodyRadius = radius - BODY_SETBACK - scoop;
            body.add(new Point(.5 + bodyRadius * Math.cos(angle), .5 + bodyRadius * Math.sin(angle)));
        }
        return new Contour(List.copyOf(outer), List.copyOf(body));
    }

    private static Faces build(EktabronLayout.Part part, Role role, Contour contour) {
        List<Face> shell = new ArrayList<>();
        double bottom = role.bottom ? LIP_HEIGHT : 0;
        double top = role.top ? 1 - LIP_HEIGHT : 1;
        vertical(shell, contour.body, bottom, top, part, true);
        if (role.bottom) {
            vertical(shell, contour.outer, 0, LIP_HEIGHT, part, true);
            ledge(shell, contour.outer, contour.body, LIP_HEIGHT, part, true);
            cap(shell, contour.outer, 0, part, false);
        }
        if (role.top) {
            vertical(shell, contour.outer, 1 - LIP_HEIGHT, 1, part, true);
            ledge(shell, contour.body, contour.outer, 1 - LIP_HEIGHT, part, false);
            cap(shell, contour.outer, 1, part, true);
        }
        List<List<Face>> cuts = new ArrayList<>(4);
        for (Direction face : HORIZONTAL) {
            List<Face> cut = new ArrayList<>();
            cut(cut, contour.body, bottom, top, part, face);
            if (role.bottom) cut(cut, contour.outer, 0, LIP_HEIGHT, part, face);
            if (role.top) cut(cut, contour.outer, 1 - LIP_HEIGHT, 1, part, face);
            cuts.add(cut);
        }
        return new Faces(shell, cuts);
    }

    private static void vertical(List<Face> output, List<Point> contour, double y0, double y1,
                                 EktabronLayout.Part part, boolean smooth) {
        int count = contour.size();
        double[][] normals = new double[count][];
        for (int i = 0; i < count; i++) {
            Point a = contour.get(i), b = contour.get((i + 1) % count);
            normals[i] = unit(b.z - a.z, 0, a.x - b.x);
        }
        for (int i = 0; i < count; i++) {
            int next = (i + 1) % count;
            Point a = contour.get(i), b = contour.get(next);
            if (Math.max(a.x, b.x) < part.x() - EPSILON || Math.min(a.x, b.x) > part.x() + 1 + EPSILON
                    || Math.max(a.z, b.z) < part.z() - EPSILON || Math.min(a.z, b.z) > part.z() + 1 + EPSILON) continue;
            double[] n0 = smooth ? smooth(normals[(i + count - 1) % count], normals[i]) : normals[i];
            double[] n1 = smooth ? smooth(normals[next], normals[i]) : normals[i];
            List<Vertex> vertices = List.of(vertex(a, y0, n0), vertex(a, y1, n0),
                    vertex(b, y1, n1), vertex(b, y0, n1));
            // The texture plane comes from the unchanged contour segment,
            // not its variable vertical extent or a clipped light-face tie.
            Direction projection = Direction.getFacing((float) normals[i][0], 0, (float) normals[i][2]);
            addClipped(output, vertices, part, projection, null);
        }
    }

    private static double[] smooth(double[] neighbour, double[] face) {
        double dot = neighbour[0] * face[0] + neighbour[1] * face[1] + neighbour[2] * face[2];
        return dot < SMOOTH_DOT ? face : unit(neighbour[0] + face[0], neighbour[1] + face[1], neighbour[2] + face[2]);
    }

    private static void ledge(List<Face> output, List<Point> innerOrOuter, List<Point> outerOrInner,
                              double y, EktabronLayout.Part part, boolean up) {
        double[] normal = {0, up ? 1 : -1, 0};
        for (int i = 0; i < innerOrOuter.size(); i++) {
            int next = (i + 1) % innerOrOuter.size();
            List<Vertex> vertices = List.of(vertex(innerOrOuter.get(i), y, normal),
                    vertex(outerOrInner.get(i), y, normal), vertex(outerOrInner.get(next), y, normal),
                    vertex(innerOrOuter.get(next), y, normal));
            addClipped(output, vertices, part, up ? Direction.UP : Direction.DOWN, null);
        }
    }

    private static void cap(List<Face> output, List<Point> contour, double y, EktabronLayout.Part part, boolean up) {
        List<Vertex> vertices = new ArrayList<>(contour.size());
        double[] normal = {0, up ? 1 : -1, 0};
        if (up) for (int i = contour.size() - 1; i >= 0; i--) vertices.add(vertex(contour.get(i), y, normal));
        else for (Point point : contour) vertices.add(vertex(point, y, normal));
        Direction direction = up ? Direction.UP : Direction.DOWN;
        addClipped(output, vertices, part, direction, direction);
    }

    /** Exact line/polygon intervals close only an exposed ownership cut, not the whole cell. */
    private static void cut(List<Face> output, List<Point> contour, double y0, double y1,
                            EktabronLayout.Part part, Direction direction) {
        boolean xPlane = direction.getAxis() == Direction.Axis.X;
        double plane = xPlane ? part.x() + (direction == Direction.EAST ? 1 : 0)
                : part.z() + (direction == Direction.SOUTH ? 1 : 0);
        List<Double> intersections = new ArrayList<>();
        for (int i = 0; i < contour.size(); i++) {
            Point a = contour.get(i), b = contour.get((i + 1) % contour.size());
            double av = xPlane ? a.x : a.z, bv = xPlane ? b.x : b.z;
            // Half-open edge membership handles exact vertices without duplicate crossings.
            if ((av <= plane && bv > plane) || (bv <= plane && av > plane)) {
                double t = (plane - av) / (bv - av);
                intersections.add((xPlane ? a.z : a.x) + t * ((xPlane ? b.z : b.x) - (xPlane ? a.z : a.x)));
            }
        }
        intersections.sort(Comparator.naturalOrder());
        double min = xPlane ? part.z() : part.x();
        double[] normal = {direction.getOffsetX(), 0, direction.getOffsetZ()};
        for (int i = 0; i + 1 < intersections.size(); i += 2) {
            double a = Math.max(min, intersections.get(i)), b = Math.min(min + 1, intersections.get(i + 1));
            if (b - a <= EPSILON) continue;
            Point p = xPlane ? new Point(plane, a) : new Point(a, plane);
            Point q = xPlane ? new Point(plane, b) : new Point(b, plane);
            List<Vertex> vertices = new ArrayList<>(List.of(vertex(p, y0, normal), vertex(p, y1, normal),
                    vertex(q, y1, normal), vertex(q, y0, normal)));
            if (sourceDirection(vertices) != direction) java.util.Collections.reverse(vertices);
            addClipped(output, vertices, part, direction, direction);
        }
    }

    private static Vertex vertex(Point point, double y, double[] normal) {
        return new Vertex(point.x, y, point.z, normal[0], normal[1], normal[2]);
    }

    private static void addClipped(List<Face> output, List<Vertex> vertices, EktabronLayout.Part part,
                                   Direction projection, Direction cull) {
        vertices = clip(vertices, 0, part.x(), true);
        vertices = clip(vertices, 0, part.x() + 1, false);
        vertices = clip(vertices, 2, part.z(), true);
        vertices = clip(vertices, 2, part.z() + 1, false);
        if (!hasArea(vertices)) return;
        List<Vertex> local = new ArrayList<>(vertices.size());
        for (Vertex vertex : vertices) {
            double[] n = unit(vertex.nx, vertex.ny, vertex.nz);
            local.add(new Vertex((float) (vertex.x - part.x()), (float) vertex.y,
                    (float) (vertex.z - part.z()), n[0], n[1], n[2]));
        }
        local = compact(local);
        if (!hasArea(local)) return;
        for (int first = 1; first + 1 < local.size(); first += 2) {
            List<Vertex> fragment = first + 2 < local.size()
                    ? List.of(local.get(0), local.get(first), local.get(first + 1), local.get(first + 2))
                    : List.of(local.get(0), local.get(first), local.get(first + 1));
            fragment = compact(fragment);
            if (hasArea(fragment)) output.add(new Face(List.copyOf(fragment), projection, sourceDirection(fragment), cull));
        }
    }

    private static List<Vertex> compact(List<Vertex> vertices) {
        List<Vertex> result = new ArrayList<>();
        for (Vertex vertex : vertices) {
            if (result.isEmpty() || !samePosition(result.get(result.size() - 1), vertex)) result.add(vertex);
        }
        if (result.size() > 1 && samePosition(result.get(0), result.get(result.size() - 1))) result.remove(result.size() - 1);
        boolean changed = true;
        while (changed && result.size() > 3) {
            changed = false;
            for (int i = 0; i < result.size(); i++) {
                if (area(result.get((i + result.size() - 1) % result.size()), result.get(i),
                        result.get((i + 1) % result.size())) <= AREA_EPSILON) {
                    result.remove(i); changed = true; break;
                }
            }
        }
        // Avoid a zero first native triangle when a boundary vertex is collinear.
        if (result.size() == 4) {
            int best = 0; double area = -1;
            for (int i = 0; i < 4; i++) {
                double value = area(result.get(i), result.get((i + 1) % 4), result.get((i + 2) % 4));
                if (value > area) { area = value; best = i; }
            }
            if (best != 0) {
                List<Vertex> rotated = new ArrayList<>(4);
                for (int i = 0; i < 4; i++) rotated.add(result.get((i + best) % 4));
                result = rotated;
            }
        }
        return result;
    }

    private static boolean samePosition(Vertex a, Vertex b) { return a.x == b.x && a.y == b.y && a.z == b.z; }
    private static List<Vertex> clip(List<Vertex> input, int axis, double plane, boolean lower) {
        if (input.isEmpty()) return input;
        List<Vertex> result = new ArrayList<>();
        Vertex previous = input.get(input.size() - 1);
        double a = (previous.coordinate(axis) - plane) * (lower ? 1 : -1);
        for (Vertex vertex : input) {
            double b = (vertex.coordinate(axis) - plane) * (lower ? 1 : -1);
            if ((a >= 0) != (b >= 0)) result.add(previous.interpolate(vertex, a / (a - b), axis, plane));
            if (b >= 0) result.add(vertex);
            previous = vertex; a = b;
        }
        return result;
    }

    private static boolean hasArea(List<Vertex> vertices) {
        if (vertices.size() < 3) return false;
        for (int i = 1; i + 1 < vertices.size(); i++)
            if (area(vertices.get(0), vertices.get(i), vertices.get(i + 1)) > AREA_EPSILON) return true;
        return false;
    }
    private static double area(Vertex a, Vertex b, Vertex c) {
        double x = (b.y - a.y) * (c.z - a.z) - (b.z - a.z) * (c.y - a.y);
        double y = (b.z - a.z) * (c.x - a.x) - (b.x - a.x) * (c.z - a.z);
        double z = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
        return x * x + y * y + z * z;
    }
    private static Direction sourceDirection(List<Vertex> vertices) {
        Vertex a = vertices.get(0);
        for (int i = 1; i + 1 < vertices.size(); i++) {
            Vertex b = vertices.get(i), c = vertices.get(i + 1);
            double x = (b.y - a.y) * (c.z - a.z) - (b.z - a.z) * (c.y - a.y);
            double y = (b.z - a.z) * (c.x - a.x) - (b.x - a.x) * (c.z - a.z);
            double z = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
            if (x * x + y * y + z * z > AREA_EPSILON) {
                double[] n = unit(x, y, z);
                return Direction.getFacing((float) n[0], (float) n[1], (float) n[2]);
            }
        }
        throw new IllegalArgumentException("Ektabron face has no area");
    }
    private static double[] unit(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (!(length > 0) || !Double.isFinite(length)) throw new IllegalArgumentException("Invalid Ektabron normal");
        return new double[]{x / length, y / length, z / length};
    }
    static float u(Direction face, Vertex v) {
        return (float) switch (face) { case NORTH -> 1 - v.x; case SOUTH, UP, DOWN -> v.x; case WEST -> v.z; case EAST -> 1 - v.z; };
    }
    static float v(Direction face, Vertex v) {
        return (float) switch (face) { case UP -> v.z; case DOWN -> 1 - v.z; default -> 1 - v.y; };
    }
}
