package com.oliver.erydon.client.pom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import java.nio.file.Path;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

/** Read-only release matrix: shader code stays in external reference ZIPs. */
@EnabledIf("configured")
class ComplementaryCompatibilityMatrixTest {
    private record Preset(String label, InstalledShaderTestSupport.Options options, Map<String, String> overrides) { }
    private static final List<Preset> PRESETS = List.of(
            new Preset("default-wsr", InstalledShaderTestSupport.Options.DEFAULT,
                    Map.of("WORLD_SPACE_REFLECTIONS", "1", "COLORED_LIGHTING", "512", "REFLECTION_RES", "1.0")),
            new Preset("pom-off-filtered-wsr", new InstalledShaderTestSupport.Options(false, 8, 200),
                    Map.of("WORLD_SPACE_REFLECTIONS", "1", "COLORED_LIGHTING", "512", "REFLECTION_RES", "1.0")),
            new Preset("installed-wsr", new InstalledShaderTestSupport.Options(true, 0, 120),
                    Map.of("WORLD_SPACE_REFLECTIONS", "1", "COLORED_LIGHTING", "256", "REFLECTION_RES", "1.0")),
            new Preset("filtered-wsr", new InstalledShaderTestSupport.Options(true, 8, 180),
                    Map.of("WORLD_SPACE_REFLECTIONS", "1", "COLORED_LIGHTING", "512", "REFLECTION_RES", "1.0",
                            "WORLD_SPACE_PLAYER_REF", "1", "DETAIL_QUALITY", "3", "SELECT_OUTLINE", "4", "SHADOW_QUALITY", "3")),
            new Preset("capture-screen-space", new InstalledShaderTestSupport.Options(true, 0, 120),
                    Map.of("WORLD_SPACE_REFLECTIONS", "-1", "COLORED_LIGHTING", "256", "REFLECTION_RES", "1.0")));

    static boolean configured() { return InstalledShaderTestSupport.configured(); }
    @AfterAll static void closeCompiler() { InstalledShaderTestSupport.close(); }

