package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceMeshesTest {
    private static final Path ROOT = Path.of("src/main/resources/assets/erydon");

    @Test
    void rawPlansAreLiveAndStructuralPackEditsTakePriority() throws Exception {
        var plans = SurfaceMeshes.read("raw");
        assertTrue(plans.size() >= 48);
        int before = 0;
        int after = 0;
        for (var entry : plans.entrySet()) {
            String path = entry.getKey();
            byte[] bytes = Files.readAllBytes(ROOT.resolve(path));
            var original = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            var result = SurfaceMeshes.raw(plans, path, bytes);
            assertNotEquals(original, result, path);
            var source = new Identifier("erydon", path);
            before += ErydonRawModelLoadingPlugin.surfaceSnapshots(path, source, original).size();
            var emitted = ErydonRawModelLoadingPlugin.surfaceSnapshots(path, source, result);
            after += emitted.size();
            assertFalse(emitted.isEmpty(), path);
            for (var surface : emitted) {
                for (var point : surface.vertexPositions()) {
                    for (float component : point) assertTrue(Float.isFinite(component), path);
                }
                for (var uv : surface.sourceUvs()) {
                    for (float component : uv) assertTrue(Float.isFinite(component), path);
                }
            }
            var overridden = Arrays.copyOf(bytes, bytes.length + 1);
            overridden[bytes.length] = ' ';
            assertEquals(original, SurfaceMeshes.raw(plans, path, overridden), path);
        }
        assertTrue(after < before, "World UV splitting changed the face budget " + before + " -> " + after);
    }

    @Test
    void dependentGeometryRequiresTheOriginalAlcoveBack() throws Exception {
        var plans = SurfaceMeshes.read("raw");
        int size = plans.size();
        var back = ROOT.resolve("authoring_models/block/alcove/alcove_georgian_single_back.json");
        SurfaceMeshes.checkBack(plans, Files.readAllBytes(back));
        assertEquals(size, plans.size());
        SurfaceMeshes.checkBack(plans, new byte[0]);
        assertTrue(plans.size() > 0 && plans.size() < size);
        assertFalse(plans.entrySet().stream().anyMatch(e -> e.getValue().getAsJsonObject().has("back")));
    }

    @Test
    void standardTemplatesMatchTheirLiveMastersAndKeepTheFaceBudget() throws Exception {
        var plans = SurfaceMeshes.read("standard");
        assertTrue(plans.size() >= 50);
        for (var entry : plans.entrySet()) {
            var bytes = Files.readAllBytes(ROOT.resolve(entry.getKey()));
            var plan = entry.getValue().getAsJsonObject();
            assertTrue(PlanarMeshFace.matches(plan, bytes), entry.getKey());
            assertFalse(PlanarMeshFace.matches(plan, new byte[0]));
            var template = SurfaceMeshes.Template.parse(plan);
            int balance = 0;
            boolean[] used = new boolean[template.addressCount()];
            for (var region : template.regions()) {
                for (int id : region.ids()) {
                    assertFalse(used[id], entry.getKey());
                    used[id] = true;
                }
                balance += region.ids().length - region.pieces().size();
            }
            assertTrue(balance >= 0, entry.getKey());
        }
    }
}
