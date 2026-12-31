package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.ZipResourcePack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ArchLayerCtmTest {
    private static final Path ROOT = Path.of("src/main/resources");

    @Test void eachLayerReusesItsArchSpriteAndAllThirtySixPhases() throws IOException {
        check(null);
        for (String variable : List.of("ERYDON_TILED_32X_PACK", "ERYDON_TILED_64X_PACK")) {
            String path = System.getenv(variable);
            if (path != null && !path.isBlank()) check(Path.of(path));
        }
    }

    private static void check(Path overlay) throws IOException {
        var packs = new ArrayList<ResourcePack>();
        packs.add(new DirectoryResourcePack("native", ROOT, true));
        if (overlay != null) packs.add(new ZipResourcePack("collection", overlay.toFile(), false));
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, packs);
             var files = Files.list(ROOT.resolve("assets/erydon/blockstates"))) {
            var snapshot = SynapheiaService.publish(SynapheiaManifest.load(resources));
            var layers = files.map(p -> p.getFileName().toString())
                    .filter(name -> name.contains("_arch_layer_") && name.endsWith(".json")).toList();
            assertEquals(648, layers.size());
            var tiles = new HashSet<Identifier>();
            for (String file : layers) {
                String path = file.substring(0, file.length() - 5);
                var id = new Identifier("erydon", path);
                String arch = path.replace("_arch_layer_", "_arch_");
                String finish = path.substring(0, path.indexOf("_arch_layer_"));
                var placed = read(resources, "blockstates/" + file);
                assertEquals(read(resources, "blockstates/" + arch + ".json"), placed, path);
                var model = new Identifier(placed.getAsJsonArray("multipart").get(0).getAsJsonObject()
                        .getAsJsonObject("apply").get("model").getAsString());
                var child = arch.endsWith("_georgian")
                        ? ArchGeorgianBakedModel.modelId(arch, "width1_top_row0_column0")
                        : ArchRomanesqueBakedModel.modelId(arch, arch.endsWith("_romanesque")
                                ? "non_column_corner_small" : "corner_small");
                var sprite = texture(resources, child, "stone");
                assertEquals(texture(resources, model, "particle"), sprite, path);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(id, "")), path);
                assertFalse(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(id, "inventory")), path);
                var plan = snapshot.planFor(id);
                assertNotNull(plan, path);
                var source = snapshot.planFor(new Identifier("erydon", arch));
                assertNotNull(source, arch);
                for (Direction face : Direction.values()) {
                    var rule = plan.repeatRule(face, sprite);
                    assertNotNull(rule, path);
                    var expected = source.repeatRule(face, sprite);
                    assertNotNull(expected, arch);
                    assertEquals(SynapheiaRepeatSelection.GRID, rule.repeatSelection(), path);
                    assertEquals(expected.tiles(), rule.tiles(), path);
                    assertEquals("optifine/ctm/" + finish + "/0", rule.tiles().get(0).getPath(), path);
                    tiles.addAll(rule.tiles());
                }
            }
            assertEquals(162 * 36, tiles.size());
            for (var tile : tiles) {
                var image = tile.withPath("textures/" + tile.getPath() + ".png");
                assertEquals(overlay == null ? "native" : "collection",
                        resources.getResourceOrThrow(image).getResourcePackName(), image.toString());
            }
        }
    }

    private static Identifier texture(ResourceManager resources, Identifier model, String key) throws IOException {
        return new Identifier(read(resources, "models/" + model.getPath() + ".json")
                .getAsJsonObject("textures").get(key).getAsString());
    }

    private static JsonObject read(ResourceManager resources, String path) throws IOException {
        try (var input = resources.getResourceOrThrow(new Identifier("erydon", path)).getReader()) {
            return JsonParser.parseReader(input).getAsJsonObject();
        }
    }
}
