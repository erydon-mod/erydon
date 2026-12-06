package com.oliver.erydon.client.model;

import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SlopeVerticalLayerGeometryTest {
    @Test
    void everyPairIsAClosedMeshWithoutInternalFaces() {
        for (Direction corner : new Direction[]{Direction.NORTH, Direction.EAST}) {
            for (int first = 0; first <= 8; first++) {
                for (int second = 0; second <= 8; second++) {
                    var geometry = SlopeVerticalLayerGeometry.of(corner, first, second);
                    assertSame(geometry, SlopeVerticalLayerGeometry.of(corner, first, second));
                    int expectedFaces = first + second == 0 ? 0
                            : first == second ? 6 : first * second == 0 ? 5 : 8;
                    assertEquals(expectedFaces, geometry.quads.size());
                    assertEquals(expectedFaces, geometry.surfaces.size());
                    assertEquals((first + second) / 16.0, signedVolume(geometry), 0.000001);
                    var risers = geometry.surfaces.stream().filter(SynapheiaSlopeConnections.Surface::sloped).toList();
                    assertEquals(first == second ? 0 : 1, risers.size());
                    for (var riser : risers) {
                        float low = 1, high = 0;
                        for (var vertex : riser.points) {
                            low = Math.min(low, vertex.y());
                            high = Math.max(high, vertex.y());
                        }
                        assertEquals(Math.min(first, second) / 8.0F, low);
                        assertEquals(Math.max(first, second) / 8.0F, high);
                    }
                }
            }
        }
    }

    @Test
    void fullCubeSharesItsSixFacesAcrossBothDiagonals() {
        var cube = SlopeVerticalLayerGeometry.of(Direction.NORTH, 8, 8);
        assertSame(cube, SlopeVerticalLayerGeometry.of(Direction.EAST, 8, 8));
        Set<Direction> boundaryFaces = EnumSet.noneOf(Direction.class);
        for (var quad : cube.quads) {
            assertEquals(quad.face(), quad.cullFace());
            assertTrue(boundaryFaces.add(quad.cullFace()));
        }
        assertEquals(EnumSet.allOf(Direction.class), boundaryFaces);
    }

    @Test
    void trimmedCapsAndSidesRetainWorldPhaseAndSafeBounds() {
        for (Direction corner : new Direction[]{Direction.NORTH, Direction.EAST}) {
            for (var quad : SlopeVerticalLayerGeometry.of(corner, 2, 7).quads) {
                boolean triangle = quad.third().vertex().equals(quad.fourth().vertex());
                for (int index = 0; index < (triangle ? 3 : 4); index++) {
                    var cell = quad.vertex(index);
                    var vertex = cell.vertex();
                    float expectedU = switch (quad.face()) {
                        case WEST -> vertex.z();
                        case EAST -> 1 - vertex.z();
                        case NORTH -> 1 - vertex.x();
                        default -> vertex.x();
                    };
                    float expectedV = switch (quad.face()) {
                        case UP -> vertex.z();
                        case DOWN -> 1 - vertex.z();
                        default -> 1 - vertex.y();
                    };
                    assertEquals(expectedU, cell.localS());
                    assertEquals(expectedV, cell.localT());
                }
                assertStableTextureBounds(quad, true);
                assertStableTextureBounds(quad, false);
            }
        }
    }

    private static double signedVolume(SlopeVerticalLayerGeometry geometry) {
        double measure = 0;
        for (var quad : geometry.quads) {
            var a = quad.first().vertex();
            var c = quad.third().vertex();
            measure += determinant(a, quad.second().vertex(), c) + determinant(a, c, quad.fourth().vertex());
        }
        return measure / 6;
    }

    private static double determinant(SpiralStairCtmGeometry.Vertex a, SpiralStairCtmGeometry.Vertex b,
                                      SpiralStairCtmGeometry.Vertex c) {
        return a.x() * (b.y() * c.z() - b.z() * c.y())
                + a.y() * (b.z() * c.x() - b.x() * c.z())
                + a.z() * (b.x() * c.y() - b.y() * c.x());
    }

    private static void assertStableTextureBounds(SlopeVerticalLayerGeometry.Quad quad, boolean horizontal) {
        float[] values = new float[4];
        float midpoint = 0;
        for (int index = 0; index < 4; index++) {
            var vertex = quad.vertex(index);
            values[index] = horizontal ? vertex.localS() : vertex.localT();
            assertTrue(values[index] >= 0 && values[index] <= 1);
            midpoint += values[index] / 4;
        }
        float radius = Math.abs(values[0] - midpoint);
        for (float value : values) assertEquals(radius, Math.abs(value - midpoint));
    }
}
