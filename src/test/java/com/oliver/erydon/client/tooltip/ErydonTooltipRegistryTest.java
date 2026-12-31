package com.oliver.erydon.client.tooltip;

import com.google.gson.JsonParser;
import com.oliver.erydon.item.ErydonMaterialSources;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ErydonTooltipRegistryTest {
    private static Map<String, String> language(String locale) throws IOException {
        var entries = new HashMap<String, String>();
        try (var stream = ErydonTooltipRegistryTest.class.getResourceAsStream("/assets/erydon/lang/" + locale + ".json")) {
            assertNotNull(stream);
            var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            JsonParser.parseReader(reader).getAsJsonObject().entrySet()
                    .forEach(entry -> entries.put(entry.getKey(), entry.getValue().getAsString()));
        }
        return entries;
    }

    @Test
    void allNamedItemsHaveHelpBeyondTheirSourceStone() throws IOException {
        for (String locale : List.of("en_us", "de_de", "es_es", "fr_fr", "ja_jp")) {
            var lang = language(locale);
            for (String key : lang.keySet()) {
                if (!key.startsWith("block.erydon.") && !key.startsWith("item.erydon.")) continue;
                String path = key.substring(key.lastIndexOf('.') + 1);
                var lines = ErydonTooltipRegistry.findRawLines(path, lang::get);
                assertFalse(lines.isEmpty(), () -> locale + " " + path);
                assertTrue(lines.stream().noneMatch(String::isBlank), () -> locale + " " + path);
                if (path.contains("ceiling_coffered_")) {
                    String family = path.startsWith("ceiling_") ? "ceiling_plain" : "ceiling_coffered";
                    assertEquals(lang.get("tooltip.erydon.family." + family + ".1"), lines.get(0), path);
                    assertTrue(lines.size() >= 4, path);
                    assertFalse(lines.stream().anyMatch(line -> line.contains("24")), path);
                }
            }
            for (String stone : ErydonMaterialSources.materialPrefixes()) {
                assertFalse(lang.getOrDefault("tooltip.erydon.stone." + stone, "").isBlank(), stone);
            }
        }
    }

    @Test
    void specificFormsWinOverSimilarNames() {
        var forms = Map.ofEntries(
                Map.entry("aganite_aged_slice_horizontal", "horizontal_slice"),
                Map.entry("aganite_tiled_slice_vertical", "vertical_slice"),
                Map.entry("glacium_column_circular_double", "column_circular_double"),
                Map.entry("aganite_aged_surround_byzantine", "surround_guilloche"),
                Map.entry("aganite_trim_silver_block", "inlay"),
                Map.entry("glazing_framed_bronze_shallow_slope_lower", "glazing_shallow"),
                Map.entry("glazing_framed_crystal_slope", "slope"),
                Map.entry("glazing_silver_layer_vertical", "layer_vertical"),
                Map.entry("aganite_aged_arch_layer_gothic", "arch_layer"),
                Map.entry("nerium_slope_vertical_layer", "slope_vertical_layer"));
        forms.forEach((path, family) -> {
            var lines = ErydonTooltipRegistry.findRawLines(path, key ->
                    key.startsWith("tooltip.erydon.family.") && key.endsWith(".1") ? key : null);
            assertEquals(List.of("tooltip.erydon.family." + family + ".1"), lines, path);
        });
    }

    @Test
    void exactOverridesAndBothWeaveMaterialsSurvive() {
        String path = "aganite_aged_surround_byzantine";
        var entries = new HashMap<String, String>();
        entries.put("tooltip.erydon.item.aganite_surround_guilloche_aged.1", "Legacy");
        assertEquals(List.of("Legacy"), ErydonTooltipRegistry.findRawLines(path, entries::get));
        entries.put("tooltip.erydon.item." + path, "New");
        assertEquals(List.of("New"), ErydonTooltipRegistry.findRawLines(path, entries::get));
        assertEquals("glacium / nerium", ErydonMaterialSources.findSourceName(
                "glacium_nerium_weave_grout_block", prefix -> prefix));
    }
}
