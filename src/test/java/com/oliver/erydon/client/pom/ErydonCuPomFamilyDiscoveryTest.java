package com.oliver.erydon.client.pom;

import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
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
        rules.put(id("optifine/ctm/glacium_rock/a.properties"), bytes(repeat("erydon:glacium_rock")));
        rules.put(id("optifine/ctm/glacium_rock/b.properties"), bytes(repeat("erydon:glacium_rock_slope")));
        rules.put(id("optifine/ctm/aganite_rock/a.properties"), bytes(repeat("erydon:aganite_rock")));
        rules.put(id("optifine/ctm/vanilla/a.properties"), bytes(repeat("minecraft:stone")));
        rules.put(id("optifine/ctm/overlay/a.properties"), bytes("method=overlay_ctm\nmatchBlocks=erydon:glacium\n"));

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
                id("optifine/ctm/glacium_rock/a.properties"), bytes(invalid));

        assertThrows(IllegalArgumentException.class, () -> ErydonCuPomFamilyDiscovery.discover(rules));
    }

    @Test
    void distinguishesTileLocalAndGridFamiliesInTheSameLookup() {
        var families = ErydonCuPomFamilyDiscovery.discover(Map.of(
                id("optifine/ctm/aganite/base.properties"), bytes(repeat("erydon:aganite_block")),
                id("optifine/ctm/aganite_tiled/base.properties"), bytes(repeat("erydon:aganite_tiled_block")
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
                id("optifine/ctm/aganite/base.properties"), bytes(repeat("erydon:aganite_block")),
                id("optifine/ctm/aganite_tiled/base.properties"), bytes(
                        repeat("erydon:aganite_tiled_block").replace("0-35", reordered)
                        + "synapheiaRepeatSelection=staggered_random\nsynapheiaGrout=polished_light\n")));
        assertEquals(1, families.size());
        assertFalse(families.get(0).tileLocal());
        assertEquals(id("optifine/ctm/aganite/0"), families.get(0).phases().get(0));
        assertEquals(id("optifine/ctm/aganite/35"), families.get(0).phases().get(35));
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
