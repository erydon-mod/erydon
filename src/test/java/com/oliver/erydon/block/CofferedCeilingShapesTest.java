package com.oliver.erydon.block;

import net.minecraft.util.shape.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CofferedCeilingShapesTest {
    @Test
    void panelsHaveRecessesAndPlainCeilingsReceiveBothKindsOfStem() {
        // Interior witnesses in native model pixels, taken from each distinct panel/stem mesh.
        verifyPlain("modern", 7.75, 14.75, 8.25, 8.75, 14.75, 6.75);
        verifyPlain("georgian", 7.75, 14.75, 6.25, 9.75, 14.75, 5.75);
        verifyPlain("byzantine", 7.75, 14.25, 6.75, 8.75, 14.25, 6.75);
    }

    private static void verifyPlain(String style, double sx, double sy, double sz,
                                    double cx, double cy, double cz) {
        CofferedCeilingShapes plain = layout("", style);
        VoxelShape panel = plain.shape(0);
        assertTrue(contains(panel, 8.25, 15.75, 8.25), style);
        assertTrue(contains(panel, .25, 14.25, 8.25), style);
        assertFalse(contains(panel, 8.25, 14.25, 8.25), style);
        for (int turn = 0; turn < 4; turn++) {
            assertFalse(contains(panel, sx, sy, sz), style);
            assertTrue(contains(plain.shape(1 << turn), sx, sy, sz), style);
            assertFalse(contains(panel, cx, cy, cz), style);
            assertTrue(contains(plain.shape(16 << turn), cx, cy, cz), style);
            double nextSx = 16 - sz, nextCx = 16 - cz;
            sz = sx;
            cz = cx;
            sx = nextSx;
            cx = nextCx;
        }
    }

    @Test
    void onlyMaterialCeilingsHaveLowerCornicesAndEveryCornerFacesItsRequestedQuadrant() {
        for (String style : new String[]{"georgian", "byzantine", "modern"}) {
            CofferedCeilingShapes plain = layout("", style);
            CofferedCeilingShapes stone = layout("aganite_", style);
            assertSame(plain.shape(0), stone.shape(0));
            double edgeX = 7.75, edgeZ = .75;
            double cornerX = 14.75, cornerZ = .75;
            for (int turn = 0; turn < 4; turn++) {
                int edge = 1 << turn, corner = 16 << turn;
                assertFalse(contains(plain.shape(edge), edgeX, 8.75, edgeZ), style);
                assertFalse(contains(plain.shape(corner), cornerX, 8.75, cornerZ), style);
                assertTrue(contains(stone.shape(edge), edgeX, 8.75, edgeZ), style);
                assertTrue(contains(stone.shape(corner), cornerX, 8.75, cornerZ), style);
                assertFalse(contains(stone.shape(corner), 16 - cornerX, 8.75, 16 - cornerZ), style);
                assertFalse(contains(stone.shape(corner), edgeX, 8.75, edgeZ), style);
                double nextEdgeX = 16 - edgeZ, nextCornerX = 16 - cornerZ;
                edgeZ = edgeX;
                cornerZ = cornerX;
                edgeX = nextEdgeX;
                cornerX = nextCornerX;
            }
        }
    }

    @Test
    void materialColourAndLegacyNamesReuseShapesAndOnlyRealOverhangsAreFlagged() {
        CofferedCeilingShapes stone = layout("aganite_", "byzantine");
        assertSame(stone, layout("aterzon_", "guilloche"));
        assertSame(stone, CofferedCeilingShapes.forBlockPath("aterzon_ceiling_coffered_byzantine_black_small"));
        // The N and S cornices coexist in a single legal attachment state.
        VoxelShape both = stone.shape(5);
        assertTrue(contains(both, 7.75, 8.75, .75));
        assertTrue(contains(both, 8.25, 8.75, 15.25));
        assertFalse(contains(both, .75, 8.75, 8.25));
        assertSame(both, stone.shape(5));
        assertFalse(stone.mayOverhang(5));
        for (int turn = 0; turn < 4; turn++) {
            int corner = 16 << turn;
            assertTrue(stone.mayOverhang(corner));
            assertFalse(layout("", "byzantine").mayOverhang(corner));
            assertTrue(layout("", "georgian").mayOverhang(corner));
            assertFalse(layout("aganite_", "modern").mayOverhang(corner));
        }
    }

    private static CofferedCeilingShapes layout(String prefix, String style) {
        return CofferedCeilingShapes.forBlockPath(prefix + "ceiling_coffered_" + style + "_white_small");
    }

    private static boolean contains(VoxelShape shape, double x, double y, double z) {
        return shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x / 16, y / 16, z / 16));
    }
}
