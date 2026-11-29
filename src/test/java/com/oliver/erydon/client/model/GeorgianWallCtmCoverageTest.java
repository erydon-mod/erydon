package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.client.texturealias.TextureAliasResourcePack;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GeorgianWallCtmCoverageTest {
    private static final Path NATIVE = Path.of("src/main/resources");

    @Test void registeredFinishesShareTheirPlacedParticleAndRepeatRuleOnAllRailParts() throws IOException {
        var walls = new HashSet<Identifier>();
        var tag = JsonParser.parseString(Files.readString(NATIVE.resolve("data/erydon/tags/blocks/wall.json")));
        for (var entry : tag.getAsJsonObject().getAsJsonArray("values")) {
            var id = new Identifier(entry.getAsString());
            if (GeorgianWallSlopeModelLoadingPlugin.isGeorgianWall(id.getPath())) walls.add(id);
        }
        assertEquals(159, walls.size());
        checkPack(walls, null);
        Path collection = Path.of("run-dev/resourcepacks");
        if (Files.isDirectory(collection)) {
            try (var packs = Files.newDirectoryStream(collection, "ERYDON-Collection-*-compat*-v*.zip")) {
                for (Path pack : packs) checkPack(walls, pack);
            }
        }
    }

    private static void checkPack(Set<Identifier> walls, Path collection) throws IOException {
        List<ResourcePack> stack = new ArrayList<>();
        stack.add(new DirectoryResourcePack("native", NATIVE, true));
        if (collection != null) stack.add(TextureAliasResourcePack.wrapFamilyNamespaces(
                new ZipResourcePack(collection.getFileName().toString(), collection.toFile(), false)));
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, stack)) {
            var snapshot = SynapheiaService.publish(SynapheiaManifest.load(resources));
            Set<Identifier> checkedTiles = new HashSet<>();
            for (Identifier wall : walls) {
                var plan = snapshot.planFor(wall);
                assertNotNull(plan, wall::toString);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(wall, "")), wall::toString);
                Identifier particle = placedParticle(resources, wall);
                for (Direction face : Direction.values()) {
                    var repeat = plan.repeatRule(face, particle);
                    assertNotNull(repeat, () -> wall + " " + face + " " + particle + " in " + collection);
                    assertFalse(repeat.tiles().isEmpty(), wall::toString);
                    for (Identifier tile : repeat.tiles()) {
                        if (checkedTiles.add(tile)) assertTrue(resources.getResource(
                                tile.withPath("textures/" + tile.getPath() + ".png")).isPresent(), tile::toString);
                    }
                }
            }
        }
    }

    private static Identifier placedParticle(ResourceManager resources, Identifier wall) throws IOException {
        JsonObject state = read(resources, wall.withPath("blockstates/" + wall.getPath() + ".json"));
        Set<Identifier> children = new HashSet<>();
        Set<String> sprites = new HashSet<>();
        for (var part : state.getAsJsonArray("multipart")) {
            String name = part.getAsJsonObject().getAsJsonObject("apply").get("model").getAsString();
            var child = new Identifier(name);
            if (children.add(child)) {
                var model = read(resources, child.withPath("models/" + child.getPath() + ".json"));
                var textures = model.getAsJsonObject("textures");
                sprites.add(textures.get("particle").getAsString());
                assertEquals(textures.get("wall"), textures.get("particle"), name);
            }
        }
        assertEquals(5, children.size(), wall::toString);
        assertEquals(1, sprites.size(), wall::toString);
        return new Identifier(sprites.iterator().next());
    }

    private static JsonObject read(ResourceManager resources, Identifier resource) throws IOException {
        try (var reader = resources.getResourceOrThrow(resource).getReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
