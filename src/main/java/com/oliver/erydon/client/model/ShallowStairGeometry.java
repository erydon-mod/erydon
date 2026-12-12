package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ShallowStairProfile;
import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;
import net.minecraft.block.enums.StairShape;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;

/** Material-independent exterior shared by the baked model and inlay connection tests. */
final class ShallowStairGeometry {
    private static final ShallowStairGeometry[] PROFILES = buildProfiles();

    private final List<Surface> physical;
    private final List<Surface> cells;

    static List<Surface> surfaces(boolean upper, Direction facing, StairShape shape) {
        return profile(upper, facing, shape).cells;
    }

    static List<Surface> physicalSurfaces(boolean upper, Direction facing, StairShape shape) {
        return profile(upper, facing, shape).physical;
    }

    // A right turn is a left turn viewed one quarter-turn clockwise.
    private static ShallowStairGeometry profile(boolean upper, Direction facing, StairShape shape) {
        int turns = (facing.getHorizontal() + 2) & 3;
        int family = switch (shape) {
            case STRAIGHT -> 0;
            case INNER_LEFT, INNER_RIGHT -> 1;
            case OUTER_LEFT, OUTER_RIGHT -> 2;
        };
        if (shape == StairShape.INNER_RIGHT || shape == StairShape.OUTER_RIGHT) turns = (turns + 1) & 3;
        return PROFILES[(upper ? 12 : 0) + family * 4 + turns];
    }

    private static ShallowStairGeometry[] buildProfiles() {
        var result = new ShallowStairGeometry[24];
        int i = 0;
        for (boolean upper : new boolean[]{false, true}) {
            for (var shape : List.of(StairShape.STRAIGHT, StairShape.INNER_LEFT, StairShape.OUTER_LEFT)) {
                for (int turns = 0; turns < 4; turns++) {
                    result[i++] = new ShallowStairGeometry(upper, shape, turns);
                }
            }
        }
        return result;
    }

    private ShallowStairGeometry(boolean upper, StairShape shape, int turns) {
        var faces = new ArrayList<Surface>();
        int low = ShallowStairProfile.tread(upper, 4), high = ShallowStairProfile.tread(upper, 12);
        boolean inner = shape == StairShape.INNER_LEFT, outer = shape == StairShape.OUTER_LEFT;
        tread(faces, 0, 0, outer ? 8 : 16, 8, high);
        tread(faces, inner ? 8 : 0, 8, 16, 16, low);
        if (inner) tread(faces, 0, 8, 8, 16, high);
        if (outer) tread(faces, 8, 0, 16, 8, low);
        wall(faces, Direction.SOUTH, inner ? 8 : 0, 8, outer ? 8 : 16, 8, low, low, high);
        if (inner || outer) {
            wall(faces, Direction.EAST, 8, inner ? 16 : 8, 8, inner ? 8 : 0, low, low, high);
        }

        Point nw = bottom(upper, shape, 0, 0), ne = bottom(upper, shape, 16, 0);
        Point se = bottom(upper, shape, 16, 16), sw = bottom(upper, shape, 0, 16);
        if (inner || outer) {
            faces.add(new Surface(Direction.DOWN, nw, ne, se));
            faces.add(new Surface(Direction.DOWN, nw, se, sw));
        } else {
            faces.add(new Surface(Direction.DOWN, nw, ne, se, sw));
        }

        var split = new ArrayList<>(faces);
        for (var face : Direction.Type.HORIZONTAL) {
            // Traverse each edge from the low end to the high end, if it rises.
            int x = face == Direction.WEST ? 0 : 16, z = face == Direction.NORTH ? 0 : 16;
            int dx = face.getAxis() == Direction.Axis.Z ? -1 : 0;
            int dz = face.getAxis() == Direction.Axis.X ? -1 : 0;
            int from = ShallowStairProfile.run(shape, x, z);
            int to = ShallowStairProfile.run(shape, x + 16 * dx, z + 16 * dz);
            float a = ShallowStairProfile.underside(upper, from);
            float b = ShallowStairProfile.underside(upper, to);
            if (from == to) {
                int height = from == 0 ? low : high;
                wall(faces, face, x, z, x + 16 * dx, z + 16 * dz, a, a, height);
                if (a < 0) wall(split, face, x, z, x + 16 * dx, z + 16 * dz, a, a, 0);
                wall(split, face, x, z, x + 16 * dx, z + 16 * dz, Math.max(0, a), Math.max(0, a), height);
            } else {
                int mx = x + 8 * dx, mz = z + 8 * dz, ex = x + 16 * dx, ez = z + 16 * dz;
                float mid = ShallowStairProfile.underside(upper, 8);
                wall(faces, face, x, z, mx, mz, a, mid, low);
                wall(faces, face, mx, mz, ex, ez, mid, b, high);
                if (!upper) {
                    // Split once at the world-cell boundary. The whole lip below it is one triangle.
                    int cut = Math.round(-16 * a / (b - a));
                    int cx = x + cut * dx, cz = z + cut * dz;
                    wall(split, face, x, z, cx, cz, a, 0, 0);
                    wall(split, face, x, z, mx, mz, 0, 0, low);
                    wall(split, face, mx, mz, cx, cz, 0, 0, high);
                    wall(split, face, cx, cz, ex, ez, 0, b, high);
                }
            }
        }
        physical = rotated(faces, turns);
        cells = upper ? physical : rotated(split, turns);
    }

    private static Point bottom(boolean upper, StairShape shape, int x, int z) {
        return point(x, ShallowStairProfile.underside(upper, ShallowStairProfile.run(shape, x, z)), z);
    }

    private static Point point(int x, float y, int z) {
        return new Point(x / 16F, y / 16F, z / 16F);
    }

    private static void tread(List<Surface> faces, int x, int z, int x1, int z1, int y) {
        faces.add(new Surface(Direction.UP, point(x, y, z), point(x, y, z1),
                point(x1, y, z1), point(x1, y, z)));
    }

    private static void wall(List<Surface> faces, Direction face, int x, int z, int ex, int ez,
                             float bottom, float endBottom, float top) {
        Point a = point(x, bottom, z), b = point(ex, endBottom, ez);
        Point c = point(ex, top, ez), d = point(x, top, z);
        boolean reverse = (ex - x) * face.getOffsetZ() - (ez - z) * face.getOffsetX() < 0;
        if (endBottom == top) faces.add(reverse ? new Surface(face, a, d, b) : new Surface(face, a, b, d));
        else faces.add(reverse ? new Surface(face, a, d, c, b) : new Surface(face, a, b, c, d));
    }

    private static List<Surface> rotated(List<Surface> faces, int turns) {
        if (turns == 0) return List.copyOf(faces);
        var result = new ArrayList<Surface>(faces.size());
        for (var surface : faces) {
            Point[] points = surface.points.clone();
            Direction face = surface.face;
            for (int j = 0; j < turns; j++) {
                if (face.getAxis().isHorizontal()) face = face.rotateYClockwise();
                for (int i = 0; i < points.length; i++) {
                    Point p = points[i];
                    points[i] = new Point(1 - p.z(), p.y(), p.x());
                }
            }
            result.add(new Surface(face, points));
        }
        return List.copyOf(result);
    }
}
