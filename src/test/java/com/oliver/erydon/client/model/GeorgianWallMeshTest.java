package com.oliver.erydon.client.model;

import com.oliver.erydon.block.GeorgianWallJunction;
import com.oliver.erydon.block.GeorgianWallOblique;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GeorgianWallSlopeResolver.Mode;
import com.oliver.erydon.block.GeorgianWallSlopeResolver.Part;
import com.oliver.erydon.block.GeorgianWallSlopeResolver.Profile;
import com.oliver.erydon.block.GeorgianWallSlopeResolver.Variant;
import com.oliver.erydon.client.model.GeorgianWallMesh.Face;
import com.oliver.erydon.client.model.GeorgianWallMesh.Footing;
import com.oliver.erydon.client.model.GeorgianWallMesh.Layout;
import com.oliver.erydon.client.model.GeorgianWallMesh.Point;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.oliver.erydon.block.GeorgianWallJunction.bit;
import static com.oliver.erydon.client.model.GeorgianWallMesh.build;
import static org.junit.jupiter.api.Assertions.*;

class GeorgianWallMeshTest {
    private static Layout flat(int mask, boolean pier) {
        return new Layout(mask & 255, mask >>> 8, 0, 0, 0, 0, 0, 0, 0, pier, Footing.FLAT);
    }

    private static Layout incline(Mode mode, int mask, boolean pier) {
        return GeorgianWallRenderMeshes.incline(mode, new GeorgianWallJunction.Arms(mask, 0),
                0, 0, pier, GeorgianWallPierFooting.FLAT);
    }

    @Test
    void straightBayReusesThePreparedGeometryAndKeepsTheBoundarySpindles() {
        Layout run = flat(5, false);
        var cache = new GeorgianWallRenderMeshes();
        var prepared = cache.get(run);
        assertSame(prepared, cache.get(flat(5, false)));
        assertNotSame(prepared, new GeorgianWallRenderMeshes().get(run));
        assertEquals(12 * prepared.faces().length, prepared.positions().length);
        for (float coordinate : prepared.positions()) assertTrue(Float.isFinite(coordinate));
        // Two full end piers, three whole and four split balusters. Spacing changes
        // the participating blocks, never the density of the repeating ornament.
        assertEquals(1158, 2 * build(flat(1, true)).size() + 3 * build(run).size());
        assertEquals(270, build(run).size());
        assertEquals(270, prepared.faces().length);
    }

    @Test
    void adjacentPiersShareOneShortTurningWithoutChangingOtherSeams() {
        for (int arms = 1; arms < 16; arms++) {
            var normal = build(flat(arms, true));
            for (int paired = arms; paired != 0; paired = (paired - 1) & arms) {
                var layout = new Layout(arms, 0, 0, 0, 0, 0, 0, 0, 0, true, Footing.FLAT, 0, paired);
                var grid = build(layout);
                assertEquals(normal.size() - 40 * Integer.bitCount(paired), grid.size());
                for (Direction side : Direction.Type.HORIZONTAL) {
                    if ((arms & bit(side)) == 0) continue;
                    int x = side.getOffsetX(), z = side.getOffsetZ();
                    var profile = seam(grid, x, z, 0);
                    if ((paired & bit(side)) == 0) {
                        assertEquals(seam(normal, x, z, 0), profile);
                    } else {
                        int back = bit(side.getOpposite());
                        var other = new Layout(back, 0, 0, 0, 0, 0, 0, 0, 0, true, Footing.FLAT, 0, back);
                        assertEquals(seam(build(other), -x, -z, 0), profile);
                        assertEquals(40, profile.size());
                    }
                }
            }
        }
    }

    @Test
    void theTopRailAndUndersideCoverTheCentreExactlyOnce() {
        for (int mask : new int[]{3, 5, 7, 11, 13, 14, 15}) {
            var mesh = build(flat(mask, false));
            for (double height : new double[]{0, 15.03}) {
                double radius = height == 0 ? 3.25 : 2.65;
                double expected = 4 * radius * radius + Integer.bitCount(mask) * 2 * radius * (8 - radius);
                double area = 0;
                for (Face f : mesh) {
                    if (f.a().y() != height || f.b().y() != height || f.c().y() != height || f.d().y() != height) continue;
                    double signed = ((f.c().z() - f.a().z()) * (f.d().x() - f.b().x())
                            - (f.c().x() - f.a().x()) * (f.d().z() - f.b().z())) / 2;
                    assertTrue(height == 0 ? signed < 0 : signed > 0, "inverted rail at " + mask);
                    area += Math.abs(signed);
                }
                assertEquals(expected, area, 1e-6, "missing or doubled centre at " + mask);
            }
        }
    }

