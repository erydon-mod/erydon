package com.oliver.erydon.client.model;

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

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class TiledCtmCoverageTest {
    private static final Path NATIVE = Path.of("src/main/resources");
    private static final Identifier ATLAS = new Identifier("minecraft", "atlases/blocks.json");

    @Test
    void allPlacedTiledVariantsHaveTheirOwnRuleAndPbrSprites() throws IOException {
        verify(null, 16);
        verifyPackFromEnvironment("ERYDON_TILED_OLDER_PACK", 16);
        verifyPackFromEnvironment("ERYDON_TILED_32X_PACK", 32);
        verifyPackFromEnvironment("ERYDON_TILED_64X_PACK", 64);
    }

    private static void verifyPackFromEnvironment(String name, int resolution) throws IOException {
        String path = System.getenv(name);
        if (path != null && !path.isBlank()) {
            verify(Path.of(path), resolution);
        }
    }

    private static void verify(Path pack, int resolution) throws IOException {
        List<ResourcePack> packs = new ArrayList<>();
        packs.add(new DirectoryResourcePack("erydon-native", NATIVE, true));
        if (pack != null) {
            assertTrue(Files.exists(pack), pack::toString);
            ResourcePack extra = Files.isDirectory(pack)
                    ? new DirectoryResourcePack(pack.getFileName().toString(), pack, false)
                    : new ZipResourcePack(pack.getFileName().toString(), pack.toFile(), false);
            packs.add(TextureAliasResourcePack.wrapFamilyNamespaces(extra));
        }
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, packs)) {
            var snapshot = SynapheiaService.publish(SynapheiaManifest.load(resources));
            Set<Identifier> validatedTiles = new HashSet<>();
            Set<String> atlasDirectories = atlasDirectories(resources);
            int blocks = 0;
            for (Identifier state : resources.findResources("blockstates",
                    id -> id.getNamespace().equals("erydon") && id.getPath().contains("_tiled_")
                            && id.getPath().endsWith(".json")).keySet()) {
                String path = state.getPath();
                Identifier block = new Identifier("erydon", path.substring("blockstates/".length(), path.length() - 5));
                String finish = block.getPath().split("_tiled_")[0] + "_tiled";
                Identifier fallback = new Identifier("erydon", "block/" + finish + "_block");
                var plan = snapshot.planFor(block);
                assertNotNull(plan, block::toString);
                assertFalse(plan.hasOverlay(), block::toString);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(block, "")), block::toString);
                for (Direction face : Direction.values()) {
                    var rule = plan.repeatRule(face, fallback);
                    assertNotNull(rule, () -> block + " " + face);
                    assertEquals("erydon-native", rule.sourcePack());
                    assertEquals(SynapheiaRepeatSelection.STAGGERED_RANDOM, rule.repeatSelection());
                    assertEquals(36, rule.tiles().size());
                    for (Identifier tile : rule.tiles()) {
                        assertTrue(tile.getPath().startsWith("optifine/ctm/" + finish + "/"), tile::toString);
                        if (validatedTiles.add(tile)) {
                            assertTrue(atlasDirectories.contains("optifine/ctm/" + finish), tile::toString);
                            verifyMaps(resources, tile, resolution);
                        }
                    }
                }
                if (validatedTiles.add(fallback)) {
                    verifyMaps(resources, fallback, resolution);
                }
                blocks++;
            }
            assertEquals(96, blocks);
            assertEquals(6 * 37, validatedTiles.size());
        }
    }

    private static Set<String> atlasDirectories(ResourceManager resources) throws IOException {
        Set<String> directories = new HashSet<>();
        for (var resource : resources.getAllResources(ATLAS)) {
            try (var reader = resource.getReader()) {
                var sources = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("sources");
                for (var entry : sources) {
                    var source = entry.getAsJsonObject();
                    if (source.get("type").getAsString().equals("directory")) {
                        directories.add(source.get("source").getAsString());
                    }
                }
            }
        }
        return directories;
    }

    private static void verifyMaps(ResourceManager resources, Identifier sprite, int resolution) throws IOException {
        for (String suffix : List.of("", "_n", "_s")) {
            Identifier texture = sprite.withPath("textures/" + sprite.getPath() + suffix + ".png");
            try (var stream = resources.getResource(texture).orElseThrow().getInputStream()) {
                var image = ImageIO.read(stream);
                assertNotNull(image, texture::toString);
                assertEquals(resolution, image.getWidth(), texture::toString);
                assertEquals(resolution, image.getHeight(), texture::toString);
            }
        }
    }
}
