package com.oliver.erydon.client.pom;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import com.oliver.erydon.HighPolishSettings.Level;
import static org.junit.jupiter.api.Assertions.*;

class HighPolishShaderAdapterTest {
    private static final String TERRAIN = """
            normalMap = ReadNormal(vTexCoord.st);
            normalM = normalMap.rgb;
            vec4 specularMap = texture2D(specular, texCoordM);
            emission = GetCustomEmission(specularMap, texCoordM);
            float smoothnessM = pow2(specularMap.r);
            if (specularMap.g < OSIEBCA * 229.1) {
                materialMask = specularMap.g * OSIEBCA * 214.0;
            } else {
                materialMask = specularMap.g - OSIEBCA * 15.0;
            }
            """;
    private static final String DEFERRED = "fresnelM = fresnelM * sqrt1(smoothnessD) - dither * 0.01;";
    private static final String WATER = "emission = GetCustomEmission(specularMap, texCoordM);\nreflectMult = smoothnessD;";
    private static final String COMPOSITE = "vec3 reflectColor = vec3(1.0);\nreflection.rgb *= reflectColor;";
    private static final String BLEND = """
            vec4 sampleBlurFilteredReflection(vec4 centerCol, vec3 nViewPos, float dither, float z0) {
                vec3 texture6 = texelFetch(colortex6, texelCoord, 0).rgb;
                float smoothnessD = texture6.r;
                return sum / weightSum;
            }
            compositeReflection = sampleBlurFilteredReflection(compositeReflection, nViewPos, dither, z0);
            const float texturePreservation = 0.7;
            compositeReflection.rgb = mix(compositeReflection.rgb, max(color, compositeReflection.rgb), texturePreservation);
            color = mix(color, compositeReflection.rgb, fresnelM);
            """;

    @AfterEach void reset() { HighPolishShaderAdapter.beginShaderLoad(false, false); }

