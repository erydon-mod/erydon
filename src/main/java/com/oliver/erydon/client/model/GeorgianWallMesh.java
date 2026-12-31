package com.oliver.erydon.client.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Bath Terrace. Coordinates are model pixels relative to the centre of the owner cell.
 * No materials, world objects or sprites enter this builder. A layout describes exactly
 * one placed wall, including both halves of a through run or all arms of a landing.
 */
final class GeorgianWallMesh {
    static final double FOOT = 5.86;
    private static final double EPS = 1e-7;
    private static final double BEVEL = Math.sqrt(2) - 1;

    // Cardinal bits use Direction.getHorizontal() (S W N E), then clockwise diagonals.
    // The 2:1 mask uses GeorgianWallOblique.ordinal(). Rising/falling ends change level
    // by half a block. A full flight has an 8 px deep foundation below the sill.
    record Layout(int level, int oblique, int ascending, int descending, int foundation,
                  int columns, int closed, int landing, int rise, boolean pier, Footing foot, int shallow, int pairedPiers) {
        Layout {
            // On a shared landing, close the slot between the returning foundations
            // and the level deck. Keep the real plane of any slab or stair support.
            if (pier && landing != 0 && !axial(foundation) && foot.equals(Footing.FLAT)) {
                foot = Footing.LANDING;
            }
        }

        Layout(int level, int oblique, int ascending, int descending, int foundation,
               int columns, int closed, int landing, int rise, boolean pier, Footing foot, int shallow) {
            this(level, oblique, ascending, descending, foundation, columns, closed, landing, rise, pier, foot, shallow, 0);
        }

        Layout(int level, int oblique, int ascending, int descending, int foundation,
               int columns, int closed, int landing, int rise, boolean pier, Footing foot) {
            this(level, oblique, ascending, descending, foundation, columns, closed, landing, rise, pier, foot, 0);
        }

        int arms() { return level | ascending | descending; }
    }

    record Footing(double sw, double se, double ne, double nw, double middle) {
        static final Footing LANDING = new Footing(-7, -7, -7, -7, -7);
        static final Footing FLAT = new Footing(0, 0, 0, 0, 0);
    }

    record Point(double x, double y, double z) {}
    record Face(Point a, Point b, Point c, Point d) {}

    // Height, half width and optional clipping of square corners. Eight real sides
    // take the place of overlapping crossed slices. Horizontal bands share an edge.
    private static final double[][] VASE = {
            {1.5, 2.2, .26}, {2.38, 2.2, .26}, {2.80, 1.34, .26},
            {3.40, 1.18}, {4.10, 1.96}, {5.04, 2.09}, {6.44, 1.72}, {8.54, 1.02},
            {10.31, .91}, {10.64, 1.27}, {11.10, 1.27}, {11.27, .96}, {12.02, 1.12},
            {12.85, 2.08, .26}, {13.5, 2.08, .26}
    };
    // Less than 4.3 px of daylight remains between adjacent pier bases. Keep
    // the shoe, bowl, neck and collar there with a six-sided turning. Both
    // owners see the same two pier markers and meet at the same ring heights.
    private static final double[][] SHORT_VASE = {
            VASE[0], VASE[1], VASE[3], VASE[5], VASE[6], VASE[8],
            VASE[9], VASE[10], VASE[12], VASE[13], VASE[14]
    };
    private static final double[][] PLINTH = {{0, FOOT}, {1.34, FOOT}, {1.84, 5.32}, {2.42, 5.32}, {2.68, 4.9}};
    private static final double[][] CAP = {{12.22, 4.9}, {12.52, 5.24}, {13.1, 5.24}, {13.1, 4.93},
            {13.5, 4.93}, {14.25, FOOT}, {15.20, FOOT}, {15.20, 5.13}, {16, 4.56}};
    private static final double[][] SILL = {{0, 3.25}, {.88, 3.25}, {1.3, 2.84}, {1.5, 2.84}};
    private static final double[][] HAND = {{13.5, 2.3}, {13.93, 2.3}, {14.23, 3}, {14.76, 3}, {15.03, 2.65}};

