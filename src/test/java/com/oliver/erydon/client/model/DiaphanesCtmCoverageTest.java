package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DiaphanesCtmCoverageTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets");
    private static final List<String> STONES = List.of("borealis", "gelastrum", "mielonyx", "selenephos");

    @Test void nativeAndEarlierPackMatchesKeepOneStonePatternAndLeaveFittingsAlone() throws IOException {
        for (boolean legacy : List.of(false, true)) {
            var rules = new ArrayList<SynapheiaManifest.Rule>();
            for (String stone : STONES) {
                String family = stone + "_diaphanes";
                for (String suffix : List.of("light_wall", "forms", "base")) {
                    String file = "synapheia/erydon/" + family + "/a_" + family + "_" + suffix + ".properties";
                    Properties props = new Properties();
                    try (var in = Files.newInputStream(ASSETS.resolve("minecraft").resolve(file))) {
                        props.load(in);
                    }
                    String targets = props.getProperty("matchBlocks");
                    if (legacy && suffix.equals("base")) targets += " erydon:" + family + "_light_modern";
                    rules.add(SynapheiaManifest.parseRule(new Identifier("minecraft", file), "fixture", props,
                            SynapheiaManifest.parseBlocks(targets)));
                }
            }
            var snapshot = SynapheiaService.publish(new SynapheiaManifest.Prepared(
                    rules, "fixture", 0, rules.size(), 0, 0));
            for (String stone : STONES) {
                String family = stone + "_diaphanes";
                var sprite = new Identifier("erydon", "block/" + family + "_block");
                var cube = snapshot.planFor(new Identifier("erydon", family + "_block"));
                for (String form : List.of("", "_block", "_layer", "_layer_vertical", "_slab",
                        "_light_modern", "_light_wall", "_light_pendant")) {
                    var id = new Identifier("erydon", family + form);
                    var plan = snapshot.planFor(id);
                    assertNotNull(plan, id::toString);
                    for (Direction face : Direction.values()) {
                        var pattern = plan.repeatRule(face, sprite);
                        assertNotNull(pattern, id::toString);
                        var original = cube.repeatRule(face, sprite);
                        assertEquals(original.tiles(), pattern.tiles());
                        assertEquals(original.repeatSelection(), pattern.repeatSelection());
                        assertNull(plan.repeatRule(face, pattern.tiles().get(0)));
                        if (form.startsWith("_light_")) {
                            for (String fitting : List.of("cover_bronze_gloss", "cover_silver_gloss", "glazing_silver")) {
                                assertNull(plan.repeatRule(face, new Identifier("erydon", "block/" + fitting)), id::toString);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test void stackedShadesMeetAtTheBoundaryWithOnlyExteriorCaps() throws IOException {
        Path folder = ASSETS.resolve("erydon/models/block/light/modern");
        var middle = new HashSet<Corner>();
        var top = new HashSet<Corner>();
        var bottom = new HashSet<Corner>();
        for (String part : List.of("mid", "end")) {
            Path file = folder.resolve("light_modern_large_" + part + "_diaphanes.json");
            var elements = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("elements");
            assertFalse(elements.isEmpty());
            for (var element : elements) {
                var box = element.getAsJsonObject();
                var faces = box.getAsJsonObject("faces");
                assertEquals(0, box.getAsJsonArray("from").get(1).getAsDouble());
                assertFalse(faces.has("down"));
                if (part.equals("mid")) {
                    assertEquals(16, box.getAsJsonArray("to").get(1).getAsDouble());
                    assertFalse(faces.has("up"));
                    addCorners(box, middle, false);
                } else {
                    // The lower end is the same model rotated through 180 degrees.
                    assertTrue(faces.has("up"));
                    addCorners(box, top, false);
                    addCorners(box, bottom, true);
                }
                assertTrue(faces.entrySet().stream().anyMatch(face -> !face.getKey().equals("up")));
            }
        }
        assertEquals(middle, top);
        assertEquals(middle, bottom);
    }

    private record Corner(long x, long z) {}

    // The lower blockstate turns 180 degrees around X and Y, mirroring X at the joint.
    private static void addCorners(JsonObject box, Set<Corner> corners, boolean mirror) {
        var rotation = box.getAsJsonObject("rotation");
        assertEquals("y", rotation.get("axis").getAsString());
        var origin = rotation.getAsJsonArray("origin");
        double ox = origin.get(0).getAsDouble(), oz = origin.get(2).getAsDouble();
        double angle = Math.toRadians(rotation.get("angle").getAsDouble());
        for (String xEnd : List.of("from", "to")) for (String zEnd : List.of("from", "to")) {
            double x = box.getAsJsonArray(xEnd).get(0).getAsDouble() - ox;
            double z = box.getAsJsonArray(zEnd).get(2).getAsDouble() - oz;
            double rx = ox + x * Math.cos(angle) + z * Math.sin(angle);
            double rz = oz - x * Math.sin(angle) + z * Math.cos(angle);
            corners.add(new Corner(Math.round((mirror ? 16 - rx : rx) * 1e6), Math.round(rz * 1e6)));
        }
    }
}