    @Test void separateCutoutCannotStandInForSolidOrDisableOtherPasses() {
        String pass = ComplementaryCutout.PROGRAM;
        assertEquals("gbuffers_terrain", ComplementaryCutout.adapterName(pass));
        assertEquals("gbuffers_entities", ComplementaryCutout.adapterName("gbuffers_entities"));
        assertFalse(ComplementaryCutout.inspect(null, null, true, false).present());
        assertEquals(new ComplementaryCutout(true, false, false, false),
                ComplementaryCutout.inspect("vertex", null, true, false));
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        assertEquals(new ComplementaryCutout(true, true, false, false),
                ComplementaryCutout.inspect("vertex", TERRAIN, false, false));
        assertTrue(HighPolishShaderAdapter.adaptProgramFragment(pass, TERRAIN, true).changed());
        HighPolishShaderAdapter.adaptFragment("deferred1", DEFERRED);
        HighPolishShaderAdapter.adaptFragment("gbuffers_water", WATER);
        assertFalse(HighPolishShaderAdapter.ready());
        HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN);
        assertTrue(HighPolishShaderAdapter.ready());
        var bad = ComplementaryCutout.inspect("vertex", TERRAIN + TERRAIN, true, false);
        assertFalse(bad.polish());
        assertFalse(bad.metal());
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptProgramFragment(pass, TERRAIN, bad.polish()).text());
        assertTrue(HighPolishShaderAdapter.ready());
        HighPolishShaderAdapter.acceptMaterialIds(id -> true);
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptProgramFragment(pass, TERRAIN, true).text());
    }

    @Test void dimensionPreflightRejectsBeforeAnyStageOrGeometryPredicateChanges() {
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        var valid = java.util.Map.of("gbuffers_terrain", TERRAIN, "deferred1", DEFERRED, "gbuffers_water", WATER);
        assertTrue(HighPolishShaderAdapter.preflight(valid::get).supported());
        assertEquals("EMPTY_PROGRAM_SET", HighPolishShaderAdapter.preflight(program -> null).status());
        assertEquals("INCOMPLETE_PROGRAM_SET", HighPolishShaderAdapter.preflight(program ->
                "gbuffers_water".equals(program) ? null : valid.get(program)).status());
        var ambiguous = new java.util.HashMap<>(valid);
        ambiguous.put("deferred1", DEFERRED + DEFERRED);
        var rejected = HighPolishShaderAdapter.preflight(ambiguous::get);
        assertFalse(rejected.supported());
        assertTrue(rejected.status().contains("deferred1"));
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptProgramFragment("gbuffers_terrain", TERRAIN, false).text());
        HighPolishShaderAdapter.rejectPrograms(rejected.status());
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptProgramFragment("gbuffers_terrain", TERRAIN, true).text());
        String spiral = "mat == 32120";
        assertSame(spiral, HighPolishShaderAdapter.adaptSpiralPredicate(spiral));
        assertFalse(HighPolishShaderAdapter.ready());
        assertTrue(HighPolishShaderAdapter.status().contains("deferred1: UNSUPPORTED_SOURCE"));
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        assertFalse(HighPolishShaderAdapter.status().contains("deferred1:"), "Shader reload resets the rejection");
    }

    @Test void unrelatedPropertiesNeverEnableEitherAdapterAndExplainTheFallback() {
        for (String properties : new String[]{"other pack", "# ComplementaryUnbound_r5.10_dev2\n", ""}) {
            assertFalse(ComplementaryShaderProfiles.supported(properties));
            assertEquals(HighPolishShaderAdapter.Profile.UNSUPPORTED, HighPolishShaderAdapter.profileForProperties(properties));
            assertFalse(ComplementaryUnboundDev5SourceTransformer.adaptProperties(properties,
                    ComplementaryUnboundDev5SourceTransformer.Mode.AUTO).eligible());
            assertTrue(ComplementaryShaderProfiles.diagnostic(properties).contains("UNSUPPORTED_PROPERTIES sha256="));
        }
        assertFalse(ComplementaryShaderProfiles.supported(null));
        assertTrue(ComplementaryShaderProfiles.diagnostic(null).contains("missing"));
    }

    @Test void unknownRevisionUsesActualProgramContractsAndRetainsNativeSourceOnFailure() {
        var profile = HighPolishShaderAdapter.profileForProperties(ComplementaryShaderProfilesTest.NEW_REVISION);
        assertEquals(HighPolishShaderAdapter.Profile.COMPLEMENTARY, profile);
        var compatible = java.util.Map.of("gbuffers_terrain", TERRAIN, "deferred1", DEFERRED, "gbuffers_water", WATER);
        HighPolishShaderAdapter.beginShaderLoad(profile, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        assertTrue(HighPolishShaderAdapter.preflight(compatible::get).supported());
        compatible.forEach((program, source) -> assertTrue(
                HighPolishShaderAdapter.adaptProgramFragment(program, source, true).changed()));
        assertTrue(HighPolishShaderAdapter.ready());

        for (String invalid : new String[]{"changed reflection implementation", DEFERRED + DEFERRED}) {
            HighPolishShaderAdapter.beginShaderLoad(profile, true);
            HighPolishShaderAdapter.acceptMaterialIds(id -> false);
            var incompatible = new java.util.HashMap<>(compatible);
            incompatible.put("deferred1", invalid);
            var preflight = HighPolishShaderAdapter.preflight(incompatible::get);
            assertFalse(preflight.supported());
            HighPolishShaderAdapter.rejectPrograms(preflight.status());
            compatible.forEach((program, source) -> assertSame(source,
                    HighPolishShaderAdapter.adaptProgramFragment(program, source, true).text()));
            assertFalse(HighPolishShaderAdapter.ready());
        }
    }

    @Test void circularColumnApproximationChangesOnlyReflectionEligibility() {
        String source = "void UpdateSceneVoxelMap(int mat, vec3 normal, vec3 position) {\n"
                + "bool doSolidBlockCheck = true;\nif (doSolidBlockCheck) { if (mat % 2 == 1) return; }\n"
                + "imageStore(wsr_img, ivec3(voxelPos), uvec4(matM, 0u, 0u, 0u));\n}";
        var result = HighPolishShaderAdapter.adaptColumnReflections(source, true);
        assertTrue(result.changed());
        assertTrue(result.text().contains("doSolidBlockCheck = false;"));
        assertEquals(1, result.text().split("imageStore", -1).length - 1);
        assertFalse(result.text().contains("texture"));
        for (Level level : Level.values()) {
            int id = HighPolishShaderAdapter.columnMaterialId(level);
            assertEquals(1, id % 2, "Columns must retain partial-block voxel lighting");
            assertTrue(HighPolishShaderAdapter.isReservedMaterial(id));
            assertTrue(result.text().contains("mat == " + id));
            assertTrue(HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true).text().contains("mat == " + id));
        }
        assertFalse(HighPolishShaderAdapter.adaptColumnReflections(result.text(), true).changed());
        assertSame(source, HighPolishShaderAdapter.adaptColumnReflections(source, false).text());
        assertFalse(HighPolishShaderAdapter.adaptColumnReflections(source + source, true).changed());
        assertFalse(HighPolishShaderAdapter.adaptColumnReflections("different shader", true).changed());
    }

    @Test void onlyOpaqueProgramsChangeAndHeightSamplingIsPreserved() {
        var result = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true);
        assertTrue(result.changed());
        assertTrue(result.text().startsWith(TERRAIN.substring(0, TERRAIN.indexOf("emission ="))));
        assertTrue(result.text().contains("materialMask = specularMap.g - OSIEBCA * 15.0;"));
        assertEquals(1, result.text().split("texture2D", -1).length - 1);
        assertTrue(result.text().contains("specularMap.r >= 0.68"), "Grout must retain its authored roughness");
        assertTrue(result.text().contains("specularMap.g < 229.1 / 255.0"), "Stone finish must not replace metal channels");
        assertTrue(result.text().indexOf("175.0 / 255.0 : 1.0") < result.text().indexOf("float smoothnessM"),
                "All source textures must select smoothness before CU calculates highlights and reflections");
        for (String program : new String[]{"gbuffers_water", "shadow", "gbuffers_entities", "composite2"}) {
            assertSame(TERRAIN, HighPolishShaderAdapter.adaptFragment(program, TERRAIN, true).text());
        }
    }

    @Test void markerDoesNotUseWatersMaterialMask() {
        String terrain = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true).text();
        String deferred = HighPolishShaderAdapter.adaptFragment("deferred1", DEFERRED, true).text();
        assertTrue(terrain.contains("OSIEBCA * 242.0"));
        assertTrue(deferred.contains("materialMaskInt == 242"));
        assertFalse(terrain.contains("241"));
        assertTrue(deferred.contains("(pow3(fresnel) * 0.5 + 0.5) * smoothnessD"));
        assertFalse(deferred.contains("materialMaskInt == 243"), "Metal response belongs to the separate material adapter");
        assertFalse(terrain.contains("OSIEBCA * 243.0"));
        assertFalse(deferred.contains("reflectColor ="), "deferred1 cannot carry the tint into composite");
        String mirrorMask = terrain.substring(terrain.indexOf("if (", terrain.indexOf("materialMask = specularMap.g *")), terrain.indexOf("} else"));
        assertTrue(mirrorMask.contains("mat == 12024"));
        assertFalse(mirrorMask.contains("mat == 12032"), "Honed must not receive the Mirror floor");
        assertFalse(mirrorMask.contains("mat == 12040"), "Polished has no added reflection boost");
    }

    @Test void disabledMissingAndAmbiguousSourcesAreByteExact() {
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, false).text());
        for (String source : new String[]{"unrecognised", TERRAIN + TERRAIN,
                TERRAIN.replace("emission = GetCustomEmission(specularMap, texCoordM);", ""),
                TERRAIN + "\nemission = GetCustomEmission(specularMap, texCoordM);"}) {
            var result = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", source, true);
            assertEquals("UNSUPPORTED_SOURCE", result.status());
            assertSame(source, result.text());
        }
        assertNull(HighPolishShaderAdapter.adaptFragment("deferred1", null, true).text());
    }

    @Test void stoneAndGlassStagesAreRequiredWithoutCouplingMetalReflectionStages() {
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        assertFalse(HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN).changed());
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN);
        assertFalse(HighPolishShaderAdapter.ready());
        HighPolishShaderAdapter.adaptFragment("deferred1", DEFERRED);
        assertFalse(HighPolishShaderAdapter.ready(), "The mirror program must also be recognised");
        HighPolishShaderAdapter.adaptFragment("gbuffers_water", WATER);
        assertTrue(HighPolishShaderAdapter.ready());
        assertEquals("OTHER_PROGRAM", HighPolishShaderAdapter.adaptFragment("composite", COMPOSITE).status());
        assertEquals("OTHER_PROGRAM", HighPolishShaderAdapter.adaptFragment("composite1", BLEND).status());
        assertTrue(HighPolishShaderAdapter.ready());
        // Absent optional programs must not cancel an already loaded base program.
        HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", null);
        assertTrue(HighPolishShaderAdapter.ready());
        HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", "changed source");
        assertFalse(HighPolishShaderAdapter.ready());
        HighPolishShaderAdapter.beginShaderLoad(false, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN).text());
        assertFalse(HighPolishShaderAdapter.ready());
    }

    @Test void reflectionTintAndBlendingRemainByteExactForTheSeparateMetalAdapter() {
        for (String program : new String[]{"composite", "composite1"}) {
            String source = program.equals("composite") ? COMPOSITE : BLEND;
            for (String input : new String[]{source, source + source, "unknown shader source"}) {
                var result = HighPolishShaderAdapter.adaptFragment(program, input, true);
                assertEquals("OTHER_PROGRAM", result.status());
                assertFalse(result.changed());
                assertSame(input, result.text());
            }
            assertSame(source, HighPolishShaderAdapter.adaptFragment(program, source, false).text());
        }
    }

    @Test void collisionRejectsBeforeAnyShaderIsPatched() {
        for (int id = 12000; id < 12064; id++) {
            assertEquals(HighPolishShaderAdapter.RESERVED_IDS.contains(id), HighPolishShaderAdapter.isReservedMaterial(id));
        }
        for (int used : HighPolishShaderAdapter.RESERVED_IDS) {
            HighPolishShaderAdapter.beginShaderLoad(true, true);
            HighPolishShaderAdapter.acceptMaterialIds(id -> id == used);
            assertSame(TERRAIN, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN).text());
            assertFalse(HighPolishShaderAdapter.ready());
        }
    }

    @Test void matteCoverClassificationChangesOnlyGeometryNotItsSurfaceResponse() {
        assertEquals(12063, HighPolishShaderAdapter.COVER_MATTE_ID);
        assertEquals(1, HighPolishShaderAdapter.COVER_MATTE_ID % 2,
                "Paper-thin Matte covers must not anchor a full reflection voxel");
        assertTrue(HighPolishShaderAdapter.RESERVED_IDS.contains(HighPolishShaderAdapter.COVER_MATTE_ID));
        assertTrue(HighPolishShaderAdapter.isReservedMaterial(HighPolishShaderAdapter.COVER_MATTE_ID));
        String terrain = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true).text();
        String deferred = HighPolishShaderAdapter.adaptFragment("deferred1", DEFERRED, true).text();
        String water = HighPolishShaderAdapter.adaptFragment("gbuffers_water", WATER, true).text();
        for (String transformed : new String[]{terrain, deferred, water}) {
            assertFalse(transformed.contains("12063"),
                    "Matte's geometry ID must never receive a smoothness, colour, mask or Fresnel override");
        }
        assertEquals(1, terrain.split("emission = GetCustomEmission", -1).length - 1);
        assertTrue(terrain.contains("float smoothnessM = pow2(specularMap.r);"));
        assertTrue(terrain.contains("materialMask = specularMap.g - OSIEBCA * 15.0;"),
                "Authored metallic channels and roughness must retain their existing path");
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> id == HighPolishShaderAdapter.COVER_MATTE_ID);
        assertSame(TERRAIN, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN).text());
        assertFalse(HighPolishShaderAdapter.ready(), "Matte ID collisions must reject the whole shader patch");
    }

    @Test void repeatedTransformsAndSpiralPredicateAreIdempotent() {
        String once = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true).text();
        assertSame(once, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", once, true).text());
        HighPolishShaderAdapter.beginShaderLoad(true, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        String spiral = "if (mat == 32120) {}; bool skipPom = mat == 32120 && record < 0;";
        String adapted = HighPolishShaderAdapter.adaptSpiralPredicate(spiral);
        assertEquals(2, adapted.split("mat == 12027", -1).length - 1);
        assertEquals(2, adapted.split("mat == 12035", -1).length - 1);
        assertEquals(2, adapted.split("mat == 12043", -1).length - 1);
        assertSame(adapted, HighPolishShaderAdapter.adaptSpiralPredicate(adapted));
    }

    @Test void solidAndPartialShapesKeepComplementarysLightingConvention() {
        for (Level level : Level.values()) {
            assertEquals(0, HighPolishShaderAdapter.materialId(level, true, false) % 2);
            assertEquals(1, HighPolishShaderAdapter.materialId(level, false, false) % 2);
            assertEquals(1, HighPolishShaderAdapter.materialId(level, false, true) % 2);
            assertEquals(1, HighPolishShaderAdapter.mirrorFrameId(level) % 2);
        }
        assertEquals(12027, HighPolishShaderAdapter.materialId(Level.MIRROR, false, true));
        assertEquals(HighPolishShaderAdapter.RESERVED_IDS.size(), HighPolishShaderAdapter.RESERVED_IDS.stream().distinct().count());
        for (int id : HighPolishShaderAdapter.RESERVED_IDS) assertTrue(id >= 11024 && id < 30000);
    }

    @Test void otherShaderPacksRemainByteExactDuringTheComplementaryTrial() {
        String source = "vec4 SpecularTex = texture2D_POMSwitch(specular, uv, gradient, ifPOM, lod);\n"
                + "SpecularTex.g = max(SpecularTex.g, max(Puddle_shape*0.02,0.02));\n"
                + "gl_FragData[1].rg = SpecularTex.rg;";
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.BLISS, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        var result = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", source);
        assertFalse(result.changed());
        assertFalse(HighPolishShaderAdapter.ready());
        assertFalse(HighPolishShaderAdapter.requested());
        assertSame(source, result.text());
        assertSame(source, HighPolishShaderAdapter.adaptFragment("gbuffers_water", source).text());
        assertSame(source, HighPolishShaderAdapter.adaptFragment("deferred1", source).text());
        assertSame(source, HighPolishShaderAdapter.adaptSpiralPredicate(source));
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.BLISS, false);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        assertSame(source, HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", source).text());
        assertEquals(HighPolishShaderAdapter.Profile.UNSUPPORTED, HighPolishShaderAdapter.profileForProperties("other pack"));
    }

    @Test void mirrorCoatingUsesExistingSampleAndDoesNotPolishTheUnselectedFrame() {
        var result = HighPolishShaderAdapter.adaptFragment("gbuffers_water", WATER, true);
        assertTrue(result.changed());
        for (int id : new int[]{12029, 12031, 12037, 12045}) assertTrue(result.text().contains("mat == " + id));
        assertTrue(result.text().contains("specularMap.g >= 229.5 / 255.0"), "Clear inner glass is non-metallic");
        assertFalse(result.text().contains("texture2D"), "No extra specular texture read");
        assertTrue(result.text().contains("(0.9 - 0.15) / 0.85"));
        String terrain = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", TERRAIN, true).text();
        assertTrue(terrain.contains("mat == 12029"));
        assertFalse(terrain.contains("mat == 12031"), "Normal and aged window frames must remain unchanged");
        String metalBranch = terrain.substring(terrain.indexOf("materialMask = specularMap.g -"));
        for (Level level : Level.values()) {
            assertFalse(metalBranch.contains("mat == " + HighPolishShaderAdapter.mirrorFrameId(level)),
                    "Window coating must not inherit the inlay boost when glass polish is off");
        }
        assertSame(result.text(), HighPolishShaderAdapter.adaptFragment("gbuffers_water", result.text(), true).text());
        for (String unsupported : new String[]{WATER + WATER, "reflectMult = smoothnessD;"}) {
            assertSame(unsupported, HighPolishShaderAdapter.adaptFragment("gbuffers_water", unsupported, true).text());
        }
        assertSame(WATER, HighPolishShaderAdapter.adaptFragment("gbuffers_water", WATER, false).text());
    }

    @Test void glazingPreflightsEveryCompositingAnchorAndResetsWithShaderSelection() {
        String tint = "translucentMult.rgb = mix(translucentMult.rgb, vec3(1.0), min1(pow2(pow2(lViewPos / far))));";
        String blend = "fresnelM = (fresnelM * 0.85 + 0.15) * reflectMult;";
        String source = WATER + "\n" + tint + "\n" + blend;
        String coatingOnly = HighPolishShaderAdapter.adaptFragment("gbuffers_water", source, true).text();
        assertEquals(0.5F, HighPolishShaderAdapter.GLAZING_REFLECTION_FLOOR);
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.COMPLEMENTARY,
                true, true);
        var glazing = HighPolishShaderAdapter.adaptFragment("gbuffers_water", source, true);
        assertTrue(glazing.changed());
        assertTrue(glazing.text().contains("(0.5 + (1.0 - 0.5) * pow(fresnel, 5.0))"));
        assertTrue(glazing.text().indexOf("materialMask = -1.0;") > glazing.text().indexOf("? 1.0 : 0.0;"),
                "The coating's ordinary-pane zero must not overwrite the glass flag");
        assertTrue(glazing.text().indexOf("color.a = color.a *") > glazing.text().indexOf(tint),
                "CU's volumetric tint must still use the authored pane opacity");
        assertTrue(glazing.text().indexOf("fresnelM = erydonGlazingReflection / color.a;") > glazing.text().indexOf(blend));
        assertTrue(glazing.text().contains("color.a > 0.0 && color.a < 1.0"), "Holes and opaque frames stay native");
        assertTrue(glazing.text().contains("smoothnessG = 1.0;"));
        assertTrue(glazing.text().contains("smoothnessD = 1.0;"));
        assertTrue(glazing.text().contains("highlightMult = 1.75;"),
                "The supported shader supplies the old full-smoothness resource baseline itself");
        assertFalse(coatingOnly.contains("highlightMult = 1.75;"), "Glazing off retains native material smoothness");
        int glassFlag = glazing.text().indexOf("materialMask = -1.0;");
        assertTrue(glazing.text().substring(glazing.text().lastIndexOf("if ((mat == 12057", glassFlag), glassFlag)
                .contains("specularMap.g < 229.1 / 255.0"));
        assertFalse(glazing.text().substring(glazing.text().lastIndexOf("if ((mat == 12057", glassFlag), glassFlag)
                .contains("specularMap.r >= 0.99"), "Glazing no longer needs a global specular resource override");
        assertTrue(glazing.text().contains("min(0.99,"), "Avoid CU's exact-one WSR rejection after SNORM quantization");
        assertSame(glazing.text(), HighPolishShaderAdapter.adaptFragment("gbuffers_water", glazing.text(), true).text());
        for (String bad : new String[]{source.replace(tint, ""), source.replace(blend, ""), source + tint, source + blend}) {
            assertSame(bad, HighPolishShaderAdapter.adaptFragment("gbuffers_water", bad, true).text());
        }
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.COMPLEMENTARY,
                true, false);
        assertEquals(coatingOnly, HighPolishShaderAdapter.adaptFragment("gbuffers_water", source, true).text());
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.COMPLEMENTARY, true);
        assertEquals(coatingOnly, HighPolishShaderAdapter.adaptFragment("gbuffers_water", source, true).text(),
                "The two-argument entry point must reset glazing to off");
        HighPolishShaderAdapter.beginShaderLoad(HighPolishShaderAdapter.Profile.UNSUPPORTED,
                true, true);
        HighPolishShaderAdapter.acceptMaterialIds(id -> false);
        assertSame(source, HighPolishShaderAdapter.adaptFragment("gbuffers_water", source).text());
    }
}