    private final Layout layout;
    private final List<Face> faces = new ArrayList<>(256);
    private final List<Arm> arms = new ArrayList<>(4);
    private boolean mitre;
    private boolean levelDeck;

    static List<Face> build(Layout layout) {
        var mesh = new GeorgianWallMesh(layout);
        mesh.construct();
        return mesh.faces;
    }

    private GeorgianWallMesh(Layout layout) {
        this.layout = layout;
    }

    private void quad(Point a, Point b, Point c, Point d) {
        faces.add(new Face(a, b, c, d));
    }

    private void triangle(Point a, Point b, Point c) {
        quad(a, b, c, c);
    }

    private void band(Point[] lower, Point[] upper, boolean open) {
        for (int i = 0; i < lower.length - (open ? 1 : 0); i++) {
            int j = (i + 1) % lower.length;
            quad(lower[i], lower[j], upper[j], upper[i]);
        }
    }

    // Along is measured outwards, across towards the counter-clockwise side.
    private record Arm(double x, double z, double length, int start, int end, int bottom, boolean longSpan,
                       boolean close, boolean stub, boolean filler, boolean compact) {
        Point at(double along, double across, double y) {
            return new Point(x * along + z * across, y, z * along - x * across);
        }
        double angle() { return Math.atan2(x, z); }
        double slope() { return (end - start) / length; }
    }

    // At a bend the exposed corners of a square shoe would project past the inside
    // of the handrail. Use a centred octagon, independent of arm enumeration order.
    private static final Arm HUB = new Arm(0, 1, 0, 0, 0, 0, false, false, false, false, false);
    private static final int[] DX = {0, -1, 0, 1, -1, -1, 1, 1, 1, 2, -1, -2, -1, 2, 1, -2};
    private static final int[] DZ = {1, 0, -1, 0, 1, -1, -1, 1, -2, 1, 2, -1, -2, -1, 2, 1};

    private static boolean axial(int mask) {
        return (mask & ~5) == 0 || (mask & ~10) == 0;
    }

    private void spur(Arm arm, double[][] profile) {
        Point[] end = section(arm, null, null, profile, true);
        Point[] start = new Point[end.length];
        int n = profile.length;
        // At a ridge the foundations must meet on the same vertical plane.
        // Recessing both ends here would leave a slot underneath the post.
        boolean foundation = profile == SILL && floor() < 0;
        double t = foundation ? 0 : layout.pier ? 3 : .65;
        for (int i = 0; i < n; i++) {
            boolean bed = i == 0 && profile == SILL;
            double from = bed ? floor() : arm.start;
            double to = bed ? arm.bottom : arm.end;
            double y = profile[i][0] + from + t * (to - from) / arm.length;
            // The joint narrows inside the landing. Splay the bed into the
            // support where a rising return and the deck share the same floor.
            if (bed && from == to) y += .45;
            double w = profile[i][1] - (layout.pier && t > 0 ? 0 : .34);
            start[i] = arm.at(t, w, y);
            start[2*n-i-1] = arm.at(t, -w, y);
        }
        strip(start, end);
        if (arm.close) seal(end);
        // Opposite foundations meet edge-for-edge at t=0.
        int axis = arm.x == 0 ? 5 : 10;
        if (foundation && (layout.foundation & axis) == axis && layout.rise == 0 && layout.shallow == 0) return;
        for (int i = 0; i < n-1; i++) {
            quad(start[i], start[2*n-1-i], start[2*n-2-i], start[i+1]);
        }
    }

