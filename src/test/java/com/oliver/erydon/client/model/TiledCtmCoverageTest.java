package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.client.texturealias.TextureAliasResourcePack;
import net.minecraft.client.texture.TextureStitcher;
import net.minecraft.client.texture.atlas.AtlasLoader;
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
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URISyntaxException;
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
    void allPlacedTiledVariantsHaveTheirOwnRuleAndPbrSprites() throws IOException, URISyntaxException {
        verify(null, 16);
        verifyPackFromEnvironment("ERYDON_TILED_OLDER_PACK", 64);
        verifyPackFromEnvironment("ERYDON_TILED_32X_PACK", 32);
        verifyPackFromEnvironment("ERYDON_TILED_64X_PACK", 64);
    }

    private static void verifyPackFromEnvironment(String name, int resolution) throws IOException, URISyntaxException {
        String path = System.getenv(name);
        if (path != null && !path.isBlank()) {
            verify(Path.of(path), resolution);
        }
    }

    private static void verify(Path pack, int resolution) throws IOException, URISyntaxException {
        List<ResourcePack> packs = new ArrayList<>();
        boolean stitchAtlas = Boolean.parseBoolean(System.getenv("ERYDON_TILED_STITCH_ATLAS"));
        if (stitchAtlas) {
            Path minecraft = Path.of(AtlasLoader.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            packs.add(new ZipResourcePack("vanilla", minecraft.toFile(), true));
        }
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
            assertTrue(atlasDirectories.contains("optifine/ctm/tiled_grout"));
            assertTrue(resources.findResources("textures", id ->
                    id.getPath().contains("_tiled/") || id.getPath().contains("_tiled_block")).isEmpty(),
                    "Baked Tiled textures must be absent from this stack");
            verifySharedGrout(resources);
            int blocks = 0;
            int slopeLayers = 0;
            for (Identifier state : resources.findResources("blockstates",
                    id -> id.getNamespace().equals("erydon") && id.getPath().contains("_tiled_")
                            && id.getPath().endsWith(".json")).keySet()) {
                String path = state.getPath();
                Identifier block = new Identifier("erydon", path.substring("blockstates/".length(), path.length() - 5));
                String stone = block.getPath().split("_tiled_")[0];
                String stockDirectory = "optifine/ctm/" + stone;
                Identifier fallback = new Identifier("minecraft", stockDirectory + "/0");
                var plan = snapshot.planFor(block);
                assertNotNull(plan, block::toString);
                assertFalse(plan.hasOverlay(), block::toString);
                assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(block, "")), block::toString);
                boolean shallow = block.getPath().contains("_tiled_stairs_shallow_");
                var standardStair = shallow ? snapshot.planFor(new Identifier("erydon", stone + "_tiled_stairs")) : null;
                if (shallow) assertNotNull(standardStair, block::toString);
                for (Direction face : Direction.values()) {
                    var rule = plan.groutRule(face, fallback);
                    assertNotNull(rule, () -> block + " " + face);
                    assertSame(rule, plan.staggeredRepeatRule(face, fallback));
                    assertEquals("erydon-native", rule.sourcePack());
                    assertEquals(SynapheiaRepeatSelection.STAGGERED_RANDOM, rule.repeatSelection());
                    assertNotNull(rule.grout(), block::toString);
                    if (shallow) assertSame(standardStair.groutRule(face, fallback), rule);
                    assertEquals(36, rule.tiles().size());
                    for (Identifier tile : rule.tiles()) {
                        assertTrue(tile.getPath().startsWith(stockDirectory + "/"), tile::toString);
                        if (validatedTiles.add(tile)) {
                            assertTrue(atlasDirectories.contains(stockDirectory), tile::toString);
                            readSprite(resources, tile, "", resolution);
                        }
                    }
                }
                if (block.getPath().endsWith("_slope_vertical_layer")) slopeLayers++;
                blocks++;
            }
            assertEquals(54, slopeLayers);
            assertEquals(54 * 20, blocks);
            assertEquals(54 * 36, validatedTiles.size());
            if (stitchAtlas) {
                verifyAtlasStitch(resources, resolution);
            }
        }
    }

    private static void verifyAtlasStitch(ResourceManager resources, int resolution) {
        // Use Minecraft's stitcher and discard pixel buffers as we read each sprite.
        int maxAxis = com.oliver.erydon.client.pom.ErydonCuPomLookupLayout.MAX_ATLAS_DIMENSION;
        var stitcher = new TextureStitcher<SpriteSize>(maxAxis, maxAxis, 4);
        Set<Identifier> groutSprites = new HashSet<>();
        for (var supplier : AtlasLoader.of(resources, new Identifier("blocks")).loadSources(resources)) {
            try (var sprite = supplier.get()) {
                if (sprite != null) {
                    stitcher.add(new SpriteSize(sprite.getId(), sprite.getWidth(), sprite.getHeight()));
                    if (SynapheiaGrout.maskIds().contains(sprite.getId())) {
                        groutSprites.add(sprite.getId());
                    }
                }
            }
        }
        stitcher.stitch();
        assertEquals(Set.copyOf(SynapheiaGrout.maskIds()), groutSprites);
        System.out.printf("Tiled %dx: %d shared grout sprites in a %dx%d block atlas%n", resolution, groutSprites.size(),
                stitcher.getWidth(), stitcher.getHeight());
    }

    private record SpriteSize(Identifier getId, int getWidth, int getHeight) implements TextureStitcher.Stitchable {}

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

    private static void verifySharedGrout(ResourceManager resources) throws IOException {
        assertEquals(12, SynapheiaGrout.maskIds().size());
        for (Identifier sprite : SynapheiaGrout.maskIds()) {
            String[] parts = sprite.getPath().split("/");
            int resolution = Integer.parseInt(parts[3]);
            String finish = parts[4];
            BufferedImage color = readSprite(resources, sprite, "", resolution);
            BufferedImage height = readSprite(resources, sprite, "_n", resolution);
            BufferedImage specular = readSprite(resources, sprite, "_s", resolution);
            boolean dark = finish.endsWith("_dark");
            int base = dark ? 0 : 255;
            Set<Integer> palette = new HashSet<>();
            for (int mix = 0; mix <= (dark ? 30 : 20); mix++) {
                int red = brownMix(base, 140, mix);
                int green = brownMix(base, 100, mix);
                int blue = brownMix(base, 60, mix);
                palette.add(0xff000000 | (red << 16) | (green << 8) | blue);
            }
            Set<Integer> shades = new HashSet<>();
            for (int y = 0; y < resolution; y++) {
                for (int x = 0; x < resolution; x++) {
                    shades.add(color.getRGB(x, y));
                    assertEquals(0xf58080ff, height.getRGB(x, y), sprite::toString);
                    assertEquals(0xff000000, specular.getRGB(x, y), sprite::toString);
                }
            }
            assertEquals(palette, shades, sprite::toString);
        }
    }

    private static int brownMix(int base, int brown, int percentage) {
        return Math.round(base + (brown - base) * percentage / 100.0F);
    }

    private static BufferedImage readSprite(ResourceManager resources, Identifier sprite,
                                            String suffix, int resolution) throws IOException {
        Identifier texture = sprite.withPath("textures/" + sprite.getPath() + suffix + ".png");
        try (var stream = resources.getResource(texture).orElseThrow().getInputStream()) {
            var image = ImageIO.read(stream);
            assertNotNull(image, texture::toString);
            assertEquals(resolution, image.getWidth(), texture::toString);
            assertEquals(resolution, image.getHeight(), texture::toString);
            return image;
        }
    }
}
