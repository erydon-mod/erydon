package com.oliver.erydon.item;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class AlcoveCatalogueTest {
    @Test
    void allTaggedStylesBelongToTheAlcoveSubsetAndArchitectureGroup() throws Exception {
        var tag = Path.of("src/main/resources/data/erydon/tags/blocks/alcove.json");
        Set<String> entries = new HashSet<>();
        for (var value : JsonParser.parseString(Files.readString(tag)).getAsJsonObject().getAsJsonArray("values")) {
            var id = value.getAsString();
            assertTrue(entries.add(id), id);
            String path = id.substring("erydon:".length());
            assertTrue(ErydonBlockCategories.isAlcove(path), id);
            assertTrue(ErydonBlockCategories.isArchitecture(path), id);
            assertFalse(ErydonBlockCategories.isArch(path), id);
            assertFalse(ErydonBlockCategories.isWindow(path), id);
            assertFalse(ErydonBlockCategories.isSurround(path), id);
        }
        for (String stone : ErydonMaterialSources.materialPrefixes()) {
            for (String finish : List.of("", "_aged", "_ashlar", "_rusticated", "_hewn", "_rock")) {
                for (String style : List.of("georgian", "gothic", "modern", "romanesque", "byzantine")) {
                    String id = "erydon:" + stone + finish + "_alcove_" + style;
                    assertTrue(entries.contains(id), id);
                }
            }
        }
    }

    @Test
    void otherArchitectureKeepsItsOwnCategories() {
        for (String form : List.of("arch_romanesque", "arch_layer_gothic", "window_arch",
                "window_byzantine", "surround_romanesque", "cornice_romanesque", "column_square")) {
            var path = "aganite_" + form;
            assertTrue(ErydonBlockCategories.isArchitecture(path), path);
            assertFalse(ErydonBlockCategories.isAlcove(path), path);
        }
        assertFalse(ErydonBlockCategories.isArchitecture("aganite_block"));
    }
}
