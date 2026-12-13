package com.oliver.erydon.compat;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReiTagCompatibilityTest {
    @Test
    void standaloneAndMixedInstallationsElectOneSupportedOwner() throws IOException {
        var resources = Path.of("src/main/resources");
        var mod = JsonParser.parseString(Files.readString(resources.resolve("fabric.mod.json"))).getAsJsonObject();
        var declared = mod.getAsJsonObject("custom").getAsJsonArray("erydon:rei_tag_loading");
        List<String> versions = new ArrayList<>();
        declared.forEach(v -> versions.add(v.getAsString()));
        assertEquals(List.of("12.1.740", "12.1.785"), versions);
        String self = mod.get("id").getAsString();
        for (String version : versions) {
            for (int mask = 0; mask < 8; mask++) {
                var available = Map.of("erydon", (mask & 1) != 0 ? versions : List.<String>of(),
                        "themelios", (mask & 2) != 0 ? versions : List.<String>of(),
                        "daedalon", (mask & 4) != 0 ? versions : List.<String>of());
                String expected = (mask & 1) != 0 ? "erydon" : (mask & 2) != 0 ? "themelios"
                        : (mask & 4) != 0 ? "daedalon" : null;
                assertEquals(expected, ReiTagCompatibility.owner(version, available::get));
            }
            assertEquals(self, ReiTagCompatibility.owner(version,
                    id -> id.equals(self) ? versions : List.of("other-version")));
        }
        assertNull(ReiTagCompatibility.owner(null, id -> fail("REI is absent")));
        assertNull(ReiTagCompatibility.owner("unrecognised", id -> versions));
    }
}
