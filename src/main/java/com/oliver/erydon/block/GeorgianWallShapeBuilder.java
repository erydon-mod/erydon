package com.oliver.erydon.block;

import net.minecraft.block.enums.StairShape;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Material-independent interaction profile of a Georgian wall. Local X/Z are
 * model pixels from the block centre. The two courses, the turning and the
 * pier each contribute solid volumes, never separate boxes per mesh face.
 * Build one coordinate grid on a cache miss, including any landing and foot.
 */
final class GeorgianWallShapeBuilder {
    private static final double SILL = 3.25;
    private static final double PIER = 5.86;
    private static final double TOP = 15.03;
    private final List<double[]> boxes = new ArrayList<>();

    VoxelShape bake() {
        return AlcoveVoxelShapes.fromBoxes(boxes, true);
    }

    private void box(double x0, double y0, double z0, double x1, double y1, double z1) {
        boxes.add(new double[]{(8 + x0) / 16, y0 / 16, (8 + z0) / 16,
                (8 + x1) / 16, y1 / 16, (8 + z1) / 16});
    }

    private void square(double radius, double y0, double y1) {
        box(-radius, y0, -radius, radius, y1, radius);
    }

    void sharedLandingBase() {
        square(PIER, -7, 0);
    }

    void pier(int rise, double lift, GeorgianWallPierFooting terrain) {
        double cap = rise + lift;
        square(PIER, rise, rise + 1.84);
        square(5.32, rise + 1.84, rise + 2.68);
        square(4.90, rise + 2.68, rise + 4.01);
        // The four recessed panels have one common solid core. Leave the air in
        // front of each panel selectable, with four projecting corner stiles.
        square(4.43, rise + 4.01, cap + 10.92);
        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 2; z++) {
                box(x == 0 ? -4.90 : 3.20, rise + 4.01, z == 0 ? -4.90 : 3.20,
                        x == 0 ? -3.20 : 4.90, cap + 10.92, z == 0 ? -3.20 : 4.90);
            }
        }
        square(4.90, cap + 10.92, cap + 12.22);
        square(5.24, cap + 12.22, cap + 13.50);
        square(PIER, cap + 13.50, cap + 15.20);
        square(5.13, cap + 15.20, cap + 16);
        if (terrain.rise() != 0 || terrain.highEdge() * 16 < rise) footing(terrain, rise);
    }

    private void footing(GeorgianWallPierFooting terrain, int rise) {
        if (terrain.rise() == 0) {
            square(PIER, terrain.highEdge() * 16, rise);
            return;
        }
        boolean corner = terrain.turn() != StairShape.STRAIGHT;
        int nx = corner || terrain.uphill().getAxis() == Direction.Axis.X ? 8 : 1;
        int nz = corner || terrain.uphill().getAxis() == Direction.Axis.Z ? 8 : 1;
        for (int ix = 0; ix < nx; ix++) {
            double x0 = PIER * (2.0 * ix / nx - 1), x1 = PIER * (2.0 * (ix + 1) / nx - 1);
            for (int iz = 0; iz < nz; iz++) {
                double z0 = PIER * (2.0 * iz / nz - 1), z1 = PIER * (2.0 * (iz + 1) / nz - 1);
                double floor = Math.min(Math.min(height(terrain, x0, z0), height(terrain, x0, z1)),
                        Math.min(height(terrain, x1, z0), height(terrain, x1, z1)));
                if (floor < rise) box(x0, floor, z0, x1, rise, z1);
            }
        }
    }

    private static double height(GeorgianWallPierFooting terrain, double x, double z) {
        return terrain.height((float) (8 + x) / 16, (float) (8 + z) / 16) * 16;
    }

    void centre(int rise, boolean capped, double pitch) {
        if (capped) {
            square(SILL, rise, rise + 1.5);
            square(3, rise + 13.5, rise + TOP);
        }
        new Arm(1, 0).spindle(0, rise, false, pitch);
    }

    void obliques(int mask) {
        for (int bits = mask; bits != 0; bits &= bits - 1) {
            oblique(GeorgianWallOblique.first(bits));
        }
    }

    private void oblique(GeorgianWallOblique arm) {
        var run = new Arm(arm.dx, arm.dz);
        run.courses(0, 0, 0, 0);
        run.spindle(run.length / 2, 0, false, 0);
        run.spindle(run.length, 0, true, 0);
    }

    void levelArm(Direction side, boolean diagonal, int rise, int floor, int closed, int columns, int landings) {
        var run = arm(side, diagonal);
        int bit = diagonal ? GeorgianWallJunction.diagonalBit(side) : GeorgianWallJunction.bit(side);
        boolean column = (columns & bit) != 0;
        if (column) run.length += GeorgianWallJunction.COLUMN_REACH;
        boolean landing = (landings & bit) != 0;
        run.courses(rise, 0, floor, landing ? -7 : 0);
        if (landing) run.strip(8, 24, SILL, -7, 0);
        if (!column && (closed & bit) == 0) run.spindle(run.length, 0, true, -rise / run.length);
    }

    void terminal(Direction side, int floor) {
        var run = arm(side, false);
        run.length += SILL;
        run.courses(0, 0, floor, 0);
        run.spindle(8, 0, false, 0);
    }

    void incline(Direction side, int from, int to, int floor, int closed, boolean supportEnd) {
        var run = arm(side, false);
        run.courses(from, to, floor, to - 8);
        double grade = (to - from) / 8D;
        if ((closed & GeorgianWallJunction.bit(side)) == 0) {
            run.spindle(8, to, true, grade);
        } else if (supportEnd) {
            // A full spindle fits inside an exposed steep rail. Never project
            // a half-spindle into air or insert an upright inside a pier.
            run.spindle(5.5, from + 5.5 * grade, false, grade);
        }
    }

    private Arm arm(Direction side, boolean diagonal) {
        int x = side.getOffsetX(), z = side.getOffsetZ();
        return diagonal ? new Arm(x - z, z + x) : new Arm(x, z);
    }

    private final class Arm {
        private final double x, z;
        private double length;

        Arm(int dx, int dz) {
            double norm = Math.sqrt(dx * dx + dz * dz);
            x = dx / norm;
            z = dz / norm;
            length = 8 * norm;
        }

        // An oriented strip has constant width even on a 2:1 span. Slice only
        // angled or inclined runs. Cardinal flats need no longitudinal steps.
        void strip(double start, double end, double width, double bottom, double top) {
            double u = Math.abs(z) * width, v = Math.abs(x) * width;
            box(Math.min(start * x, end * x) - u, bottom, Math.min(start * z, end * z) - v,
                    Math.max(start * x, end * x) + u, top, Math.max(start * z, end * z) + v);
        }

        void levelCourses(double start, double end) {
            strip(start, end, SILL, 0, 1.30);
            strip(start, end, 2.84, 1.30, 1.50);
            strip(start, end, 2.30, 13.50, 13.93);
            strip(start, end, 3, 13.93, TOP);
        }

        void courses(int from, int to, int floor, int endFloor) {
            if ((x == 0 || z == 0) && from == 0 && to == 0 && floor == 0 && endFloor == 0) {
                levelCourses(0, length);
                return;
            }
            // Half a pitched block uses four longitudinal steps, the same
            // resolution as the previous eight-step full flight. Diagonal
            // rails also step across the horizontal plane.
            int slices = x == 0 || z == 0 ? 4 : 8;
            for (int i = 0; i < slices; i++) {
                double a = (double) i / slices, b = (double) (i + 1) / slices;
                double y0 = from + (to - from) * a, y1 = from + (to - from) * b;
                double low = floor + (endFloor - floor) * (endFloor < floor ? b : a);
                strip(length * a, length * b, SILL, low, Math.max(y0, y1) + 1.50);
                strip(length * a, length * b, 3, Math.min(y0, y1) + 13.50, Math.max(y0, y1) + TOP);
            }
        }

        void spindle(double centre, double y, boolean half, double pitch) {
            // Preserve the waist aperture. Only the shoe and head follow the
            // raking courses. At a boundary the neighbour owns the other half.
            double down = half ? Math.max(pitch, 0) : Math.abs(pitch);
            double up = half ? Math.max(-pitch, 0) : Math.abs(pitch);
            band(centre, half, 2.20, y + 1.5 - down * 2.20, y + 6.44);
            band(centre, half, 1.72, y + 6.44, y + 7.80);
            band(centre, half, 1.27, y + 7.80, y + 12.02);
            band(centre, half, 2.08, y + 12.02, y + 13.50 + up * 2.08);
        }

        private void band(double centre, boolean half, double radius, double y0, double y1) {
            strip(centre - radius, half ? centre : centre + radius, radius, y0, y1);
        }
    }
}