    @Test
    void oppositeFoundationsMeetBelowABranchEvenWithPiersDisabled() {
        for (Direction side : Direction.Type.HORIZONTAL) {
            var mode = new Mode(Part.LOWER, side, Profile.STEEP_45, Variant.REGULAR);
            var mesh = build(incline(mode, bit(side.rotateYClockwise()), false));
            var bed = new HashSet<Point>();
            for (Face f : mesh) {
                for (Point p : List.of(f.a(), f.b(), f.c(), f.d())) {
                    double along = p.x() * side.getOffsetX() + p.z() * side.getOffsetZ();
                    if (Math.abs(along) < 1e-6 && p.y() == -8) bed.add(p);
                }
            }
            assertTrue(bed.size() >= 2, "open slot under " + side);
        }
    }

    @Test
    void everyHorizontalBearingSharesOneCompleteProfileWithTheOppositeEnd() {
        for (int index = 0; index < 16; index++) {
            Direction side = Direction.fromHorizontal(index & 3);
            int x = side.getOffsetX(), z = side.getOffsetZ();
            if (index >= 8) {
                var arm = GeorgianWallOblique.values()[index - 8];
                x = arm.dx;
                z = arm.dz;
            } else if (index >= 4) {
                x += side.rotateYClockwise().getOffsetX();
                z += side.rotateYClockwise().getOffsetZ();
            }
            int end = 1 << index, opposite = 1 << (index ^ 2);
            var reference = seam(build(flat(opposite, false)), -x, -z, 0);
            assertEquals(48, reference.size(), "bearing " + index);
            for (boolean pier : List.of(false, true)) {
                for (int mask : new int[]{end, end | opposite, end | 1 << (index ^ 1)}) {
                    assertTrue(seam(build(flat(mask, pier)), x, z, 0).containsAll(reference), "mask " + mask);
                }
            }
        }
    }

    @Test
    void gradesAndLandingShoesMeetAcrossEveryFourSectionFlight() {
        for (Direction side : Direction.Type.HORIZONTAL) {
            int x = side.getOffsetX(), z = side.getOffsetZ();
            for (Profile profile : List.of(Profile.SHALLOW_27, Profile.STEEP_45)) {
                boolean shallow = profile == Profile.SHALLOW_27;
                Part upper = shallow ? Part.UPPER : Part.LOWER;
                var start = new Mode(Part.LOWER, side, profile, Variant.ONRAMP);
                var finish = new Mode(upper, side, profile, Variant.OFFRAMP);
                var first = build(incline(new Mode(upper, side, profile, Variant.REGULAR), 0, false));
                var second = build(incline(new Mode(Part.LOWER, side, profile, Variant.REGULAR), 0, false));
                assertEquals(seam(first, x, z, 0), seam(second, -x, -z, shallow ? 0 : 16));
                var low = seam(first, -x, -z, 16);
                var high = seam(second, x, z, -16);
                assertEquals(48, low.size());
                assertEquals(48, high.size());
                int tested = 0;
                for (int rails = 0; rails < 256; rails++) {
                    int c = rails & 15;
                    if ((rails >> 4 & (c | c >> 1 | c << 3)) != 0 || (c & bit(side)) != 0) continue;
                    int reversed = (rails & 0x33) << 2 | (rails & 0xcc) >> 2;
                    for (boolean pier : List.of(false, true)) {
                        if (rails == 0 && pier) continue;
                        var entry = incline(start, rails, pier);
                        var exit = incline(finish, reversed, pier);
                        assertTrue(seam(build(entry), x, z, 0).containsAll(low), entry::toString);
                        assertTrue(seam(build(exit), -x, -z, 0).containsAll(high), exit::toString);
                        if (shallow && !pier && rails == bit(side.getOpposite())) {
                            assertEquals(4, entry.rise());
                            assertEquals(-4, exit.rise());
                        }
                    }
                    tested++;
                }
                assertEquals(34, tested);
            }
        }
    }

