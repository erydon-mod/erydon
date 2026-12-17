package com.oliver.erydon.client.pom;

import net.irisshaders.iris.gl.shader.StandardMacros;
import net.irisshaders.iris.helpers.StringPair;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ComplementaryStoneLightVoxelsTest {
    private static final String TERRAIN = """
            void main() {
                mat = int(mc_Entity.x + 0.5);
                RenderSurface(mat);
            }
            """;
    private static final String COMPUTE = "if (voxel == 1u) { light = vec4(0.0); }";
    private static final String SHADOW = """
            void UpdateVoxelMap(int mat) {
                if (mat == 32000 || mat < 30000 && mat % 2 == 1 || mat < 10000) return;
                if (CheckInsideVoxelVolume(voxelPos)) {
                    int voxelData = GetVoxelIDs(mat);
                    imageStore(voxel_img, ivec3(voxelPos), uvec4(voxelData, 0u, 0u, 0u));
                }
            }
            void main() {
                mat = int(mc_Entity.x + 0.5);
                UpdateVoxelMap(mat);
                UpdateSceneVoxelMap(mat, normal, position.xyz);
            }
            """;

    @AfterEach
    void restoreShaderState() { ComplementaryStoneLightVoxels.reset(); }

    @Test
    void mapsOnlyTheLightVoxelAndRestoresEachOriginalDisplayId() {
        assertTrue(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, SHADOW, COMPUTE));
        String terrain = ComplementaryStoneLightVoxels.adaptVertex("gbuffers_terrain", TERRAIN);
        String shadow = ComplementaryStoneLightVoxels.adaptVertex("shadow", SHADOW);
        assertTrue(terrain.contains("mat = int(mc_Entity.x + 0.5);\n"), "The CTM-POM material anchor is unchanged");
        assertTrue(terrain.contains("int[4](0, 12025, 12033, 12041)"));
        assertTrue(terrain.contains("RenderSurface(mat)"));
        assertFalse(terrain.contains("GetVoxelIDs"));
        assertTrue(shadow.contains("UpdateVoxelMap(erydonVoxelMaterial)"));
        assertTrue(shadow.contains("UpdateSceneVoxelMap(mat, normal, position.xyz)"));
        assertTrue(shadow.contains("int voxelData = mat >= 12066 && mat <= 12072 && mat % 2 == 0 ? 1 : GetVoxelIDs(mat);"));
        assertSame(TERRAIN, ComplementaryStoneLightVoxels.adaptVertex("gbuffers_water", TERRAIN));
    }

    @Test
    void failsClosedForUnknownSourcesMissingVoxelCodeOrAnyReservedId() {
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, SHADOW.replace("voxel_img", "other_img"), COMPUTE));
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, SHADOW.replace("UpdateVoxelMap(mat);", ""), COMPUTE));
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, "/*\nmat = int(mc_Entity.x + 0.5);\n*/\n" + SHADOW, COMPUTE));
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, SHADOW.replace("mat < 10000", "mat < 12068"), COMPUTE));
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(TERRAIN, SHADOW, COMPUTE.replace("1u", "2u")));
        var roots = Set.of("/world0", "/world-1", "/world1");
        var known = Map.of("/world0/gbuffers_terrain.vsh", TERRAIN, "/world-1/gbuffers_terrain.vsh", TERRAIN,
                "/world1/gbuffers_terrain.vsh", TERRAIN, "/world0/shadow.vsh", SHADOW,
                "/world-1/shadow.vsh", SHADOW, "/world1/shadow.vsh", SHADOW,
                "/world0/shadowcomp.csh", COMPUTE, "/world-1/shadowcomp.csh", COMPUTE, "/world1/shadowcomp.csh", COMPUTE);
        ComplementaryStoneLightVoxels.preflight(false, id -> false, roots, known::get);
        assertFalse(ComplementaryStoneLightVoxels.ready());
        for (int reserved : List.of(12066, 12068, 12070, 12072)) {
            ComplementaryStoneLightVoxels.preflight(true, id -> id == reserved, roots, known::get);
            assertFalse(ComplementaryStoneLightVoxels.ready());
        }
        ComplementaryStoneLightVoxels.preflight(true, id -> false, roots, known::get);
        assertTrue(ComplementaryStoneLightVoxels.ready());
        ComplementaryStoneLightVoxels.preflight(true, id -> false, roots,
                path -> path.equals("/world-1/shadow.vsh") ? null : known.get(path));
        assertFalse(ComplementaryStoneLightVoxels.ready());
    }

    @Test
    void checksTheOptionalCutoutMaterialDecodeBeforeSharingAliases() {
        for (String cutout : List.of(TERRAIN, TERRAIN.replace("mc_Entity.x", "other.x"), TERRAIN + "int n = 12066;")) {
            var sources = Map.of("/gbuffers_terrain.vsh", TERRAIN, "/gbuffers_terrain_cutout.vsh", cutout,
                    "/shadow.vsh", SHADOW, "/shadowcomp.csh", COMPUTE);
            ComplementaryStoneLightVoxels.preflight(true, id -> false, Set.of(""), sources::get);
            assertEquals(TERRAIN.equals(cutout), ComplementaryStoneLightVoxels.ready());
        }
    }

    @Test
    void allMaterialFinishesAreEligibleBeforeTheGeometryAndEmissionChecks() {
        for (String id : List.of("aganite_block", "aganite_ashlar_block", "aganite_aged_block", "aganite_hewn_block",
                "aganite_rusticated_block", "aganite_rock_block")) {
            assertTrue(ComplementaryStoneLightVoxels.familyStone("erydon", id), id);
        }
        assertTrue(ComplementaryStoneLightVoxels.familyStone("daedalon", "aganite_aged_panel_georgian"));
        assertFalse(ComplementaryStoneLightVoxels.familyStone("erydon", "aganite_diaphanes_block"));
        assertFalse(ComplementaryStoneLightVoxels.familyStone("erydon", "glazing_aganite"));
        assertFalse(ComplementaryStoneLightVoxels.familyStone("minecraft", "aganite_block"));
        assertFalse(ComplementaryStoneLightVoxels.familyStone("daedalon", "monopteros_part"));
    }

    @Test
    void installedComplementaryVertexSourcesMatchAndCompile() throws Exception {
        assumeTrue(InstalledShaderTestSupport.configured());
        boolean tested = false;
        try {
            for (var path : InstalledShaderTestSupport.shaderPaths()) {
                try (var zip = new ZipFile(path.toFile())) {
                    for (String dimension : List.of("world0", "world-1", "world1")) {
                        String terrain = source(zip, dimension, "gbuffers_terrain.vsh", "512");
                        String shadow = source(zip, dimension, "shadow.vsh", "512");
                        String compute = source(zip, dimension, "shadowcomp.csh", "512");
                        String propagation = zip.getEntry("shaders/" + dimension + "/shadowcomp_a.csh") == null
                                ? null : source(zip, dimension, "shadowcomp_a.csh", "512");
                        boolean supported = ComplementaryStoneLightVoxels.supportsSources(terrain, shadow, compute, propagation);
                        String name = path.getFileName().toString();
                        if (name.contains("r5.10_dev6") || name.contains("r5.11_dev1")) {
                            assertTrue(supported, "Known Complementary voxel contract in " + name + " " + dimension);
                        }
                        if (!supported) continue;
                        assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain,
                                source(zip, dimension, "shadow.vsh", "0"), compute, propagation));
                        validateTerrain(dimension, terrain, source(zip, dimension, "gbuffers_terrain.fsh", "512"));
                        if (zip.getEntry("shaders/" + dimension + "/gbuffers_terrain_cutout.vsh") != null) {
                            String cutout = source(zip, dimension, "gbuffers_terrain_cutout.vsh", "512");
                            assertTrue(ComplementaryStoneLightVoxels.supportsSources(cutout, shadow, compute, propagation));
                            validateTerrain(dimension + " cutout", cutout,
                                    source(zip, dimension, "gbuffers_terrain_cutout.fsh", "512"));
                        }
                        String adaptedShadow = ComplementaryStoneLightVoxels.adaptVertex("shadow", shadow);
                        if (name.contains("r5.11_dev1")) {
                            assertPackedExchange(terrain, shadow, compute, propagation, adaptedShadow);
                        }
                        adaptedShadow = HighPolishShaderAdapter.adaptColumnReflections(adaptedShadow, true).text();
                        InstalledShaderTestSupport.validateProgram(dimension + " shadow", adaptedShadow,
                                source(zip, dimension, "shadow.fsh", "512"));
                        tested = true;
                    }
                }
            }
        } finally {
            InstalledShaderTestSupport.close();
        }
        assumeTrue(tested, "No shader with the supported coloured-light source contract");
    }

    private static void assertPackedExchange(String terrain, String shadow, String compute,
                                             String propagation, String adapted) {
        assertNotNull(propagation);
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain, shadow, compute));
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain, shadow, propagation, compute));
        for (String marker : List.of("imageAtomicCompSwap", "VoxelMapAtomicExchange", "HashVoxelWrite",
                "MarkConflictingBrick", "voxelStampBit")) {
            assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain,
                    shadow.replace(marker, "unexpected"), compute, propagation), marker);
        }
        assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain, shadow,
                compute.replace("actBrickListStart", "unknownQueue"), propagation));
        for (String marker : List.of("voxel_sampler", "32767u", "1u", "GetVoxelVolumeRaw")) {
            assertFalse(ComplementaryStoneLightVoxels.supportsSources(terrain, shadow, compute,
                    propagation.replace(marker, "0u")), marker);
        }
        assertTrue(adapted.contains("UpdateVoxelMap(erydonVoxelMaterial);"));
        assertTrue(adapted.contains("? 1 : GetVoxelIDs(mat);"));
        assertTrue(adapted.contains("VoxelMapAtomicExchange(ivec3(voxelPos), uint(voxelData))"));
        assertTrue(adapted.contains("UpdateSceneVoxelMap(mat, normal, position.xyz)"));
    }

    private static void validateTerrain(String dimension, String vertex, String fragment) {
        String pomVertex = ErydonCuPomShaderBridge.vertexSource();
        String pomFragment = ErydonCuPomShaderBridge.fragmentSource();
        var baseline = ComplementaryUnboundDev5SourceTransformer.transformProgram("gbuffers_terrain",
                vertex, fragment, pomVertex, pomFragment, true);
        String adapted = ComplementaryStoneLightVoxels.adaptVertex("gbuffers_terrain", vertex);
        var pom = ComplementaryUnboundDev5SourceTransformer.transformProgram("gbuffers_terrain",
                adapted, fragment, pomVertex, pomFragment, true);
        assertEquals(baseline.status(), pom.status(), dimension + " independent CTM-POM compatibility");
        var polish = HighPolishShaderAdapter.adaptFragment("gbuffers_terrain", pom.fragmentText(), true);
        var metal = MetallicShaderAdapter.adapt("gbuffers_terrain", pom.vertexText(), polish.text(), true);
        InstalledShaderTestSupport.validateProgram(dimension + " gbuffers_terrain", metal.vertex(), metal.fragment());
    }

    private static String source(ZipFile zip, String dimension, String file, String colouredLighting) throws Exception {
        var renderStages = StandardMacros.getRenderStages().entrySet().stream()
                .map(entry -> new StringPair(entry.getKey(), entry.getValue())).toList();
        return InstalledShaderTestSupport.source(zip, dimension, file, InstalledShaderTestSupport.Options.DEFAULT,
                renderStages, Map.of("COLORED_LIGHTING", colouredLighting, "WORLD_SPACE_REFLECTIONS", "1"));
    }
}