    @Test void unfamiliarReleaseMetadataCompilesWhenSourcesMatchAndIncompatibleSourcesStayNative() throws Exception {
        int compiled = 0;
        for (Path path : InstalledShaderTestSupport.shaderPaths()) {
            try (var zip = new ZipFile(path.toFile())) {
                String properties = HighPolishShaderPackTest.read(zip, "shaders/shaders.properties");
                // Use the audited properties, including when the verified input has a local filename.
                boolean supported = !ComplementaryShaderProfiles.diagnostic(properties).contains("r5.5.1");
                assertTrue(ComplementaryShaderProfiles.supported(properties), path.toString());
                String candidateProperties = supported ? properties + "\n# future compatible revision\n" : properties;
                // These audited releases predate profile.COMPLEMENTARY. An unknown
                // fingerprint must stay native, while the original ZIP still compiles.
                boolean legacy = supported && !properties.contains("profile.COMPLEMENTARY");
                if (legacy) {
                    assertTrue(ComplementaryShaderProfiles.diagnostic(properties).startsWith("AUDITED_COMPLEMENTARY"), path.toString());
                    assertEquals(HighPolishShaderAdapter.Profile.UNSUPPORTED,
                            HighPolishShaderAdapter.profileForProperties(candidateProperties), path.toString());
                    candidateProperties = properties;
                }
                var profile = HighPolishShaderAdapter.profileForProperties(candidateProperties);
                assertEquals(HighPolishShaderAdapter.Profile.COMPLEMENTARY, profile, path.toString());
                var admission = ComplementaryUnboundDev5SourceTransformer.adaptProperties(candidateProperties,
                        ComplementaryUnboundDev5SourceTransformer.Mode.AUTO);
                assertTrue(admission.eligible());
                if (supported && !legacy) assertTrue(ComplementaryShaderProfiles.diagnostic(candidateProperties)
                        .startsWith("CANDIDATE_COMPLEMENTARY"), "Run real shader sources through an unknown fingerprint");
                System.out.println(path.getFileName() + ": " + ComplementaryShaderProfiles.diagnostic(candidateProperties));
                String ids = HighPolishShaderPackTest.read(zip, "shaders/block.properties");
                for (int id : HighPolishShaderAdapter.RESERVED_IDS) {
                    assertFalse(Pattern.compile("(?m)^\\s*(?:block|tag)\\." + id + "\\s*=").matcher(ids).find());
                }
                for (String dimension : List.of("world0", "world-1", "world1")) {
                    for (var preset : PRESETS) {
                        var options = preset.options();
                        HighPolishShaderAdapter.beginShaderLoad(profile, true, true);
                        var vertices = new HashMap<String, String>();
                        var fragments = new HashMap<String, String>();
                        for (String program : MetallicShaderAdapter.PROGRAMS) {
                            vertices.put(program, source(zip, dimension, program + ".vsh", preset));
                            fragments.put(program, source(zip, dimension, program + ".fsh", preset));
                        }
                        var preflight = HighPolishShaderAdapter.preflight(fragments::get);
                        assertEquals(supported, preflight.supported(), path + "/" + dimension + ": " + preflight.status());
                        if (!supported) {
                            assertTrue(ComplementaryShaderProfiles.diagnostic(properties).contains("r5.5.1"));
                            HighPolishShaderAdapter.beginShaderLoad(profile, true, true);
                            HighPolishShaderAdapter.acceptMaterialIds(id -> false);
                            for (var entry : fragments.entrySet()) {
                                assertSame(entry.getValue(), HighPolishShaderAdapter.adaptProgramFragment(
                                        entry.getKey(), entry.getValue(), false).text());
                            }
                            // r5.5.1 lacks the later reflection stages, but its terrain
                            // still supports connected-texture parallax independently.
                            String terrain = ComplementaryCutout.TERRAIN;
                            String label = path.getFileName() + "/" + dimension + "/" + preset.label() + "/" + terrain;
                            var pom = ComplementaryUnboundDev5SourceTransformer.transformProgram(terrain,
                                    vertices.get(terrain), fragments.get(terrain), ErydonCuPomShaderBridge.vertexSource(),
                                    ErydonCuPomShaderBridge.fragmentSource(), admission.eligible());
                            assertEquals(options.pom() ? "TRANSFORMED" : "POM_NOT_COMPILED", pom.status(), label);
                            assertFalse(HighPolishShaderAdapter.ready());
                            HighPolishShaderPackTest.parse(pom.vertexText());
                            HighPolishShaderPackTest.parse(pom.fragmentText());
                            InstalledShaderTestSupport.validateProgram(label, pom.vertexText(), pom.fragmentText());
                            compiled++;
                            continue;
                        }
                        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
                        boolean metalSupported = true;
                        String water = null, composite = null;
                        for (String program : MetallicShaderAdapter.PROGRAMS) {
                            var pom = ComplementaryUnboundDev5SourceTransformer.transformProgram(program,
                                    vertices.get(program), fragments.get(program), ErydonCuPomShaderBridge.vertexSource(),
                                    ErydonCuPomShaderBridge.fragmentSource(), admission.eligible());
                            var finish = HighPolishShaderAdapter.adaptFragment(program, pom.fragmentText(), true);
                            var metal = MetallicShaderAdapter.adapt(program, pom.vertexText(), finish.text(), true);
                            metalSupported &= metal.changed();
                            if ("gbuffers_water".equals(program)) water = metal.fragment();
                            if ("composite".equals(program)) composite = metal.fragment();
                        }
                        boolean history = metalSupported && GlazingReflectionHistory.supported(water, composite);
                        String release = path.getFileName().toString();
                        if (release.matches("Complementary(?:Unbound|Reimagined)_r5\\.[678](?:\\.1)?\\.zip")) {
                            assertTrue(metalSupported, release + "/" + dimension + "/" + preset.label());
                            assertFalse(history, release + "/" + dimension + "/" + preset.label());
                        }
                        if (release.matches("Complementary(?:Unbound|Reimagined)_r5\\.(?:9(?:\\.[123])?|10(?:\\.1)?)\\.zip")
                                || release.contains("r5.10_dev6") || release.contains("r5.11_dev1")) {
                            String label = release + "/" + dimension + "/" + preset.label();
                            assertTrue(metalSupported, label);
                            assertEquals(preset.label().endsWith("-wsr"), history, label);
                        }
                        if (history) {
                            assertFalse(GlazingReflectionHistory.supported(water + water, composite));
                            assertFalse(GlazingReflectionHistory.supported(water, composite + composite));
                            assertFalse(GlazingReflectionHistory.supported(water + "\nint used = 246;", composite));
                            assertFalse(GlazingReflectionHistory.supported(water, composite.replace("getWSR", "otherTrace")));
                            assertFalse(GlazingReflectionHistory.supported(water, composite.replace("gbufferPreviousProjection", "oldProj")));
                            assertFalse(GlazingReflectionHistory.supported(
                                    GlazingReflectionHistory.adapt("gbuffers_water", water), composite));
                        }
                        System.out.println(path.getFileName() + "/" + dimension + "/" + options
                                + "/" + preset.label() + " metal preflight=" + metalSupported);
                        var passes = new java.util.ArrayList<>(MetallicShaderAdapter.PROGRAMS);
                        String cutout = ComplementaryCutout.PROGRAM;
                        String cv = source(zip, dimension, cutout + ".vsh", preset);
                        String cf = source(zip, dimension, cutout + ".fsh", preset);
                        var extra = ComplementaryCutout.inspect(cv, cf, admission.eligible(), false);
                        if (release.contains("r5.11_dev1")) {
                            assertEquals(new ComplementaryCutout(true, true, true, options.pom()), extra,
                                    dimension + "/" + preset.label());
                        }
                        if (extra.present()) {
                            passes.add(cutout);
                            vertices.put(cutout, cv);
                            fragments.put(cutout, cf);
                        }
                        for (String pass : passes) {
                            String program = ComplementaryCutout.adapterName(pass);
                            String vertex = vertices.get(pass);
                            String fragment = fragments.get(pass);
                            if (vertex == null || fragment == null) continue; // Iris leaves absent optional programs native.
                            String label = path.getFileName() + "/" + dimension + "/" + preset.label() + "/" + options + "/" + pass;
                            var pom = ComplementaryUnboundDev5SourceTransformer.transformProgram(program, vertex, fragment,
                                    ErydonCuPomShaderBridge.vertexSource(), ErydonCuPomShaderBridge.fragmentSource(), admission.eligible());
                            if ("gbuffers_terrain".equals(program)) {
                                assertEquals(options.pom() ? "TRANSFORMED" : "POM_NOT_COMPILED", pom.status(), label);
                            }
                            boolean polishEnabled = !pass.equals(cutout) || extra.polish();
                            var polish = HighPolishShaderAdapter.adaptProgramFragment(pass, pom.fragmentText(), polishEnabled);
                            assertEquals(polishEnabled && HighPolishShaderAdapter.REQUIRED_PROGRAMS.contains(program), polish.changed(), label);
                            if ("gbuffers_water".equals(program)) {
                                assertTrue(polish.text().contains("erydonGlazingReflection / color.a"), label);
                                assertTrue(polish.text().contains("(0.9 - 0.15) / 0.85"), label);
                                assertEquals(samples(fragment), samples(polish.text()), label + ": no extra glass samples");
                            }
                            boolean metalEnabled = metalSupported && (!pass.equals(cutout) || extra.metal());
                            var metal = MetallicShaderAdapter.adapt(program, pom.vertexText(), polish.text(), metalEnabled);
                            assertEquals(metalEnabled, metal.changed(), label + ": " + metal.status());
                            if (!metalEnabled) {
                                assertSame(pom.vertexText(), metal.vertex(), label + ": atomic native metal fallback");
                                assertSame(polish.text(), metal.fragment(), label + ": atomic native metal fallback");
                            }
                            String finalVertex = metal.vertex(), finalFragment = metal.fragment();
                            if (history) {
                                finalFragment = GlazingReflectionHistory.adapt(program, finalFragment);
                                assertEquals(program.equals("composite") || program.equals("gbuffers_water"),
                                        finalFragment.contains("// ERYDON stationary glass reflections"), label);
                                assertSame(finalFragment, GlazingReflectionHistory.adapt(program, finalFragment));
                            }
                            if ("gbuffers_terrain".equals(program)) {
                                finalVertex = HighPolishShaderAdapter.adaptSpiralPredicate(finalVertex);
                                finalFragment = HighPolishShaderAdapter.adaptSpiralPredicate(finalFragment);
                            }
                            if ("shadow".equals(program) && finalVertex.contains("void UpdateSceneVoxelMap(")) {
                                var columns = HighPolishShaderAdapter.adaptColumnReflections(finalVertex, true);
                                assertTrue(columns.changed(), label + ": " + columns.status());
                                finalVertex = columns.text();
                            }
                            HighPolishShaderPackTest.parse(finalVertex);
                            HighPolishShaderPackTest.parse(finalFragment);
                            InstalledShaderTestSupport.validateProgram(label, finalVertex, finalFragment);
                            compiled++;
                        }
                        assertTrue(HighPolishShaderAdapter.ready());
                    }
                }
            } finally { HighPolishShaderAdapter.beginShaderLoad(false, false); }
        }
        System.out.println("Complementary compatibility matrix: " + compiled + " combined programs parsed"
                + (InstalledShaderTestSupport.driverValidationEnabled() ? " and driver compiled/linked" : " (driver validation disabled)"));
    }

    private static String source(ZipFile zip, String dimension, String file, Preset preset) throws Exception {
        if (zip.getEntry("shaders/" + dimension + "/" + file) == null) return null;
        var stages = net.irisshaders.iris.gl.shader.StandardMacros.getRenderStages().entrySet().stream()
                .map(entry -> new net.irisshaders.iris.helpers.StringPair(entry.getKey(), entry.getValue())).toList();
        return InstalledShaderTestSupport.source(zip, dimension, file, preset.options(), stages, preset.overrides());
    }

    private static long samples(String source) {
        return Pattern.compile("\\b(?:texture\\w*|texelFetch\\w*)\\s*\\(").matcher(source).results().count();
    }
}
