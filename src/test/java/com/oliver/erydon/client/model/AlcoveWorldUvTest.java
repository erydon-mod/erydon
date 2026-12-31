package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.google.gson.GsonBuilder;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShapes;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Actual crown geometry, including grout-sensitive projected and clipped faces. */
class AlcoveWorldUvTest {
    private static final Path RAW = Path.of("src/main/resources/assets/erydon/authoring_models/block/alcove");

    @Test
    void everyRegisteredAlcoveFinishHasNativeRepeatCoverageAndBoundComponentModels() throws Exception {
        Set<String> repeatBlocks = new TreeSet<>();
        try (var paths = Files.walk(Path.of("src/main/resources/assets/minecraft/synapheia/erydon"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".properties")).toList()) {
                Properties rule = new Properties();
                try (var stream = Files.newInputStream(path)) {
                    rule.load(stream);
                }
                if ("repeat".equals(rule.getProperty("method"))) {
                    repeatBlocks.addAll(List.of(rule.getProperty("matchBlocks", "").trim().split("\\s+")));
                }
            }
        }
        int checked = 0;
        try (var paths = Files.list(Path.of("src/main/resources/assets/erydon/blockstates"))) {
            for (Path path : paths.filter(p -> p.getFileName().toString()
                    .matches(".+_alcove_(modern|gothic|georgian)\\.json")).toList()) {
                String id = path.getFileName().toString().replaceFirst("\\.json$", "");
                assertTrue(ErydonModelFamilyIndex.isAlcoveBlock(id), id);
                assertTrue(repeatBlocks.contains("erydon:" + id), "Missing native repeat rule: " + id);
                for (String suffix : AlcoveBakedModel.modelSuffixes(id)) {
                    Identifier child = AlcoveBakedModel.modelId(id, suffix);
                    assertTrue(Files.isRegularFile(Path.of("src/main/resources/assets/erydon/models/"
                            + child.getPath() + ".json")), "Missing placed child: " + child);
                }
                // Alcoves must not enter the spiral's potentially expensive
                // geometry-only POM fallback. Exact shader bounds need no added mesh.
                assertFalse(SynapheiaRepeatBakedModel.usesProjectedRepeatGeometry(new Identifier("erydon", id)), id);
                checked++;
            }
        }
        assertEquals(486, checked);
        for (String block : List.of("aganite_block", "aganite_stairs", "aganite_wall_georgian", "aganite_cornice_modern")) {
            assertFalse(ErydonModelFamilyIndex.isAlcoveBlock(block), block);
        }
    }

    @TestFactory
    Stream<DynamicTest> allCrownWidthsAndFacingsKeepTheirGroutPhaseAndGeometry() {
        return Stream.of("georgian", "gothic", "modern").flatMap(style ->
                Stream.of(1, 2, 3).map(width -> DynamicTest.dynamicTest(style + " width " + width,
                        () -> verifyCrown(style, width))));
    }

    private static void verifyCrown(String style, int width) throws Exception {
        int unstableInputs = 0;
        int checked = 0;
        int[] rawSurfaces = new int[4];
        int[] worldCells = new int[4];
        int[] drawPrimitives = new int[4];
        double witnessArea = 0;
        Map<String, Object> witness = Map.of();
        for (String suffix : suffixes(width)) {
            Path path = RAW.resolve("alcove_" + style + "_" + suffix + ".json");
            var source = JsonParser.parseString(Files.readString(path));
            var surfaces = ErydonRawModelLoadingPlugin.surfaceSnapshots("alcove_" + style + "/" + suffix,
                    new Identifier("erydon", "authoring_models/block/alcove/" + path.getFileName()), source);
            for (var surface : surfaces) {
                for (int turns = 0; turns < 4; turns++) {
                    rawSurfaces[turns]++;
                    Direction face = Direction.byName(surface.faceDirection());
                    for (int turn = 0; turn < turns; turn++) {
                        if (face.getAxis() != Direction.Axis.Y) face = face.rotateYClockwise();
                    }
                    var vertices = rotated(surface.vertexPositions(), turns);
                    for (var fragment : SpiralStairCtmGeometry.split(face, vertices)) {
                        worldCells[turns]++;
                        var polygon = fragment.vertices();
                        if (!ArchRepeatCtmRenderer.hasStablePomBounds(polygon)) unstableInputs++;
                        var exactBounds = SynapheiaRepeatBakedModel.repeatPrimitives(polygon, false);
                        if (polygon.size() <= 4) assertEquals(List.of(polygon), exactBounds,
                                "An exact-bounds shader must keep the cheaper original polygon");
                        assertEquals(polygon.size() <= 4 ? 1 : polygon.size() - 2, exactBounds.size(),
                                "Normal CTM rendering must not add POM-only subdivisions");
                        double originalArea = signedArea(polygon);
                        double actualArea = 0;
                        if (!ArchRepeatCtmRenderer.hasStablePomBounds(polygon)
                                && Math.abs(originalArea) > witnessArea) {
                            witnessArea = Math.abs(originalArea);
                            witness = Map.of("component", path.getFileName().toString(), "turns", turns,
                                    "projection_face", face.getName(), "source_cell", uvReport(polygon),
                                    "draw_primitives", exactBounds.stream().map(AlcoveWorldUvTest::uvReport).toList());
                        }
                        for (var primitive : exactBounds) {
                            double area = signedArea(primitive);
                            assertEquals(Math.signum(originalArea), Math.signum(area));
                            actualArea += area;
                            for (var vertex : primitive) {
                                assertTrue(vertex.localS() >= -0.00001 && vertex.localS() <= 1.00001);
                                assertTrue(vertex.localT() >= -0.00001 && vertex.localT() <= 1.00001);
                                // Independent world-axis oracle: no per-piece UV shifting,
                                // mirroring or phase reset at a clipped model/cell boundary.
                                double expectedS = face.getAxis() == Direction.Axis.X ? vertex.vertex().z() : vertex.vertex().x();
                                double expectedT = face.getAxis() == Direction.Axis.Y ? vertex.vertex().z() : vertex.vertex().y();
                                assertEquals(expectedS, fragment.cellS() + vertex.localS(), 0.0011);
                                assertEquals(expectedT, fragment.cellT() + vertex.localT(), 0.0011);
                            }
                            checked++;
                            drawPrimitives[turns]++;
                        }
                        assertEquals(originalArea, actualArea, 0.000025,
                                "CTM cell clipping must preserve the visible projected geometry");
                    }
                }
            }
        }
        assertTrue(unstableInputs > 0, "The crown must include skewed UV cells for shader-boundary coverage");
        assertTrue(checked > 0);
        for (int turns = 0; turns < 4; turns++) {
            assertTrue(drawPrimitives[turns] <= rawSurfaces[turns] * 16,
                    "Alcove CTM emission exceeded its geometric cell-clipping budget");
        }
        Path report = Path.of("build/reports/erydon-alcove-uv/" + style + "-width" + width + ".json");
        Files.createDirectories(report.getParent());
        Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "style", style, "width", width, "facings", 4, "unstable_source_cells", unstableInputs,
                "normal_primitives", checked, "raw_surfaces_by_facing", rawSurfaces,
                "world_cells_by_facing", worldCells, "draw_primitives_by_facing", drawPrimitives,
                "witness", witness)) + "\n");
        System.out.println("ALCOVE_UV_OK " + style + " width=" + width
                + " facings=4 unstable_source_cells=" + unstableInputs + " normal_primitives=" + checked);
    }

    @Test
    void exposedModernFloorFacesMeetAcrossThreeCellsWithNoSurfaceOverSupports() throws Exception {
        var path = RAW.resolve("alcove_modern_single_base.json");
        var faces = ErydonRawModelLoadingPlugin.surfaceSnapshots("alcove_modern/base",
                new Identifier("erydon", "authoring_models/block/alcove/" + path.getFileName()),
                JsonParser.parseString(Files.readString(path)));
        assertEquals(2, faces.size());
        assertEquals(Set.of("up", "down"), Set.of(faces.get(0).faceDirection(), faces.get(1).faceDirection()));
        for (var face : faces) {
            for (int turns = 0; turns < 4; turns++) {
                var points = rotated(face.vertexPositions(), turns);
                Set<Integer> corners = new TreeSet<>();
                for (var p : points) {
                    assertEquals(0, p.y(), 1e-6);
                    assertTrue(p.x() == 0 || p.x() == 1);
                    assertTrue(p.z() == 0 || p.z() == 1);
                    corners.add((int) (2 * p.x() + p.z()));
                }
                assertEquals(4, corners.size());
            }
        }
        assertSame(VoxelShapes.fullCube(), AlcoveBakedModel.exposedFloor(VoxelShapes.empty()));
        assertTrue(AlcoveBakedModel.exposedFloor(VoxelShapes.fullCube()).isEmpty());
        var leftHalf = VoxelShapes.cuboid(0, 0, 0, .5, 1, 1);
        var rightHalf = VoxelShapes.cuboid(.5, 0, 0, 1, 1, 1);
        assertEquals(rightHalf.getBoundingBoxes(), AlcoveBakedModel.exposedFloor(leftHalf).getBoundingBoxes());
    }

    private static List<String> suffixes(int width) {
        return switch (width) {
            case 1 -> List.of("single_top");
            case 2 -> List.of("double_top_left", "double_top_right");
            default -> List.of("triple_top_left", "triple_top_center", "triple_top_right");
        };
    }

    private static List<Map<String, Float>> uvReport(List<SpiralStairCtmGeometry.CellVertex> vertices) {
        // Vertex.sourceU/V intentionally use NaN before material baking. The
        // diagram needs only these already-validated, finite cell coordinates.
        return vertices.stream().map(vertex -> Map.of(
                "localS", vertex.localS(), "localT", vertex.localT())).toList();
    }

    private static List<SpiralStairCtmGeometry.Vertex> rotated(float[][] positions, int turns) {
        List<SpiralStairCtmGeometry.Vertex> vertices = new ArrayList<>(4);
        for (float[] position : positions) {
            float x = position[0], z = position[2];
            for (int turn = 0; turn < turns; turn++) {
                float nextX = 1 - z;
                z = x;
                x = nextX;
            }
            vertices.add(new SpiralStairCtmGeometry.Vertex(x, position[1], z, -1, 0, false, 0, 0, 0));
        }
        return vertices;
    }

    private static double signedArea(List<SpiralStairCtmGeometry.CellVertex> vertices) {
        double area = 0;
        for (int index = 0; index < vertices.size(); index++) {
            var current = vertices.get(index);
            var next = vertices.get((index + 1) % vertices.size());
            area += (double) current.localS() * next.localT() - (double) next.localS() * current.localT();
        }
        return area * 0.5;
    }
}
