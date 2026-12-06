package com.oliver.erydon.client.model;

import com.oliver.erydon.block.EktabronLayout;
import com.oliver.erydon.block.EktabronProfile;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EktabronMeshGeometryTest {
    private static final EktabronMeshGeometry GEOMETRY = new EktabronMeshGeometry();

    @Test void everySavedPieceHasAtlasSafeCellOwnedGeometryAndUnitNormals() {
        int checked = 0;
        for (int part = 0; part < EktabronLayout.PART_COUNT; part++) {
            for (var role : EktabronMeshGeometry.Role.values()) {
                var faces = GEOMETRY.faces(part, role);
                assertFalse(faces.complete().isEmpty(), "A saved piece must not be a renderless outer corner: " + part + "/" + role);
                for (var face : faces.complete()) {
                    assertTrue(face.vertices().size() == 3 || face.vertices().size() == 4);
                    assertNotNull(face.projection());
                    for (var vertex : face.vertices()) {
                        assertTrue(Double.isFinite(vertex.x()) && vertex.x() >= 0 && vertex.x() <= 1);
                        assertTrue(Double.isFinite(vertex.y()) && vertex.y() >= 0 && vertex.y() <= 1);
                        assertTrue(Double.isFinite(vertex.z()) && vertex.z() >= 0 && vertex.z() <= 1);
                        assertEquals(1, vertex.nx() * vertex.nx() + vertex.ny() * vertex.ny() + vertex.nz() * vertex.nz(), 1.e-12);
                        float u = EktabronMeshGeometry.u(face.projection(), vertex);
                        float v = EktabronMeshGeometry.v(face.projection(), vertex);
                        assertTrue(Float.isFinite(u) && u >= 0 && u <= 1, "World projection left the atlas tile");
                        assertTrue(Float.isFinite(v) && v >= 0 && v <= 1, "World projection left the atlas tile");
                    }
                    var a = face.vertices().get(0);
                    var b = face.vertices().get(1);
                    var c = face.vertices().get(2);
                    assertTrue(area(a, b, c) > 0, "Native first triangle collapsed");
                    if (face.vertices().size() == 4) assertTrue(area(b, c, face.vertices().get(3)) > 0, "Native FLIP first triangle collapsed");
                    checked++;
                }
            }
        }
        assertTrue(checked > 10_000);
    }

    @Test void capsPartitionOneCircleWithoutOwnershipOverlapOrGaps() {
        for (int diameter = 1; diameter <= 8; diameter++) {
            double topArea = 0;
            double bottomArea = 0;
            for (var part : EktabronLayout.parts(diameter)) {
                int index = EktabronLayout.partIndex(diameter, part.x(), part.z());
                for (var face : GEOMETRY.faces(index, EktabronMeshGeometry.Role.SINGLE).shell()) {
                    if (face.projection() == Direction.UP && allY(face, 1)) topArea += polygonArea(face);
                    if (face.projection() == Direction.DOWN && allY(face, 0)) bottomArea += polygonArea(face);
                }
            }
            double circleArea = Math.PI * diameter * diameter / 4;
            assertEquals(topArea, bottomArea, .00001, "The two end footprints differ");
            assertEquals(circleArea, topArea, circleArea * .003,
                    "Cell clipping must retain the complete inscribed polygon, including even-diameter edge slivers");
        }
    }

    @Test void carvedRecessesStayBelowUncutLandsAndWithinTheLips() {
        for (int part = 0; part < EktabronLayout.PART_COUNT; part++) {
            var layout = EktabronLayout.part(part);
            double land = layout.diameter() / 2.0 - EktabronProfile.BODY_SETBACK;
            for (var face : GEOMETRY.faces(part, EktabronMeshGeometry.Role.MIDDLE).shell()) {
                assertNotEquals(Direction.UP, face.projection());
                assertNotEquals(Direction.DOWN, face.projection());
                for (var vertex : face.vertices()) {
                    double radius = Math.hypot(vertex.x() + layout.x() - .5, vertex.z() + layout.z() - .5);
                    assertTrue(radius <= land + .000001, "A carved flute became a raised rib");
                    assertTrue(radius >= land - EktabronProfile.GROOVE_DEPTH - .001,
                            "A body face cut farther inward than the authored scoop");
                }
            }
        }
    }

    @Test void bodyPositionsAndNormalsContinueAcrossAllVerticalRoles() {
        for (int part = 0; part < EktabronLayout.PART_COUNT; part++) {
            assertEquals(seam(part, EktabronMeshGeometry.Role.BOTTOM, 1), seam(part, EktabronMeshGeometry.Role.MIDDLE, 0));
            assertEquals(seam(part, EktabronMeshGeometry.Role.MIDDLE, 1), seam(part, EktabronMeshGeometry.Role.TOP, 0));
            assertEquals(seam(part, EktabronMeshGeometry.Role.MIDDLE, 0), seam(part, EktabronMeshGeometry.Role.MIDDLE, 1));
        }
    }

    @Test void onlyStackEndsHaveHorizontalCapsAndLips() {
        int separate = 0, stacked = 0;
        for (int part = 0; part < EktabronLayout.PART_COUNT; part++) {
            var middle = GEOMETRY.faces(part, EktabronMeshGeometry.Role.MIDDLE);
            for (var face : middle.shell()) assertFalse(face.projection().getAxis() == Direction.Axis.Y);
            for (var face : GEOMETRY.faces(part, EktabronMeshGeometry.Role.BOTTOM).shell())
                assertFalse(face.projection() == Direction.UP && allY(face, 1));
            for (var face : GEOMETRY.faces(part, EktabronMeshGeometry.Role.TOP).shell())
                assertFalse(face.projection() == Direction.DOWN && allY(face, 0));
            separate += 3 * GEOMETRY.faces(part, EktabronMeshGeometry.Role.SINGLE).shell().size();
            stacked += GEOMETRY.faces(part, EktabronMeshGeometry.Role.BOTTOM).shell().size()
                    + middle.shell().size() + GEOMETRY.faces(part, EktabronMeshGeometry.Role.TOP).shell().size();
        }
        assertTrue(stacked < separate / 2, "Stacking should share the lips rather than repeating their geometry");
    }

    @Test void optionalClosingFacesStayOnTheCorrectOwningCellBoundary() {
        for (int part = 0; part < EktabronLayout.PART_COUNT; part++) for (var role : EktabronMeshGeometry.Role.values()) {
            var geometry = GEOMETRY.faces(part, role);
            for (int side = 0; side < 4; side++) {
                Direction direction = EktabronMeshGeometry.horizontal(side);
                for (var face : geometry.cuts().get(side)) {
                    assertEquals(direction, face.cullFace());
                    assertEquals(direction, face.projection());
                    for (var vertex : face.vertices()) {
                        double expected = direction.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
                        assertEquals(expected, direction.getAxis() == Direction.Axis.X ? vertex.x() : vertex.z(), 0);
                    }
                }
            }
        }
    }

    private static Set<String> seam(int part, EktabronMeshGeometry.Role role, double y) {
        Set<String> points = new HashSet<>();
        for (var face : GEOMETRY.faces(part, role).shell()) for (var vertex : face.vertices()) {
            if (vertex.y() == y) points.add(face.projection() + "/" + vertex.x() + "/" + vertex.z() + "/"
                    + Math.round(vertex.nx() * 1.e9) + "/" + Math.round(vertex.ny() * 1.e9) + "/" + Math.round(vertex.nz() * 1.e9));
        }
        return points;
    }
    private static boolean allY(EktabronMeshGeometry.Face face, double y) {
        return face.vertices().stream().allMatch(vertex -> vertex.y() == y);
    }
    private static double polygonArea(EktabronMeshGeometry.Face face) {
        double area = 0;
        var vertices = face.vertices();
        for (int i = 0; i < vertices.size(); i++) {
            var a = vertices.get(i); var b = vertices.get((i + 1) % vertices.size());
            area += a.x() * b.z() - b.x() * a.z();
        }
        return Math.abs(area) / 2;
    }
    private static double area(EktabronMeshGeometry.Vertex a, EktabronMeshGeometry.Vertex b, EktabronMeshGeometry.Vertex c) {
        double x = (b.y() - a.y()) * (c.z() - a.z()) - (b.z() - a.z()) * (c.y() - a.y());
        double y = (b.z() - a.z()) * (c.x() - a.x()) - (b.x() - a.x()) * (c.z() - a.z());
        double z = (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
        return x * x + y * y + z * z;
    }
}
