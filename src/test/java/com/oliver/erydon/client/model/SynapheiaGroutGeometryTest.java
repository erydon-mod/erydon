package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SynapheiaGroutGeometryTest {
    private static final double EPSILON = 0.000001;

    @Test
    void sharesTwelveMasksAndPartitionsOneTopLeftJointAtEachResolution() {
        assertEquals(12, SynapheiaGrout.maskIds().stream().distinct().count());
        List<Vertex> square = List.of(vertex(0, 0), vertex(1, 0), vertex(1, 1), vertex(0, 1));
        for (int resolution : new int[]{16, 32, 64}) {
            var pieces = SynapheiaGrout.split(square, resolution, Direction.UP);
            assertEquals(3, pieces.size());
            assertEquals(2, pieces.stream().filter(SynapheiaGrout.Piece::grout).count());
            assertEquals(1, pieces.stream().mapToDouble(piece -> area(piece.vertices())).sum(), EPSILON);
            double width = resolution == 16 ? 1.0 / 16 : 2.0 / resolution;
            assertEquals(2 * width - width * width, pieces.stream().filter(SynapheiaGrout.Piece::grout)
                    .mapToDouble(piece -> area(piece.vertices())).sum(), EPSILON);
            for (var piece : pieces) {
                assertTrue(piece.vertices().stream().allMatch(v -> piece.grout()
                        ? v.sourceU() <= width + EPSILON || v.sourceV() <= width + EPSILON
                        : v.sourceU() >= width - EPSILON && v.sourceV() >= width - EPSILON));
            }
        }
    }

    @Test
    void croppedFacesKeepOnlyTheJointTheyTouchAndTriangularSlopesStayCoplanar() {
        List<Vertex> interior = List.of(vertex(.25F, .25F), vertex(.75F, .25F), vertex(.75F, .75F), vertex(.25F, .75F));
        var untouched = SynapheiaGrout.split(interior, 64, Direction.UP);
        assertEquals(1, untouched.size());
        assertFalse(untouched.get(0).grout());
        assertEquals(interior, untouched.get(0).vertices());

        List<Vertex> slope = List.of(vertex(0, 0), vertex(1, 1), vertex(0, 1), vertex(0, 0));
        var pieces = SynapheiaGrout.split(slope, 64, Direction.UP);
        assertEquals(.5, pieces.stream().mapToDouble(piece -> area(piece.vertices())).sum(), EPSILON);
        for (var piece : pieces) {
            assertTrue(piece.vertices().size() >= 3);
            for (Vertex vertex : piece.vertices()) {
                assertEquals(.75F * vertex.x() + .25F * vertex.z(), vertex.y(), EPSILON);
                assertEquals(vertex.x(), vertex.sourceU(), EPSILON);
                assertEquals(vertex.z(), vertex.sourceV(), EPSILON);
                assertEquals(-1, vertex.color());
                assertEquals(0x00700080, vertex.lightmap());
            }
        }
    }

    @Test
    void invisibleSlopePomCornersCannotChangeThePartition() {
        Vertex first = vertex(0, 0), second = vertex(1, 1), third = vertex(0, 1);
        Vertex collinearGhost = new Vertex(.5F, .5F, .5F, -1, 0, false, 0, 0, 0, -1, 2);
        Vertex duplicateGhost = new Vertex(third.x(), third.y(), third.z(), -1, 0, false, 0, 0, 0, 2, -1);
        for (int resolution : new int[]{16, 32, 64}) {
            var visible = SynapheiaGrout.partition(List.of(first, second, third), resolution, Direction.UP, true);
            assertEquals(0, visible.orientation());
            assertEquals(visible, SynapheiaGrout.partition(List.of(first, collinearGhost, second, third), resolution,
                    Direction.UP, true));
            assertEquals(visible, SynapheiaGrout.partition(List.of(first, second, third, duplicateGhost), resolution,
                    Direction.UP, true));
        }
    }

    @Test
    void projectedFragmentsUseTheirOwnCellAndKeepMirroredStoneUvs() {
        List<Vertex> fragment = List.of(northVertex(0, 0), northVertex(1, 0),
                northVertex(1, 1), northVertex(0, 1));
        for (int resolution : new int[]{16, 32, 64}) {
            var partition = SynapheiaGrout.partition(fragment, resolution, Direction.NORTH, true);
            assertEquals(1, partition.orientation());
            var pieces = partition.pieces();
            assertEquals(3, pieces.size());
            float width = resolution == 64 ? 2.0F / 64 : 1.0F / 16;
            for (var piece : pieces) {
                for (Vertex vertex : piece.vertices()) {
                    float x = vertex.x() + 2, y = vertex.y() - 3;
                    assertTrue(piece.grout()
                            ? x <= width + EPSILON || y >= 1 - width - EPSILON
                            : x >= width - EPSILON && y <= 1 - width + EPSILON);
                    assertEquals(1 - x, vertex.sourceU(), EPSILON);
                    assertEquals(1 - y, vertex.sourceV(), EPSILON);
                }
            }
        }
    }

    @Test
    void rotatedUvDoesNotChangeTheMeshOrOptIntoAnUnprovenHeightMask() {
        List<Vertex> square = List.of(rotatedVertex(0, 0), rotatedVertex(1, 0),
                rotatedVertex(1, 1), rotatedVertex(0, 1));
        var partition = SynapheiaGrout.partition(square, 64, Direction.UP, true);
        assertEquals(-1, partition.orientation());
        assertEquals(SynapheiaGrout.split(square, 64, Direction.UP), partition.pieces());
    }

    private static Vertex vertex(float u, float v) {
        return new Vertex(u, .75F * u + .25F * v, v, -1, 0x00700080, false, 0, 0, 0, u, v);
    }

    private static Vertex northVertex(float x, float y) {
        return new Vertex(x - 2, y + 3, 0, -1, 0, false, 0, 0, 0, 1 - x, 1 - y);
    }

    private static Vertex rotatedVertex(float x, float z) {
        return new Vertex(x, 1, z, -1, 0, false, 0, 0, 0, z, 1 - x);
    }

    private static double area(List<Vertex> vertices) {
        double twiceArea = 0;
        for (int index = 0; index < vertices.size(); index++) {
            Vertex first = vertices.get(index);
            Vertex second = vertices.get((index + 1) % vertices.size());
            twiceArea += first.x() * second.z() - second.x() * first.z();
        }
        return Math.abs(twiceArea) * .5;
    }
}