    @Test
    void shallowArmsMeetThePierAtHalfPitchWhileTheDeckStaysLevel() {
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            for (boolean start : List.of(false, true)) {
                Direction arm = start ? uphill : uphill.getOpposite();
                var mode = new Mode(start ? Part.LOWER : Part.UPPER, uphill, Profile.SHALLOW_27,
                        start ? Variant.ONRAMP : Variant.OFFRAMP);
                var mesh = build(incline(mode, bit(arm.getOpposite()), true));
                // The inner cut is 3 px from the centre, 5 px back from the
                // half-block seam. At 1:2 this is exactly 2.5 px of rise.
                double expected = 15.03 + (start ? 5.5 : -5.5);
                assertTrue(hasRailAt(mesh, arm, expected));
                assertTrue(hasRailAt(mesh, arm.getOpposite(), 15.03));
            }
        }
    }

    private static boolean hasRailAt(List<Face> mesh, Direction side, double y) {
        for (Face face : mesh) {
            for (Point p : List.of(face.a(), face.b(), face.c(), face.d())) {
                double along = p.x() * side.getOffsetX() + p.z() * side.getOffsetZ();
                if (Math.abs(along - 3) < 1e-6 && Math.abs(p.y() - y) < 1e-6) return true;
            }
        }
        return false;
    }

    @Test
    void sharedLandingSoleClosesTheReturnWithoutCoveringTheDeckTwice() {
        for (Direction side : Direction.Type.HORIZONTAL) {
            int down = bit(side), up = bit(side.rotateYClockwise()), deck = bit(side.getOpposite());
            var layout = new Layout(deck, 0, up, down, up | down, 0, 0, deck, 0, true, Footing.FLAT, down);
            double area = 0;
            for (Face f : build(layout)) {
                if (f.a().y() != -7 || f.b().y() != -7 || f.c().y() != -7 || f.d().y() != -7) continue;
                area += Math.abs((f.c().z() - f.a().z()) * (f.d().x() - f.b().x())
                        - (f.c().x() - f.a().x()) * (f.d().z() - f.b().z())) / 2;
            }
            double r = GeorgianWallMesh.FOOT;
            assertEquals(4 * r * r + (24 - r) * 6.5, area, 1e-6);
            var slab = new Footing(-8, -8, -8, -8, -8);
            assertEquals(slab, new Layout(deck, 0, up, down, up | down, 0, 0, deck, 0, true, slab, down).foot());
        }
    }

    @Test
    void everyMixedFlightJunctionKeepsTheSharedSeamOnEachSide() {
        int tested = 0;
        for (int pattern = 0; pattern < 625; pattern++) {
            int packed = 0, count = 0, value = pattern;
            for (int i = 0; i < 4; i++, value /= 5) {
                packed |= (value % 5) << (3 * i);
                if (value % 5 != 0) count++;
            }
            if (count < 2) continue;
            var mode = new Mode(Part.NONE, Direction.NORTH, Profile.NONE, Variant.REGULAR, packed);
            var layout = incline(mode, 0, false);
            var mesh = build(layout);
            for (Direction side : Direction.Type.HORIZONTAL) {
                Mode flight = mode.flight(side);
                if (!flight.isSlope()) continue;
                int x = side.getOffsetX(), z = side.getOffsetZ();
                var expected = seam(build(incline(flight, 0, false)), x, z, 0);
                assertTrue(seam(mesh, x, z, 0).containsAll(expected), layout::toString);
            }
            tested++;
        }
        assertEquals(608, tested);
    }

    // The seam is a plane perpendicular to the run, even on an oblique link.
    // Project both ends onto the same transverse axis, independent of ownership.
    private record Cut(long across, long height) {}

    private static Set<Cut> seam(List<Face> faces, int x, int z, int offset) {
        var seam = new HashSet<Cut>();
        double length = Math.hypot(x, z);
        for (Face face : faces) {
            for (Point p : List.of(face.a(), face.b(), face.c(), face.d())) {
                if (Math.abs(x * (p.x() - 8*x) + z * (p.z() - 8*z)) > 1e-6) continue;
                double across = (p.x() * z - p.z() * x) / length;
                if (Math.abs(across) > 3.250001) continue;
                seam.add(new Cut(Math.round(across * 1e5), Math.round((p.y() + offset) * 1e5)));
            }
        }
        return seam;
    }
}
