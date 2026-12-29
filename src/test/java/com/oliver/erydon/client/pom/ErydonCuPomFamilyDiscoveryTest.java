package com.oliver.erydon.client.pom;

import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.ZipResourcePack;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ErydonCuPomFamilyDiscoveryTest {
    @Test
    void findsDistinctErydonRepeatFamiliesAndIgnoresOtherRules() {
        Map<Identifier, byte[]> rules = new LinkedHashMap<>();
        rules.put(id("synapheia/erydon/glacium_rock/a.properties"), bytes(repeat("erydon:glacium_rock")));
        rules.put(id("synapheia/erydon/glacium_rock/b.properties"), bytes(repeat("erydon:glacium_rock_slope")));
        rules.put(id("synapheia/erydon/aganite_rock/a.properties"), bytes(repeat("erydon:aganite_rock")));
        rules.put(id("synapheia/erydon/vanilla/a.properties"), bytes(repeat("minecraft:stone")));
        rules.put(id("synapheia/erydon/overlay/a.properties"), bytes("method=overlay_ctm\nmatchBlocks=erydon:glacium\n"));

        var families = ErydonCuPomFamilyDiscovery.discover(rules);

        assertEquals(2, families.size());
        assertEquals("minecraft:optifine/ctm/aganite_rock", families.get(0).name());
        assertEquals(36, families.get(0).phases().size());
        assertEquals(id("optifine/ctm/aganite_rock/0"), families.get(0).phases().get(0));
        assertEquals(id("optifine/ctm/aganite_rock/35"), families.get(0).phases().get(35));
    }

    @Test
    void rejectsMalformedErydonRepeatRules() {
        String invalid = repeat("erydon:glacium_rock").replace("width=6", "width=5");
        Map<Identifier, byte[]> rules = Map.of(
                id("synapheia/erydon/glacium_rock/a.properties"), bytes(invalid));

        assertThrows(IllegalArgumentException.class, () -> ErydonCuPomFamilyDiscovery.discover(rules));
    }

    @Test
    void distinguishesTileLocalAndGridFamiliesInTheSameLookup() {
        var families = ErydonCuPomFamilyDiscovery.discover(Map.of(
                id("synapheia/erydon/aganite/base.properties"), bytes(repeat("erydon:aganite_block")),
                id("synapheia/erydon/aganite_tiled/base.properties"), bytes(repeat("erydon:aganite_tiled_block")
                        + "synapheiaRepeatSelection=staggered_random\n")));

        assertEquals(2, families.size());
        assertFalse(families.get(0).tileLocal());
        assertTrue(families.get(1).tileLocal());
    }

    @Test
    void sharedGroutKeepsTheStockGridRecordOrder() {
        String reordered = IntStream.range(0, 36)
                .mapToObj(index -> "optifine/ctm/aganite/" + (35 - index))
                .collect(Collectors.joining(" "));
        var families = ErydonCuPomFamilyDiscovery.discover(Map.of(
                id("synapheia/erydon/aaaa_ordinary/base.properties"), bytes(repeat("erydon:other_block")),
                id("synapheia/erydon/aganite/base.properties"), bytes(repeat("erydon:aganite_block")),
                id("synapheia/erydon/aganite_tiled/base.properties"), bytes(
                        repeat("erydon:aganite_tiled_block").replace("0-35", reordered)
                        + "synapheiaRepeatSelection=staggered_random\nsynapheiaGrout=polished_light\n")));
        assertEquals(2, families.size());
        assertFalse(families.get(0).tileLocal());
        assertEquals(id("optifine/ctm/aganite/0"), families.get(0).phases().get(0));
        assertEquals(id("optifine/ctm/aganite/35"), families.get(0).phases().get(35));
        assertEquals(id("optifine/ctm/aaaa_ordinary/0"), families.get(1).phases().get(0));
    }

    @Test
    void everyTiledStockPhaseFitsThePackedRecordRange() throws IOException {
        verifyTiledStockBanks(null);
        for (String variable : new String[]{"ERYDON_TILED_OLDER_PACK", "ERYDON_TILED_32X_PACK", "ERYDON_TILED_64X_PACK"}) {
            String file = System.getenv(variable);
            if (file != null && !file.isBlank()) verifyTiledStockBanks(Path.of(file));
        }
    }

    private static void verifyTiledStockBanks(Path pack) throws IOException {
        var packs = new ArrayList<ResourcePack>();
        packs.add(new DirectoryResourcePack("erydon-native", Path.of("src/main/resources"), true));
        if (pack != null) packs.add(new ZipResourcePack(pack.getFileName().toString(), pack.toFile(), false));
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES, packs)) {
            Set<Identifier> expected = new HashSet<>();
            for (var rule : resources.findResources("synapheia/erydon",
                    id -> id.getPath().contains("_tiled/") && id.getPath().endsWith(".properties")).values()) {
                var properties = new Properties();
                try (var input = rule.getInputStream()) {
                    properties.load(input);
                }
                for (String tile : properties.getProperty("tiles").split("\\s+")) {
                    expected.add(id(tile.substring("textures/".length())));
                }
            }
            var ordered = ErydonCuPomFamilyDiscovery.discover(resources).stream()
                    .flatMap(family -> family.phases().stream()).toList();
            assertEquals(54 * 36, expected.size());
            assertTrue(expected.size() <= InlaySubstrateTransport.TILED_STOCK_CAPACITY);
            assertEquals(expected, Set.copyOf(ordered.subList(0, expected.size())), String.valueOf(pack));
        }
    }

    private static String repeat(String matchBlock) {
        return "method=repeat\nwidth=6\nheight=6\nmatchBlocks=" + matchBlock + "\ntiles=0-35\n";
    }

    private static Identifier id(String path) {
        return new Identifier("minecraft", path);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }
}
