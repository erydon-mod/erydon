package com.oliver.erydon.client.pom.ordinary;

import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class OrdinaryTerrainRouteTest {
    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void launchVetoIsReadOnceAndWinsOverExperimentalOptInWithoutGL() throws Exception {
        String disable = "erydon.disable.ordinaryTerrain";
        String optIn = "erydon.experimental.complementaryTerrain";
        String oldDisable = System.getProperty(disable);
        String oldOptIn = System.getProperty(optIn);
        // Use the real class with no game or GL classes visible. A veto must
        // return before consulting the active Iris pipeline, even on reload.
        var urls = new java.net.URL[]{
                TerrainRouteProfile.class.getProtectionDomain().getCodeSource().getLocation(),
                org.slf4j.LoggerFactory.class.getProtectionDomain().getCodeSource().getLocation()};
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        try (var loader = new java.net.URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            // Keep SLF4J's service lookup inside the same isolated loader.
            thread.setContextClassLoader(loader);
            System.setProperty(disable, "true");
            System.setProperty(optIn, "true");
            var route = Class.forName(TerrainRouteProfile.class.getName(), true, loader);
            var enabled = route.getMethod("enabled");
            assertEquals(false, enabled.invoke(null));
            System.clearProperty(disable);
            assertEquals(false, enabled.invoke(null));
        } finally {
            thread.setContextClassLoader(previousLoader);
            if (oldDisable == null) System.clearProperty(disable); else System.setProperty(disable, oldDisable);
            if (oldOptIn == null) System.clearProperty(optIn); else System.setProperty(optIn, oldOptIn);
        }
    }

    @Test
    void terrainOptInIsLocalToOneInstanceAndDefaultsOff(@TempDir Path root) throws Exception {
        Path config = Files.createDirectory(root.resolve("config"));
        Path file = config.resolve("erydon-complementary.properties");
        assertFalse(TerrainRouteProfile.experimentalTerrainEnabled(config));
        Files.writeString(file, "experimentalTerrain=true\n");
        assertTrue(TerrainRouteProfile.experimentalTerrainEnabled(config));
        assertFalse(TerrainRouteProfile.experimentalTerrainEnabled(root));
        Files.writeString(file, "experimentalTerrain=false\n");
        assertFalse(TerrainRouteProfile.experimentalTerrainEnabled(config));
        Files.writeString(file, "experimentalTerrain=maybe\n");
        assertFalse(TerrainRouteProfile.experimentalTerrainEnabled(config));
    }

    @Test
    void candidatePackKeepsItsCertifiedSourceBeforeTheRendererIsKnown() {
        assertTrue(TerrainRouteProfile.preserveTerrainSource("ComplementaryUnbound_r5.10_dev6.zip"));
        assertTrue(TerrainRouteProfile.preserveTerrainSource(""));
        assertFalse(TerrainRouteProfile.preserveTerrainSource("ComplementaryUnbound_r5.10.1.zip"));
        assertFalse(TerrainRouteProfile.preserveTerrainSource("ComplementaryReimagined_r5.9.3.zip"));
    }

    @Test
    void packedMidpointsAgreeWithTheRecordRectangle() {
        int[] table = table();
        PackedMetalAtlas atlas = PackedMetalAtlas.read(1024, 1, i -> table[i]);
        assertNotNull(atlas);
        ByteBuffer data = ByteBuffer.allocate(PackedMetalAtlas.STRIDE * 4).order(ByteOrder.nativeOrder());
        for (int u = 0; u < 65536; u++) {
            data.putInt(PackedMetalAtlas.MID_U, u);
            // A zero table cell or a midpoint outside the sole [20,21) record both produce zero info.
            int x = u * 32 >>> 15;
            assertEquals(u < 32768 && x != 20, atlas.ordinaryVertex(data, 0));
        }
        data.putInt(PackedMetalAtlas.MID_U, 0);
        assertTrue(atlas.ordinarySlice(data, 0, 4));
        data.putInt(PackedMetalAtlas.STRIDE * 3 + PackedMetalAtlas.MID_U, 20 << 10);
        assertFalse(atlas.ordinarySlice(data, 0, 4));
        assertNull(atlas.ordinaryRuns(data, 0, 4, 1, 1));
        assertNull(atlas.ordinaryRuns(data, 1, 4, 1, 1));
    }

    @Test
    void malformedOrUnrecognizedAtlasFallsBack() {
        int[] table = table();
        assertNull(PackedMetalAtlas.read(512, 1, i -> table[i]));
        table[5] = 7; // Not aligned to a five-word record.
        assertNull(PackedMetalAtlas.read(1024, 1, i -> table[i]));
        table[3] = 0;
        assertNull(PackedMetalAtlas.read(1024, 1, i -> table[i]));
        assertNull(OrdinaryTerrainShaders.select("changed vertex", "changed fragment"));
        assertNull(OrdinaryTerrainShaders.select("changed vertex", "changed fragment", true));
        assertNull(OrdinaryTerrainShaders.select(null, "missing vertex", true));
        assertNull(OrdinaryTerrainShaders.select("missing fragment", null, true));
        assertNull(OrdinaryTerrainShaders.select("vertex", "void GetCustomMaterials(", true));
    }

    @Test
    void splittingRetainsOriginalAbsoluteVerticesAndIndexOrder() {
        var plan = new TerrainDrawPlan();
        int[] starts = {1, 4};
        assertTrue(plan.addRanges(80, 36, 0, 2, i -> starts[i], i -> 1));
        var actual = new MultiDrawBatch(plan.size());
        try {
            plan.copyTo(actual, 0, plan.size());
            assertEquals(5, actual.size);
            int consumed = 0;
            for (int i = 0; i < actual.size; i++) {
                int base = MemoryUtil.memGetInt(actual.pBaseVertex + i * 4L);
                int count = MemoryUtil.memGetInt(actual.pElementCount + i * 4L);
                assertEquals(0, MemoryUtil.memGetAddress(actual.pElementPointer + (long) i * Pointer.POINTER_SIZE));
                assertEquals(80 + 4 * consumed, base);
                assertEquals(i % 2 == 1, plan.ordinaryAt(i));
                consumed += count / 6;
            }
            assertEquals(6, consumed);
            assertFalse(plan.addRanges(80, 36, 48, 2, i -> starts[i], i -> 1));
            assertFalse(plan.addRanges(80, 36, 0, 2, i -> starts[1 - i], i -> 1));
            assertEquals(5, plan.size());
        } finally {
            actual.delete();
        }
    }

    @Test
    void materialConstantsDoNotChangeAlphaOrPomCode() {
        String alpha = "if (color.a < threshold) discard;";
        String pom = "erydonReadMetal(texCoordM, atlas, bounds, info, mean);";
        String body = "if (erydonInlayActive) runInlay();\n".repeat(9);
        String before = "flat in ivec4 erydonMetalInfo;\n";
        String shader = before + "void GetCustomMaterials(){\nivec4 erydonInfo = erydonMetalInfo;\n"
                + body + pom + "\n}\n" + alpha;
        String actual = OrdinaryTerrainShaders.specialize(shader);
        assertEquals(before + "const bool erydonOrdinaryInlayInactive = false;\nvoid GetCustomMaterials(){\n"
                + "ivec4 erydonInfo = ivec4(0);\n" + body.replace("erydonInlayActive", "erydonOrdinaryInlayInactive")
                + pom + "\n}\n" + alpha, actual);
        assertThrows(IllegalArgumentException.class, () -> OrdinaryTerrainShaders.specialize(shader.replace(pom, alpha)));
        // The right number of references alone cannot certify a new shader.
        assertNull(OrdinaryTerrainShaders.select("vertex", shader, true));
    }

    /** External post-Iris SOLID fixtures only. Never store pack sources in the mod. */
    @Test
    @EnabledIfEnvironmentVariable(named = "ERYDON_CU_TERRAIN_DIR", matches = ".+")
    void additionalProfilesRequireAnIntactLookupAndMaterialProgram() throws Exception {
        Path root = Path.of(System.getenv("ERYDON_CU_TERRAIN_DIR"));
        int checked = 0;
        try (var files = Files.walk(root)) {
            for (Path path : files.filter(f -> f.endsWith("gbuffers_terrain.vsh")).toList()) {
                String vertex = Files.readString(path);
                String fragment = Files.readString(path.resolveSibling("gbuffers_terrain.fsh"));
                var candidate = OrdinaryTerrainShaders.select(vertex, fragment, true);
                if (!Files.exists(path.resolveSibling("ordinary.fsh"))) {
                    assertNull(candidate, path.toString());
                    continue;
                }
                assertNotNull(candidate, path.toString());
                assertEquals(vertex, candidate.vertex());
                assertEquals(fragment, candidate.original());
                assertEquals(Files.readString(path.resolveSibling("ordinary.fsh")), candidate.alternative());
                if (checked == 0) {
                    String fade = "parallaxFade = pow2(lViewPos / ";
                    int start = fragment.indexOf(fade);
                    assertTrue(start >= 0);
                    String original = fragment.substring(start, fragment.indexOf(");", start) + 2);
                    for (int distance : new int[]{16, 24, 32, 48, 64, 128, 256, 512, 1024}) {
                        String configured = fade + distance + ");";
                        var adjusted = OrdinaryTerrainShaders.select(vertex, fragment.replace(original, configured), true);
                        assertNotNull(adjusted);
                        assertEquals(candidate.alternative().replace(original, configured), adjusted.alternative());
                    }
                    for (String invalid : new String[]{"0", "49", "48 + 1", "48) * pow2(lViewPos"}) {
                        assertNull(OrdinaryTerrainShaders.select(vertex,
                                fragment.replace(original, fade + invalid + ");"), true));
                    }
                }
                assertNull(OrdinaryTerrainShaders.select(vertex, candidate.alternative(), true));
                assertNull(OrdinaryTerrainShaders.select(vertex.replace("3.0517578E-5f", "0.001f"), fragment, true));
                assertNull(OrdinaryTerrainShaders.select(vertex.replace("pixel.x / 16", "pixel.x / 8"), fragment, true));
                assertNull(OrdinaryTerrainShaders.select(vertex, fragment.replace("erydonMetalInfo.x == 1 &&",
                        "erydonMetalInfo.x == 0 &&"), true));
                assertNull(OrdinaryTerrainShaders.select(vertex, fragment + "\nint id = gl_PrimitiveID;", true));
                assertNull(OrdinaryTerrainShaders.select(vertex, fragment + "\n#define erydonInlayActive true", true));
                assertNull(OrdinaryTerrainShaders.select(vertex + "\n#extension GL_ARB_shader_clock: enable", fragment, true));
                assertNull(OrdinaryTerrainShaders.select(vertex + "\nint id = gl_Vertex\\\nID;", fragment, true));
                checked++;
            }
        }
        assertTrue(checked > 0, "No positive post-Iris SOLID fixtures");
    }

    /** Run on a captured program pair without including a third-party shaderpack in this repository. */
    public static void main(String[] paths) throws Exception {
        String vertex = Files.readString(Path.of(paths[0]));
        String fragment = Files.readString(Path.of(paths[1]));
        String expected = Files.readString(Path.of(paths[2]));
        var candidate = OrdinaryTerrainShaders.select(vertex, fragment);
        assertNotNull(candidate);
        assertEquals(fragment, candidate.original());
        assertEquals(expected, candidate.alternative());
        assertNull(OrdinaryTerrainShaders.select(vertex, fragment + "\n"));
        assertNull(OrdinaryTerrainShaders.select(vertex + "\n", fragment));
        System.out.println("Production selector and generated shader match the captured GL programs exactly.");
    }

    private static int[] table() {
        int[] table = new int[1024];
        table[0] = 32 | 16 << 16;
        table[1] = 2 | 1 << 16;
        table[2] = 6;
        table[3] = 0x0154454d;
        table[5] = 6;
        table[6] = 20;
        table[7] = 1 | 1 << 16;
        return table;
    }
}
