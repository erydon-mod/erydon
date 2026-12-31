package com.oliver.erydon.client.model;

import com.oliver.erydon.client.pom.InlaySubstrateTransport;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class InlaySubstrateProjectionTest {
    @Test void lowerStairRibbonsCrossTheWorldCellOnlyOnce() {
        assertEquals(-1, InlaySubstrateTransport.ribbonRecord(-1, -1));
        for (var face : Direction.Type.HORIZONTAL) {
            for (int x = -6; x < 6; x++) for (int y = -6; y < 6; y++) {
                int family = 36 * 5;
                int owner = family + ErydonCtmService.repeatTileIndex(x, y, -x, face);
                int lip = family + ErydonCtmService.repeatTileIndex(x, y - 1, -x, face);
                assertEquals(owner, InlaySubstrateTransport.ribbonRecord(owner, 0));
                assertEquals(owner, InlaySubstrateTransport.ribbonRecord(lip, -1));
            }
        }
    }

    @Test void legacySlopeCompositeKeepsItsProjectedFootprintAndFallback() {
        for (boolean triangle : new boolean[]{false, true}) {
            float[][] points = points(Direction.UP, triangle);
            float[][] original = java.util.Arrays.stream(points).map(float[]::clone).toArray(float[][]::new);
            float[][] uv = {{.1F, .3F}, {.1F, .8F}, {.6F, .8F}, {.6F, .3F}};
            if (triangle) uv[3] = uv[2].clone();
            var quad = quad(points, uv);
            SynapheiaRepeatBakedModel.offsetSourceOverlay(quad, Direction.UP, false, -1);
            for (int i = 0; i < 4; i++) assertArrayEquals(original[i], points[i]);
            SynapheiaRepeatBakedModel.offsetSourceOverlay(quad, Direction.UP, false, 12);
            for (int i = 0; i < 4; i++) {
                // Project onto both tangent directions of the authored slope.
                assertEquals(original[i][0] + .5F * original[i][1],
                        points[i][0] + .5F * points[i][1], 1e-6F);
                assertEquals(original[i][2], points[i][2]);
                for (int axis = 0; axis < 3; axis++) {
                    assertEquals(original[i][axis] - original[0][axis],
                            points[i][axis] - points[0][axis], 1e-6F);
                }
                assertEquals(uv[i][0], quad.u(i));
                assertEquals(uv[i][1], quad.v(i));
            }
        }
    }

    @Test void slopeBaseRuleUsesOnlyItsExactAuthoredParticleAndNeverRepeatsAnExistingOutput() {
        Identifier block = new Identifier("erydon", "nerium_trim_bronze_slope");
        Identifier particle = new Identifier("erydon", "block/nerium_block_bronzetrim");
        var base = new SynapheiaManifest.Rule(new Identifier("minecraft", "synapheia/erydon/nerium/base.properties"),
                "test", SynapheiaManifest.Method.REPEAT, IntStream.range(0, 36)
                .mapToObj(i -> new Identifier("minecraft", "optifine/ctm/nerium/" + i)).toList(),
                Set.of(Direction.values()), Set.of(block), Set.of(particle), false, 0);
        var overlay = new SynapheiaManifest.Rule(new Identifier("minecraft", "synapheia/erydon/nerium/overlay.properties"),
                "test", SynapheiaManifest.Method.OVERLAY_CTM, IntStream.range(0, 47)
                .mapToObj(i -> new Identifier("minecraft", "optifine/ctm/overlay/trim/bronze/" + i)).toList(),
                Set.of(Direction.values()), Set.of(block), Set.of(particle), SynapheiaManifest.OverlayShape.SOURCE, false, 20);
        var plan = SynapheiaBlockPlan.compile(block, List.of(base, overlay));
        Identifier missing = new Identifier("minecraft", "missingno");
        assertSame(base, SynapheiaRepeatBakedModel.resolveRepeatRule(plan, Direction.UP, missing, particle));
        assertNull(SynapheiaRepeatBakedModel.resolveRepeatRule(plan, Direction.UP, base.tiles().get(17), particle));
        assertNull(SynapheiaRepeatBakedModel.resolveRepeatRule(plan, Direction.UP, missing,
                new Identifier("erydon", "block/other")));
        assertNull(SynapheiaRepeatBakedModel.resolveRepeatRule(SynapheiaBlockPlan.compile(block, List.of(base)),
                Direction.UP, missing, particle));
    }

    @Test void everySharedOverlayHasTheCorrespondingRepeatBaseForItsAuthoredTexture() throws Exception {
        Path root = Path.of("src/main/resources/assets/minecraft");
        List<SynapheiaManifest.Rule> rules = new ArrayList<>();
        try (var paths = Files.walk(root.resolve("synapheia/erydon"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".properties")).toList()) {
                Properties properties = new Properties();
                try (var stream = Files.newInputStream(path)) { properties.load(stream); }
                var blocks = SynapheiaManifest.parseBlocks(properties.getProperty("matchBlocks"));
                if (blocks.isEmpty()) continue;
                rules.add(SynapheiaManifest.parseRule(new Identifier("minecraft", root.relativize(path).toString().replace('\\', '/')),
                        "test", properties, blocks));
            }
        }
        var rulesByBlock = new HashMap<Identifier, List<SynapheiaManifest.Rule>>();
        var rulesByResource = new HashMap<Identifier, SynapheiaManifest.Rule>();
        for (var rule : rules) {
            rulesByResource.put(rule.resourceId(), rule);
            for (var block : rule.blocks()) {
                rulesByBlock.computeIfAbsent(block, ignored -> new ArrayList<>()).add(rule);
            }
        }
        var connectionPeers = SynapheiaService.verticalLayerOverlayConnections(rulesByBlock);
        int sharedOverlays = 0;
        int verticalLayerOverlays = 0;
        for (var overlay : rules) {
            if (overlay.method() != SynapheiaManifest.Method.OVERLAY_CTM) continue;
            String path = overlay.resourceId().getPath();
            if (path.contains("/z_slope_vertical_layer_")) {
                verticalLayerOverlays++;
                Identifier existingId = new Identifier(overlay.resourceId().getNamespace(),
                        path.replace("/z_slope_vertical_layer_", "/"));
                var existing = rulesByResource.get(existingId);
                assertNotNull(existing, "Missing original overlay for " + path);
                assertTrue(connectionPeers.getOrDefault(overlay, Set.of()).containsAll(existing.blocks()),
                        "Layer rule layout no longer connects to " + existingId);
                assertTrue(connectionPeers.getOrDefault(existing, Set.of()).containsAll(overlay.blocks()),
                        "Original rule layout no longer connects to " + path);
            } else {
                sharedOverlays++;
            }
            assertEquals(SynapheiaManifest.OverlayShape.SOURCE, overlay.overlayShape());
            for (var block : overlay.blocks()) {
                var plan = SynapheiaBlockPlan.compile(block, rulesByBlock.get(block));
                for (var face : overlay.faces()) for (var source : overlay.matchTiles()) {
                    assertNotNull(plan.repeatRule(face, source), block + " " + face + " " + source);
                }
            }
        }
        assertEquals(192, sharedOverlays, "Audit the existing shared inlay overlay rules");
        assertEquals(192, verticalLayerOverlays, "Audit the matching Vertical Diagonal Layer overlay rules");
    }

    @Test void flatPartialSlopedAndGhostTriangleCoordinatesShareTheBaseProjectionOnEveryFace() {
        for (Direction face : Direction.values()) {
            for (boolean triangle : List.of(false, true)) {
                float[][] points = points(face, triangle);
                float[][] uv = new float[4][2];
                QuadView quad = quad(points, uv);
                var cell = SynapheiaCellGeometry.singleCell(face, quad);
                assertNotNull(cell);
                for (int i = 0; i < 4; i++) {
                    uv[i][0] = 0.25F + 0.125F * SynapheiaCellGeometry.u(face, quad, i, cell);
                    uv[i][1] = 0.5F + 0.0625F * SynapheiaCellGeometry.v(face, quad, i, cell);
                }
                if (triangle) { uv[3][0] = 0.35F; uv[3][1] = 0.56F; }
                assertTrue(SynapheiaRepeatBakedModel.substrateProjectionMatches(quad, face, cell, .25F, .5F, .125F, .0625F));
                uv[1][0] += .01F;
                assertFalse(SynapheiaRepeatBakedModel.substrateProjectionMatches(quad, face, cell, .25F, .5F, .125F, .0625F),
                        "A differently oriented or cropped texture must not be treated as the substrate");
            }
        }
    }

    private static float[][] points(Direction face, boolean triangle) {
        float[][] result = new float[4][3];
        float[][] projected = {{0, .25F}, {0, 1}, {1, 1}, {1, .25F}};
        for (int i = 0; i < 4; i++) {
            float s = projected[i][0], t = projected[i][1], depth = .2F + .5F * s;
            result[i] = switch (face.getAxis()) {
                case X -> new float[]{depth, t, s};
                case Y -> new float[]{s, depth, t};
                case Z -> new float[]{s, t, depth};
            };
        }
        if (triangle) result[3] = result[2].clone();
        return result;
    }

    private static MutableQuadView quad(float[][] points, float[][] uv) {
        return (MutableQuadView) Proxy.newProxyInstance(QuadView.class.getClassLoader(), new Class<?>[]{MutableQuadView.class},
                (proxy, method, arguments) -> {
                    int vertex = arguments == null || arguments.length == 0 ? 0 : (int) arguments[0];
                    return switch (method.getName()) {
                        case "x" -> points[vertex][0]; case "y" -> points[vertex][1]; case "z" -> points[vertex][2];
                        case "u" -> uv[vertex][0]; case "v" -> uv[vertex][1];
                        case "pos" -> {
                            points[vertex][0] = (float) arguments[1]; points[vertex][1] = (float) arguments[2];
                            points[vertex][2] = (float) arguments[3]; yield proxy;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}