    private void construct() {
        int mask = layout.arms() | layout.oblique << 8;
        for (int bits = mask; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            int bit = 1 << i;
            int end = (layout.ascending & bit) != 0 ? 8 : (layout.descending & bit) != 0 ? -8 : 0;
            int bottom = (layout.landing & bit) != 0 ? -7 : (layout.foundation & bit) != 0 ? end - 8 : end;
            double norm = Math.hypot(DX[i], DZ[i]);
            boolean column = (layout.columns & bit) != 0;
            // A pier can take rails at two different heights. Continue the
            // shallow pitch right into the stone, keeping the deck side level.
            int start = (layout.shallow & bit) != 0 ? end / 2 : layout.rise;
            Arm arm = new Arm(DX[i] / norm, DZ[i] / norm, norm * 8 + (column ? 5 : 0),
                    start, end, bottom, i >= 8, column || (layout.closed & bit) != 0, false,
                    (layout.landing & bit) != 0, (layout.pairedPiers & bit) != 0);
            arms.add(arm);
            if (arm.close && !layout.pier && end > 0 && layout.descending != 0) {
                // Keep a whole terminal baluster just inside an exposed flight end.
                double grade = arm.slope();
                spindle(arm, 5.5, layout.rise + 5.5 * grade, grade, false);
            }
        }
        // A landing with non-collinear pitches cannot be mitred in a horizontal
        // plane. Keep the level run and seat each pitched return in its central
        // capital, so the outside edge never twists around an acute inside cut.
        int spine = layout.foundation;
        boolean through = (spine == 5 || spine == 10) && layout.rise != 0;
        if ((layout.ascending | layout.descending) != 0 && !axial(mask)) {
            var pitched = new ArrayList<Arm>();
            for (Arm arm : arms) {
                boolean axialArm = spine == 5 ? arm.x == 0 : arm.z == 0;
                if (through ? !axialArm : arm.end != layout.rise) pitched.add(arm);
            }
            arms.removeAll(pitched);
            for (Arm arm : pitched) {
                if (!arm.close) spindle(arm, arm.length, arm.end, arm.slope(), true);
                if (arm.filler) landing(arm);
                spur(arm, SILL);
                spur(arm, HAND);
            }
            // The descending arm carries the deep foundation. A level return
            // keeps its flat underside, including at the inside of a corner.
            levelDeck = !through && !arms.isEmpty();
        }
        if (layout.pier) pier();
        if (arms.isEmpty()) {
            if (layout.pier) return;
            // An isolated baluster needs a finished plinth and capital on every side.
            for (double[][] profile : new double[][][]{SILL, HAND}) {
                Point[] bottom = square(profile[0][1], profile == SILL ? floor() : layout.rise + profile[0][0]);
                quad(bottom[3], bottom[2], bottom[1], bottom[0]);
                Point[] top = moulding(profile, bottom, layout.rise);
                quad(top[0], top[1], top[2], top[3]);
            }
            spindle(HUB, 0, layout.rise, 0, false);
            return;
        }
        if (arms.size() == 1 && !layout.pier) {
            Arm arm = arms.get(0);
            // An unconnected foot or head of a flight retains its landing post.
            boolean stub = axial(mask) && (layout.ascending | layout.descending) != 0 && layout.level == 0;
            arms.add(new Arm(-arm.x, -arm.z, stub ? 11.25 : 3.25, 0, 0, 0, false, true, stub, false, false));
        }
        arms.sort(Comparator.comparingDouble(Arm::angle));
        // Ordinary pier arms can stop inside the stone. Acute pairs intersect beyond
        // the pier and need the same mitre as a free balustrade.
        mitre = !layout.pier;
        for (int i = 1; i <= arms.size() && arms.size() > 1; i++) {
            Arm a = arms.get(i - 1), b = arms.get(i % arms.size());
            if (a.x * b.x + a.z * b.z > EPS) mitre = true;
        }
        Arm first = arms.get(0);
        Arm last = arms.get(arms.size() - 1);
        boolean straight = arms.size() == 2 && Math.abs(first.x + last.x) < EPS && Math.abs(first.z + last.z) < EPS;
        boolean continuous = straight && Math.abs(first.slope() + last.slope()) < EPS;
        if (!layout.pier) {
            if (!straight) spindle(HUB, 0, layout.rise, 0, false);
            else if (continuous) spindle(first, 0, layout.rise, first.slope(), false);
            else {
                // A change of pitch cuts through the centre of the post. The two
                // halves stay plumb and each shoe follows its own length of rail.
                spindle(first, 0, layout.rise, -last.slope(), true);
                spindle(last, 0, layout.rise, -first.slope(), true);
            }
        }
        if (mitre && !straight) {
            centre(SILL);
            centre(HAND);
        }
        for (int i = 0; i < arms.size(); i++) {
            Arm arm = arms.get(i);
            Arm prev = arms.get((i + arms.size() - 1) % arms.size());
            Arm next = arms.get((i + 1) % arms.size());
            if (arm.longSpan) spindle(arm, arm.length / 2, 0, 0, false);
            if (arm.stub) spindle(arm, 8, 0, 0, false);
            if (!arm.close) spindle(arm, arm.length, arm.end, arm.slope(), true);
            if (arm.filler) landing(arm);
            // Straight, constant grade rails have no centre cut, even with a terminal cap.
            if (!layout.pier && continuous && first.bottom + last.bottom == 2 * floor()) {
                if (i == 0) {
                    bridge(first, last, SILL);
                    bridge(first, last, HAND);
                }
            } else {
                rail(arm, prev, next, SILL);
                rail(arm, prev, next, HAND);
            }
        }
    }

