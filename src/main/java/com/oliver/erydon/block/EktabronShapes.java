package com.oliver.erydon.block;

import com.oliver.erydon.block.EktabronProfile.Point;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.stream.IntStream;

/** Conservative footprints of the actual fluted polygons, shared by all stones and wet states. */
final class EktabronShapes {
    private static final int GRID = 64;
    private static final double EPS = 1e-8;
    private static final double[] COORDINATES = IntStream.rangeClosed(0, GRID).mapToDouble(i -> i / (double) GRID).toArray();
    private static final int[] FULL_LIGHT_FACES = buildLightFaces();

    private EktabronShapes() {}

    static int lightBlockedFaces(int part, EktabronBlock.Section section) {
        int faces = FULL_LIGHT_FACES[part];
        if (faces == StoneLightOcclusion.ALL_FACES) return faces;
        int caps = (section.top() ? StoneLightOcclusion.bit(Direction.UP) : 0)
                | (section.bottom() ? StoneLightOcclusion.bit(Direction.DOWN) : 0);
        return faces & caps;
    }

    private static int[] buildLightFaces() {
        int[] faces = new int[EktabronLayout.PART_COUNT];
        for (int diameter = EktabronLayout.MIN_DIAMETER; diameter <= EktabronLayout.MAX_DIAMETER; diameter++) {
            var contour = EktabronProfile.contour(diameter);
            double bodyRadiusSquared = innerRadiusSquared(contour.body());
            double lipRadiusSquared = innerRadiusSquared(contour.outer());
            for (var part : EktabronLayout.parts(diameter)) {
                double x = Math.abs(part.x()) + .5;
                double z = Math.abs(part.z()) + .5;
                double cornerRadiusSquared = x * x + z * z;
                int index = EktabronLayout.partIndex(diameter, part.x(), part.z());
                if (cornerRadiusSquared <= bodyRadiusSquared + EPS) {
                    faces[index] = StoneLightOcclusion.ALL_FACES;
                } else if (cornerRadiusSquared <= lipRadiusSquared + EPS) {
                    faces[index] = StoneLightOcclusion.bit(Direction.UP) | StoneLightOcclusion.bit(Direction.DOWN);
                }
            }
        }
        return faces;
    }

    // The largest circle inside the authored polygon establishes which square cells it fills.
    // The conservative interaction raster can touch a corner that the stone mesh leaves empty.
    private static double innerRadiusSquared(List<Point> polygon) {
        double radiusSquared = Double.POSITIVE_INFINITY;
        Point previous = polygon.get(polygon.size() - 1);
        for (Point next : polygon) {
            double x = previous.x() - .5;
            double z = previous.z() - .5;
            double dx = next.x() - previous.x();
            double dz = next.z() - previous.z();
            double t = Math.max(0, Math.min(1, -(x * dx + z * dz) / (dx * dx + dz * dz)));
            double nearestX = x + t * dx;
            double nearestZ = z + t * dz;
            radiusSquared = Math.min(radiusSquared, nearestX * nearestX + nearestZ * nearestZ);
            previous = next;
        }
        return radiusSquared;
    }

    static VoxelShape[][] build() {
        var sections = EktabronBlock.Section.values();
        var shapes = new VoxelShape[EktabronLayout.PART_COUNT][sections.length];
        for (int d = EktabronLayout.MIN_DIAMETER; d <= EktabronLayout.MAX_DIAMETER; d++) {
            var profile = EktabronProfile.contour(d);
            BitSet[] body = rasterize(profile.body(), d);
            BitSet[] lip = rasterize(profile.outer(), d);
            for (var part : EktabronLayout.parts(d)) {
                int index = EktabronLayout.partIndex(d, part.x(), part.z());
                int x0 = (part.x() + d / 2) * GRID, z0 = (part.z() + d / 2) * GRID;
                boolean full = true;
                for (int x = x0; full && x < x0 + GRID; x++) full = body[x].nextClearBit(z0) >= z0 + GRID;
                if (full) {
                    Arrays.fill(shapes[index], VoxelShapes.fullCube());
                    continue;
                }
                for (var section : sections) {
                    shapes[index][section.ordinal()] = cell(body, lip, x0, z0, section);
                }
            }
        }
        return shapes;
    }

    private static VoxelShape cell(BitSet[] body, BitSet[] lip, int x0, int z0, EktabronBlock.Section section) {
        double h = EktabronProfile.LIP_HEIGHT;
        double[] y = switch (section) {
            case SINGLE -> new double[]{0, h, 1 - h, 1};
            case BOTTOM -> new double[]{0, h, 1};
            case MIDDLE -> new double[]{0, 1};
            case TOP -> new double[]{0, 1 - h, 1};
        };
        int layers = y.length - 1;
        var cells = new BitSetVoxelSet(GRID, layers, GRID);
        for (int level = 0; level < layers; level++) {
            boolean isLip = (level == 0 && section.bottom()) || (level == layers - 1 && section.top());
            BitSet[] rows = isLip ? lip : body;
            for (int x = 0; x < GRID; x++) {
                BitSet row = rows[x0 + x];
                for (int z = row.nextSetBit(z0); z >= 0 && z < z0 + GRID; z = row.nextSetBit(z + 1)) {
                    cells.set(x, level, z - z0);
                }
            }
        }
        return AlcoveVoxelShapes.fromGrid(cells, COORDINATES, y, COORDINATES);
    }

    /** Fill every interior interval on each scanline, then include cells crossed by its polygon edges. */
    private static BitSet[] rasterize(List<Point> polygon, int diameter) {
        int offset = diameter / 2 * GRID;
        int width = 2 * offset + GRID;
        BitSet[] rows = new BitSet[width];
        double[] crossings = new double[polygon.size()];
        for (int x = 0; x < width; x++) {
            BitSet row = rows[x] = new BitSet(width);
            double middle = x + .5;
            int count = 0;
            Point previous = polygon.get(polygon.size() - 1);
            for (Point next : polygon) {
                double ax = previous.x() * GRID + offset, az = previous.z() * GRID + offset;
                double bx = next.x() * GRID + offset, bz = next.z() * GRID + offset;
                previous = next;
                if (ax > bx) {
                    double t = ax; ax = bx; bx = t;
                    t = az; az = bz; bz = t;
                }
                if (bx <= x + EPS || ax >= x + 1 - EPS) continue;
                if (bx - ax < EPS) {
                    fill(row, az, bz, width);
                    continue;
                }
                double slope = (bz - az) / (bx - ax);
                if (ax <= middle && middle < bx) crossings[count++] = az + (middle - ax) * slope;
                double start = az + (Math.max(x, ax) - ax) * slope;
                double end = az + (Math.min(x + 1, bx) - ax) * slope;
                fill(row, start, end, width);
            }
            Arrays.sort(crossings, 0, count);
            for (int i = 0; i + 1 < count; i += 2) fill(row, crossings[i], crossings[i + 1], width);
        }
        return rows;
    }

    private static void fill(BitSet row, double a, double b, int width) {
        int start = Math.max(0, (int) Math.floor(Math.min(a, b) + EPS));
        int end = Math.min(width, (int) Math.ceil(Math.max(a, b) - EPS));
        if (end > start) row.set(start, end);
    }
}
