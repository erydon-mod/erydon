package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.client.texturealias.TextureAliasResourcePack;
import net.minecraft.block.enums.StairShape;
import net.minecraft.client.render.model.ModelRotation;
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
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShallowStairCtmCoverageTest {
    private static final Path NATIVE = Path.of("src/main/resources");

    @Test void allPlacedVariantsAndItemsUseTheCorrectTemplateAndWorldPhase() throws IOException {
        Set<Identifier> ids = new HashSet<>();
        try (var paths = Files.newDirectoryStream(NATIVE.resolve("assets/erydon/blockstates"), "*_stairs_shallow_*.json")) {
            for (var path : paths) ids.add(new Identifier("erydon", path.getFileName().toString().replace(".json", "")));
        }
        assertEquals(810, ids.size());
        check(ids, null);
        String pack = System.getenv("ERYDON_SHALLOW_STAIR_PACK");
        if (pack != null && !pack.isBlank()) check(ids, Path.of(pack));
    }

    private static void check(Set<Identifier> ids, Path pack) throws IOException {
        List<ResourcePack> stack = new ArrayList<>();
        stack.add(new DirectoryResourcePack("native", NATIVE, true));
        if (pack != null) stack.add(TextureAliasResourcePack.wrapFamilyNamespaces(
                new ZipResourcePack(pack.getFileName().toString(), pack.toFile(), false)));
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, stack)) {
            var snapshot = SynapheiaService.publish(SynapheiaManifest.load(resources));
            var tiles = new HashSet<Identifier>();
            for (var id : ids) {
                var plan = snapshot.planFor(id);
                assertNotNull(plan, id::toString);
                Identifier sprite = checkModels(resources, id);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(id, "")));
                for (var face : Direction.values()) {
                    var rule = plan.authoredRepeatRule(face, sprite);
                    assertNotNull(rule, () -> id + " " + face + " " + sprite);
                    tiles.addAll(rule.tiles());
                    if (plan.hasOverlay()) {
                        var overlays = plan.overlayRules(face, sprite);
                        assertFalse(overlays.isEmpty(), () -> id + " " + face + " " + sprite);
                        for (var overlay : overlays) {
                            assertEquals(SynapheiaManifest.OverlayShape.SOURCE, overlay.overlayShape());
                            tiles.addAll(overlay.tiles());
                        }
                    }
                }
            }
            for (Identifier tile : tiles) {
                assertTrue(resources.getResource(tile.withPath("textures/" + tile.getPath() + ".png")).isPresent(), tile::toString);
            }
        }
    }

    private static Identifier checkModels(ResourceManager resources, Identifier id) throws IOException {
        var variants = read(resources, "blockstates/" + id.getPath()).getAsJsonObject("variants");
        boolean upper = id.getPath().endsWith("_top");
        String itemParent = read(resources, "models/item/" + id.getPath()).get("parent").getAsString();
        var materials = new HashSet<Identifier>();
        for (var shape : StairShape.values()) {
            String child = null;
            ShallowStairModelBaker.Profile profile = null;
            for (var direction : Direction.Type.HORIZONTAL) {
                String key = "facing=" + direction.asString() + ",shape=" + shape.name().toLowerCase(Locale.ROOT);
                var part = variants.getAsJsonObject(key + ",waterlogged=false");
                assertEquals(part, variants.getAsJsonObject(key + ",waterlogged=true"));
                String model = part.get("model").getAsString();
                if (child == null) {
                    child = model;
                    if (shape == StairShape.STRAIGHT) assertEquals(child, itemParent);
                    var json = read(resources, "models/" + new Identifier(child).getPath());
                    assertFalse(json.has("elements"));
                    profile = ShallowStairModelBaker.profile(new Identifier(json.get("parent").getAsString()).getPath());
                    assertNotNull(profile, child);
                    var textures = json.getAsJsonObject("textures");
                    assertEquals("#all", textures.get("particle").getAsString());
                    if (textures.has("underside")) assertEquals(textures.get("all"), textures.get("underside"));
                    materials.add(new Identifier(textures.get("all").getAsString()));
                }
                assertEquals(child, model);
                int y = part.has("y") ? part.get("y").getAsInt() : 0;
                var matrix = ModelRotation.get(0, y).getRotation().getMatrix();
                Direction facing = Direction.transform(matrix, profile.facing());
                assertSame(ShallowStairGeometry.surfaces(upper, direction, shape),
                        ShallowStairGeometry.surfaces(profile.upper(), facing, profile.shape()), child);
            }
        }
        assertEquals(1, materials.size());
        return materials.iterator().next();
    }

    private static JsonObject read(ResourceManager resources, String path) throws IOException {
        try (var reader = resources.getResourceOrThrow(new Identifier("erydon", path + ".json")).getReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