    // The spindle stays plumb on stairs. Only its shoe and head follow the pitch.
    // A halfway spindle is cut on its true centre plane, never stretched or duplicated.
    private void spindle(Arm arm, double t, double offset, double grade, boolean half) {
        boolean compact = half && arm.compact;
        Point[] previous = null;
        for (double[] ring : compact ? SHORT_VASE : VASE) {
            double y = ring[0], r = ring[1], s = arm != HUB && ring.length == 3 ? r - ring[2] : r * BEVEL;
            double blend = Math.max(0, 1 - Math.min(y - 1.5, 13.5 - y) / 3.5);
            double[][] outline = compact
                    ? new double[][]{{r, 0}, {s, -r}, {-s, -r}, {-r, 0}}
                    : half
                    ? new double[][]{{r, 0}, {r, -s}, {s, -r}, {-s, -r}, {-r, -s}, {-r, 0}}
                    : new double[][]{{-s,r}, {s,r}, {r,s}, {r,-s}, {s,-r}, {-s,-r}, {-r,-s}, {-r,s}};
            Point[] current = new Point[outline.length];
            for (int i = 0; i < current.length; i++) {
                double along = outline[i][1];
                current[i] = arm.at(t + along, outline[i][0], offset + y + grade * along * blend);
            }
            if (previous != null) band(previous, current, half);
            previous = current;
        }
    }

    private void pier() {
        int base = layout.rise;
        // Keep the crown above the highest rail where it exits the shaft.
        int lift = (layout.shallow & layout.ascending) != 0 ? 7 : layout.ascending != 0 ? 6 : 0;
        double cap = base + (base != 0 ? 3 : lift);
        Footing foot = layout.foot;
        Point[] lower = square(FOOT, base);
        double[] heights = {foot.sw, foot.se, foot.ne, foot.nw};
        for (int i = 0; i < lower.length; i++) {
            Point p = lower[i];
            lower[i] = new Point(p.x, Math.min(base, heights[i]), p.z);
        }
        if (Math.abs(lower[0].y + lower[2].y - lower[1].y - lower[3].y) < EPS) {
            quad(lower[3], lower[2], lower[1], lower[0]);
        } else {
            // The sole folds along the same diagonal as the underlying stair or glazing.
            int a = Math.abs((lower[0].y + lower[2].y) * .5 - Math.min(foot.middle, base)) < EPS ? 0 : 1;
            triangle(lower[a], lower[(a + 3) % 4], lower[a + 2]);
            triangle(lower[a], lower[a + 2], lower[a + 1]);
        }
        moulding(PLINTH, lower, base);
        for (int i = 0; i < 4; i++) {
            Arm side = new Arm(DX[i], DZ[i], 0, 0, 0, 0, false, false, false, false, false);
            Point[] outer = panel(side, 4.9, base + 2.68, cap + 12.22, 4.9);
            Point[] border = panel(side, 3.67, base + 3.54, cap + 11.39, 4.9);
            Point[] inner = panel(side, 3.20, base + 4.01, cap + 10.92, 4.43);
            band(outer, border, false);
            band(border, inner, false);
            quad(inner[0], inner[1], inner[2], inner[3]);
        }
        Point[] top = moulding(CAP, square(CAP[0][1], cap + CAP[0][0]), cap);
        quad(top[0], top[1], top[2], top[3]);
    }

