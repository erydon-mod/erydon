package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class GothicReliefTest {
    private static final Path ROOT = Path.of("src/main/resources/assets/erydon");

    @Test void fullArchesAndTheirLayerItemsSelectTheSameFinish() throws IOException {
        var items = ROOT.resolve("models/item");
        int carved = 0, plain = 0;
        try (var files = Files.newDirectoryStream(ROOT.resolve("blockstates"), "*_arch_gothic.json")) {
            for (var file : files) {
                String source = file.getFileName().toString().replace(".json", "");
                String layer = source.replace("_arch_gothic", "_arch_layer_gothic");
                assertTrue(Files.isRegularFile(ROOT.resolve("blockstates/" + layer + ".json")), layer);
                assertTrue(Files.isRegularFile(items.resolve(file.getFileName())), source);
                var item = JsonParser.parseString(Files.readString(items.resolve(layer + ".json"))).getAsJsonObject();
                assertEquals("erydon:item/" + source, item.get("parent").getAsString(), layer);
                boolean detailed = source.matches("[a-z0-9]+(_aged|_rock)?_arch_gothic");
                assertEquals(detailed, ArchRomanesqueBakedModel.usesGothicRelief(source), source);
                if (detailed) carved++; else plain++;
            }
        }
        assertEquals(81, carved);
        assertEquals(81, plain);
        assertTrue(ArchRomanesqueBakedModel.usesGothicRelief("glacium_arch_gothic_aged"));
    }

    @Test void matchesTheCompleteAssemblyOrFallsBackWhenAPackReplacesOneMaster() throws IOException {
        for (String family : List.of("arch","alcove")) {
            var plan = JsonParser.parseString(Files.readString(ROOT.resolve("meshes/gothic/" + family + ".json")))
                    .getAsJsonObject();
            var required = plan.getAsJsonObject("sources");
            var active = new HashMap<String,String>();
            for (var entry : required.entrySet()) {
                active.put(entry.getKey(), PlanarMeshFace.digest(Files.readAllBytes(ROOT.resolve(entry.getKey()))));
            }
            assertTrue(ErydonRawModelLoadingPlugin.matchesGothicSources(required,active));
            String path = active.keySet().iterator().next();
            active.put(path, "changed");
            assertFalse(ErydonRawModelLoadingPlugin.matchesGothicSources(required,active));
            active.remove(path);
            assertFalse(ErydonRawModelLoadingPlugin.matchesGothicSources(required,active));
        }
    }

    @Test void projectsActualInlaidProfilesOnBothArchFacesAndOnlyTheAlcoveFront() throws IOException {
        for (String family : List.of("arch","alcove")) {
            String file = "meshes/gothic/" + family + ".json";
            var cells = JsonParser.parseString(Files.readString(ROOT.resolve(file)))
                    .getAsJsonObject().getAsJsonObject("cells");
            assertEquals(family.equals("arch") ? 10 : 13, cells.size());
            for (var entry : cells.entrySet()) {
                String name = entry.getKey();
                var faces = ErydonRawModelLoadingPlugin.gothicCellSnapshots(new Identifier("erydon",file),
                        entry.getValue().getAsJsonArray());
                assertFalse(faces.isEmpty(), name);
                int front = 0, back = 0;
                for (var face : faces) {
                    boolean hasFront = false, hasBack = false;
                    for (int i = 0; i < 4; i++) {
                        float[] point = face.vertexPositions()[i];
                        assertTrue(point[0] >= 0 && point[0] <= 1 && point[1] >= 0 && point[1] <= 1, name);
                        assertTrue(point[2] >= -.04 && point[2] <= 1.04, name);
                        hasFront |= point[2] > 1;
                        hasBack |= point[2] < 0;
                        for (float uv : face.sourceUvs()[i]) assertTrue(uv >= 0 && uv <= 16, name + " " + uv);
                    }
                    if (hasFront) front++;
                    if (hasBack) back++;
                }
                int min = switch (name) {
                    case "corner_small", "top" -> 282;
                    case "corner_medium", "corner_short", "double_top_left", "double_top_right" -> 171;
                    case "corner_large_upper" -> 168;
                    case "triple_top_left", "triple_top_right" -> 150;
                    case "triple_top_center" -> 1;
                    case "icon" -> family.equals("arch") ? 0 : 282;
                    default -> 0;
                };
                if (min == 0) assertEquals(0,front,name);
                else assertTrue(front >= min, name + " faces " + front);
                assertEquals(family.equals("arch") ? front : 0,back,name);
            }
        }
    }
}