    private Point[] moulding(double[][] profile, Point[] ring, double rise) {
        for (int i = 1; i < profile.length; i++) {
            Point[] next = square(profile[i][1], rise + profile[i][0]);
            band(ring, next, false);
            ring = next;
        }
        return ring;
    }

    private static Point[] square(double r, double y) {
        return new Point[]{new Point(-r,y,r), new Point(r,y,r), new Point(r,y,-r), new Point(-r,y,-r)};
    }

    private static Point[] panel(Arm side, double w, double y, double top, double depth) {
        return new Point[]{side.at(depth,-w,y), side.at(depth,w,y), side.at(depth,w,top), side.at(depth,-w,top)};
    }

    private int floor() {
        if (levelDeck) return layout.landing == 0 ? 0 : -7;
        // At a straight shallow entrance the flight meets the level paving
        // exactly at the block boundary, with no step beneath the first shoe.
        if (layout.rise == 4 && Integer.bitCount(layout.foundation) == 1) return 0;
        return layout.rise - (layout.foundation != 0 && (layout.ascending == 0 || layout.descending != 0
                || layout.rise != 0) ? 8 : 0);
    }

    // Intersect the two offset outlines on their angle bisector. Opposite cuts use
    // the same distance and elevation, including the inner return of a T or cross.
    private double cut(Arm arm, Arm other, double r, int sign) {
        // A high landing can project beneath a pier. Start its two perpendicular
        // beds at their common corner so their exposed undersides never overlap.
        if (!mitre) return layout.landing == 0 ? 3 : Math.max(3, r);
        double cosine = arm.x * other.x + arm.z * other.z;
        double sine = (arm.z * other.x - arm.x * other.z) * sign;
        return Math.max(-r, r * sine / (1 - cosine));
    }

    private Point[] section(Arm arm, Arm prev, Arm next, double[][] profile, boolean outer) {
        int n = profile.length;
        Point[] points = new Point[2 * n];
        for (int i = 0; i < n; i++) {
            double r = profile[i][1], y = profile[i][0];
            for (int sign : new int[]{1,-1}) {
                Arm adjacent = sign > 0 ? next : prev;
                double t = outer ? arm.length : cut(arm, adjacent, r, sign);
                double initial = y == 0 ? floor() : arm.start;
                double end = y == 0 ? arm.bottom : arm.end;
                double height = outer ? end : !mitre ? initial + (end - initial) * t / arm.length : initial;
                points[sign > 0 ? i : 2 * n - i - 1] = arm.at(t, sign * r, y + height);
            }
        }
        return points;
    }

    /** The end cuts enclose a polygon at a tee or cross. Cover it on both sides.
     * Bevel a long outside mitre rather than leaving a spike behind an acute turn. */
    private void centre(double[][] profile) {
        var top = new ArrayList<Point>();
        var bottom = new ArrayList<Point>();
        int n = profile.length;
        for (int i = 0; i < arms.size(); i++) {
            Arm a = arms.get(i), b = arms.get((i+1) % arms.size());
            Point[] first = section(a, b, b, profile, false);
            Point[] second = section(b, a, a, profile, false);
            top.add(first[n-1]);
            bottom.add(first[0]);
            if (Math.abs(first[0].x - second[2*n-1].x) + Math.abs(first[0].z - second[2*n-1].z) < EPS) continue;
            for (int k = 0; k < n-1; k++) {
                quad(first[k], second[2*n-1-k], second[2*n-2-k], first[k+1]);
            }
            top.add(second[n]);
            bottom.add(second[2*n-1]);
        }
        polygon(top);
        java.util.Collections.reverse(bottom);
        underside(bottom);
    }

    private void polygon(List<Point> vertices) {
        for (int i = 1; i+1 < vertices.size(); i += 2) {
            Point c = vertices.get(i+1);
            quad(vertices.get(0), vertices.get(i), c, i+2 < vertices.size() ? vertices.get(i+2) : c);
        }
    }

    private boolean onSole(List<Point> rim) {
        Footing f = layout.foot;
        // Footing heights come from the game's single-precision stair samples.
        if (Math.abs(f.sw + f.ne - f.nw - f.se) > 1e-5) return false;
        for (Point p : rim) {
            double y = f.middle + ((f.se - f.sw) * p.x + (f.sw - f.nw) * p.z) / (2 * FOOT);
            if (Math.abs(y - p.y) > 1e-5) return false;
        }
        return true;
    }

    private void underside(List<Point> rim) {
        if (!layout.pier || !onSole(rim)) {
            polygon(rim);
            return;
        }
        // Remove the footprint once. This also splits the underside of a diagonal
        // sill exactly at the corner of the square sole.
        for (int edge = 0; edge < 4 && !rim.isEmpty(); edge++) {
            var outside = new ArrayList<Point>();
            var inside = new ArrayList<Point>();
            Point a = rim.get(rim.size()-1);
            double da = a.x * DX[edge] + a.z * DZ[edge] - FOOT;
            for (Point b : rim) {
                double db = b.x * DX[edge] + b.z * DZ[edge] - FOOT;
                if (da * db < 0) {
                    double f = da / (da - db);
                    Point p = new Point(a.x + f*(b.x-a.x), a.y + f*(b.y-a.y), a.z + f*(b.z-a.z));
                    inside.add(p);
                    outside.add(p);
                }
                if (db <= 0) inside.add(b);
                if (db >= 0) outside.add(b);
                a = b;
                da = db;
            }
            polygon(outside);
            rim = inside;
        }
    }

    private void rail(Arm arm, Arm prev, Arm next, double[][] profile) {
        Point[] inner = section(arm, prev, next, profile, false);
        Point[] outer = section(arm, prev, next, profile, true);
        strip(inner, outer);
        if (!mitre && profile == SILL && inner[0].y < layout.rise) {
            // The shoe of the pier can sit above a descending run on a folded stair.
            int n = inner.length;
            quad(inner[0], inner[n-1], inner[n-2], inner[1]);
        }
        if (arm.close) seal(outer);
    }

    private void bridge(Arm a, Arm b, double[][] profile) {
        Point[] end = section(a, null, null, profile, true);
        Point[] start = section(b, null, null, profile, true);
        if (a.close) seal(end);
        if (b.close) seal(start);
        for (int i = 0; i < start.length / 2; i++) {
            int j = start.length - i - 1;
            Point swap = start[i];
            start[i] = start[j];
            start[j] = swap;
        }
        strip(start, end);
    }

    private void strip(Point[] start, Point[] end) {
        for (int i = 0; i < start.length; i++) {
            int j = (i + 1) % start.length;
            if (j == 0 && layout.pier && start[i].y <= layout.rise) {
                underside(List.of(start[i], start[j], end[j], end[i]));
            } else {
                quad(start[i], start[j], end[j], end[i]);
            }
        }
    }

    private void seal(Point[] rim) {
        int n = rim.length;
        for (int i = 0; i < n / 2 - 1; i++) {
            quad(rim[n-1-i], rim[i], rim[i+1], rim[n-2-i]);
        }
    }

    private void landing(Arm arm) {
        // The next shallow half-step is below the flat deck. Fill underneath,
        // without a second upper face coincident with the adjoining level sill.
        Point[] a = panel(arm, 3.25, -7, 0, 8);
        Point[] b = panel(arm, 3.25, -7, 0, 24);
        for (int i : new int[]{0,1,3}) {
            int j = (i+1)%4;
            quad(a[i], a[j], b[j], b[i]);
        }
        quad(b[0], b[1], b[2], b[3]);
        quad(b[3], b[2], a[2], a[3]);
    }
}
