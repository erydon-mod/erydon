package com.oliver.erydon.client.pom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Exercises production vertex bounds and fragment POM transport across cropped model elements. */
@EnabledIf("configured")
@Execution(ExecutionMode.SAME_THREAD)
class ErydonCuPomElementBoundsTest {
    private static final int ATLAS = 1024;
    private static final List<ErydonCuPomLookupLayout.SpriteBounds> BOUNDS = bounds();
    private static final int[] TILE_SIZES = {16, 32, 64};
    private static final float[] FULL = {0, 0, 1, 1};
    private static final float[][][] BASES = {
            {{1, 0, 0}, {0, 0, 1}, {0, 1, 0}},
            {{1, 0, 0}, {0, 0, -1}, {0, -1, 0}},
            {{-1, 0, 0}, {0, -1, 0}, {0, 0, -1}},
            {{1, 0, 0}, {0, -1, 0}, {0, 0, 1}},
            {{0, 0, 1}, {0, -1, 0}, {-1, 0, 0}},
            {{0, 0, -1}, {0, -1, 0}, {1, 0, 0}}
    };

    static boolean configured() { return InstalledShaderTestSupport.driverValidationEnabled(); }

    @AfterAll static void closeCompiler() { InstalledShaderTestSupport.close(); }

    @Test void adjacentCroppedElementsShareOneHeightDomainAndDepthScale() {
        InstalledShaderTestSupport.ensureContext();
        // Authored Romanesque side elements include this narrow boundary inside a block face.
        float seam = 12.17776f / 16;
        float[] left = {.4f, .15f, seam - .4f, .7f};
        float[] right = {seam, .15f, 1 - seam, .7f};
        try (Gpu gpu = new Gpu()) {
            gpu.basis(BASES[0]);
            for (int phase : new int[]{0, 14, 35}) {
                assertCoplanarSeam(gpu, phase, seam, .4f, left, right);
                // arch_romanesque_top_large.json: south fronts at z=16, x=0..8 and 8..16,
                // y=10.51216..16. World projection gives two crops meeting at U=.5.
                float upperHeight = (16 - 10.51216f) / 16;
                assertCoplanarSeam(gpu, phase, .5f, .15f,
                        new float[]{0, 0, .5f, upperHeight}, new float[]{.5f, 0, .5f, upperHeight});
            }
        }
    }

    private static void assertCoplanarSeam(Gpu gpu, int phase, float seam, float v, float[] left, float[] right) {
        float[] a = gpu.sample(phase, left, seam - .01f, v, .04f, .03f);
        float[] b = gpu.sample(phase, right, seam + .01f, v, .02f, .03f);
        float[] full = gpu.sample(phase, FULL, seam - .01f, v, .04f, .03f);
        assertAtlas(phase, seam + .03f, v + .03f, a);
        assertAtlas(phase, seam + .03f, v + .03f, b);
        assertEquals(a[0], b[0], .000001, "No POM U jump at the internal element seam");
        assertEquals(a[1], b[1], .000001, "No POM V jump at the internal element seam");
        assertEquals(full[0], a[0], .000001, "Cropped and full faces use the same POM depth scale");
        assertEquals(full[1], a[1], .000001, "Cropped and full faces use the same POM depth scale");
        assertEquals(seam - .01f, a[2], .000005, "Left element retains its fullsprite U phase");
        assertEquals(seam + .01f, b[2], .000005, "Right element retains its fullsprite U phase");
        assertEquals(v, a[3], .000005, "Cropped element retains its fullsprite V phase");
    }

    @Test void trueTileEdgesKeepTheirPhaseAcrossSixFacesAndRotatedOrMirroredUvs() {
        InstalledShaderTestSupport.ensureContext();
        try (Gpu gpu = new Gpu()) {
            for (float[][] basis : BASES) {
                for (int phase : new int[]{0, 14, 35}) {
                    gpu.basis(basis);
                    assertAtlas(target(phase, 1, 0), .05f, .4f,
                            gpu.sample(phase, new float[]{.7f, .1f, .3f, .8f}, .98f, .4f, .07f, 0));
                    assertAtlas(target(phase, 0, 1), .4f, .05f,
                            gpu.sample(phase, new float[]{.1f, .7f, .8f, .3f}, .4f, .98f, 0, .07f));
                    gpu.basis(new float[][]{negative(basis[0]), basis[1], basis[2]});
                    assertAtlas(target(phase, -1, 0), .05f, .4f,
                            gpu.sample(phase, FULL, .98f, .4f, .07f, 0));
                    gpu.basis(new float[][]{basis[0], negative(basis[1]), basis[2]});
                    assertAtlas(target(phase, 0, -1), .4f, .05f,
                            gpu.sample(phase, FULL, .4f, .98f, 0, .07f));
                    gpu.basis(new float[][]{basis[1], basis[0], basis[2]});
                    assertAtlas(target(phase, 0, 1), .05f, .4f,
                            gpu.sample(phase, FULL, .98f, .4f, .07f, 0));
                }
            }
        }
    }

    @Test void unknownSpriteRetainsItsOriginalCroppedDomainAndNativeWrap() {
        InstalledShaderTestSupport.ensureContext();
        try (Gpu gpu = new Gpu()) {
            gpu.basis(BASES[0]);
            assertNativeWrap(gpu, -1);
        }
    }

    @Test void displacedSamplesCrossLookupPagesAndReachTheLast64PixelTileInBothDirections() {
        InstalledShaderTestSupport.ensureContext();
        try (Gpu gpu = new Gpu()) {
            gpu.basis(BASES[0]);
            for (int[] size : List.of(new int[]{32768, 16384}, new int[]{16384, 32768}, new int[]{32768, 32768})) {
                int width = size[0], height = size[1];
                int startX = width == 32768 ? 16384 - 64 : 128;
                int startY = height == 32768 ? 16384 - 64 : 128;
                var bounds = new ArrayList<ErydonCuPomLookupLayout.SpriteBounds>();
                for (int i = 0; i < 36; i++) {
                    bounds.add(new ErydonCuPomLookupLayout.SpriteBounds(startX + i % 6 * 64, startY + i / 6 * 64, 64, 64));
                }
                bounds.set(35, new ErydonCuPomLookupLayout.SpriteBounds(width - 64, height - 64, 64, 64));
                gpu.setAtlasSize(width, height);
                gpu.upload(ErydonCuPomLookupLayout.encode(width, height, List.of(bounds)).rgba());
                // These rays cross the horizontal and vertical table boundaries, including the last quadrant.
                for (int phase : new int[]{0, 1, 6, 7, 34, 35}) {
                    for (int[] delta : List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1})) {
                        float[] result = gpu.sample(bounds.get(phase), 0, FULL, .5f, .5f, delta[0], delta[1]);
                        var expected = bounds.get(target(phase, delta[0], delta[1]));
                        assertEquals(expected.x() + 32, result[0] * width, .01, "Neighbour tile X in atlas pixels");
                        assertEquals(expected.y() + 32, result[1] * height, .01, "Neighbour tile Y in atlas pixels");
                    }
                }
            }
        }
    }

    @Test void invalidLookupRetainsTheOriginalCroppedDomainForKnownSprites() {
        InstalledShaderTestSupport.ensureContext();
        try (Gpu gpu = new Gpu()) {
            gpu.basis(BASES[0]);
            byte[] malformed = ErydonCuPomLookupLayout.encode(ATLAS, ATLAS, List.of(BOUNDS)).rgba();
            malformed[0] = 0;
            gpu.upload(malformed);
            for (int phase : new int[]{0, 14, 35}) assertNativeWrap(gpu, phase);
        }
    }

    @Test void tiledGroutAndStoneSampleTheSameHeightFieldAcrossBothStrips() {
        InstalledShaderTestSupport.ensureContext();
        var families = tiledFamilies();
        var groutTiles = tiledGrout();
        var lookup = ErydonCuPomLookupLayout.encode(ATLAS, ATLAS, families,
                List.of(false, false, false), groutTiles);
        try (Gpu gpu = new Gpu()) {
            gpu.upload(lookup.rgba());
            gpu.basis(BASES[0]);
            for (int tier = 0; tier < TILE_SIZES.length; tier++) {
                var stone = families.get(tier).get(14);
                int stoneRecord = tier * 36 + 14;
                float width = (stone.width() == 16 ? 1.0f : 2.0f) / stone.width();
                for (int style = 0; style < 4; style++) {
                    var grout = groutTiles.get(style * 3 + tier);
                    for (int orientation = 0; orientation < 3; orientation++) {
                        int renderType = 512 + stoneRecord * 12 + style * 3 + orientation;
                        float groutU = oriented(width * .75f, orientation == 1);
                        float groutV = oriented(width * .75f, orientation == 2);
                        float stoneU = oriented(width * 1.25f, orientation == 1);
                        float stoneV = oriented(width * 1.25f, orientation == 2);
                        assertTiledSample(gpu, stone, grout, renderType, groutU, .5f, grout, groutU, .5f);
                        assertTiledSample(gpu, stone, grout, renderType, .5f, groutV, grout, .5f, groutV);
                        assertTiledSample(gpu, stone, grout, renderType, stoneU, stoneV, stone, stoneU, stoneV);
                    }
                }
            }
        }
    }

    @Test void tiledRaysCrossTheGroutEdgeWithoutSamplingAnUnrelatedStonePhase() {
        InstalledShaderTestSupport.ensureContext();
        var families = tiledFamilies();
        var groutTiles = tiledGrout();
        var lookup = ErydonCuPomLookupLayout.encode(ATLAS, ATLAS, families,
                List.of(false, false, false), groutTiles);
        try (Gpu gpu = new Gpu()) {
            gpu.upload(lookup.rgba());
            gpu.basis(BASES[0]);
            for (int tier = 0; tier < TILE_SIZES.length; tier++) {
                var stone = families.get(tier).get(14);
                var grout = groutTiles.get(tier);
                int renderType = 512 + (tier * 36 + 14) * 12;
                float halfTexel = .5f / stone.width();
                assertTiledSample(gpu, stone, grout, renderType,
                        1 + halfTexel, .5f, grout, halfTexel, .5f);
                assertTiledSample(gpu, stone, grout, renderType,
                        -halfTexel, .5f, stone, halfTexel, .5f);

                // A payload left over from another source sprite must not bind this face to its grout.
                var unrelated = families.get(tier).get(13);
                assertAtlas(unrelated, halfTexel, .5f,
                        gpu.sample(unrelated, renderType, FULL, .5f, .5f, halfTexel - .5f, 0));
                assertAtlas(unrelated, halfTexel, .5f,
                        gpu.sample(unrelated, renderType, FULL, .5f, .5f, -.75f, 0));
            }
        }
    }

    private static void assertTiledSample(Gpu gpu, ErydonCuPomLookupLayout.SpriteBounds stone,
                                          ErydonCuPomLookupLayout.SpriteBounds grout, int renderType,
                                          float rayU, float rayV, ErydonCuPomLookupLayout.SpriteBounds expected,
                                          float u, float v) {
        // Simulate a ray starting on each cropped draw call, ending at the same local UV.
        float width = (stone.width() == 16 ? 1.0f : 2.0f) / stone.width();
        int orientation = (renderType - 512) % 3;
        float groutStartU = oriented(width * .5f, orientation == 1);
        float[] groutCrop = {orientation == 1 ? 1 - width : 0, .25f, width, .5f};
        float[] fromStone = gpu.sample(stone, renderType, new float[]{.25f, .25f, .5f, .5f},
                .5f, .5f, rayU - .5f, rayV - .5f);
        float[] fromGrout = gpu.sample(grout, renderType, groutCrop,
                groutStartU, .5f, rayU - groutStartU, rayV - .5f);
        assertAtlas(expected, u, v, fromStone);
        assertAtlas(expected, u, v, fromGrout);
        assertEquals(fromStone[0], fromGrout[0], .000001, "Both draws sample the same atlas U");
        assertEquals(fromStone[1], fromGrout[1], .000001, "Both draws sample the same atlas V");
    }

    private static float oriented(float value, boolean flipped) {
        return flipped ? 1 - value : value;
    }

    private static void assertNativeWrap(Gpu gpu, int phase) {
        var bounds = phase < 0 ? new ErydonCuPomLookupLayout.SpriteBounds(512, 512, 16, 16) : BOUNDS.get(phase);
        float[] actual = gpu.sample(phase, new float[]{.2f, .1f, .4f, .6f}, .3f, .4f, .8f, -.75f);
        // Native cropped coordinate (.25,.5) plus ray (.8,-.75) wraps to (.05,.75).
        assertEquals((bounds.x() + (.2 + .05 * .4) * bounds.width()) / ATLAS, actual[0], .000001);
        assertEquals((bounds.y() + (.1 + .75 * .6) * bounds.height()) / ATLAS, actual[1], .000001);
        assertEquals(.25f, actual[2], .00002, "Fallback U remains in the original element domain");
        assertEquals(.5f, actual[3], .00002, "Fallback V remains in the original element domain");
    }

    private static void assertAtlas(int phase, float u, float v, float[] actual) {
        assertAtlas(BOUNDS.get(phase), u, v, actual);
    }

    private static void assertAtlas(ErydonCuPomLookupLayout.SpriteBounds bounds, float u, float v, float[] actual) {
        assertEquals((bounds.x() + u * bounds.width()) / ATLAS, actual[0], .000001, "Transported atlas U");
        assertEquals((bounds.y() + v * bounds.height()) / ATLAS, actual[1], .000001, "Transported atlas V");
    }

    private static int target(int phase, int u, int v) {
        return Math.floorMod(phase / 6 + v, 6) * 6 + Math.floorMod(phase % 6 + u, 6);
    }

    private static float[] negative(float[] value) { return new float[]{-value[0], -value[1], -value[2]}; }

    private static List<ErydonCuPomLookupLayout.SpriteBounds> bounds() {
        List<ErydonCuPomLookupLayout.SpriteBounds> result = new ArrayList<>();
        for (int phase = 0; phase < 36; phase++) {
            int shuffled = phase * 7 % 36;
            result.add(new ErydonCuPomLookupLayout.SpriteBounds(shuffled % 6 * 32, shuffled / 6 * 32, 16, 16));
        }
        return List.copyOf(result);
    }

    private static List<List<ErydonCuPomLookupLayout.SpriteBounds>> tiledFamilies() {
        List<List<ErydonCuPomLookupLayout.SpriteBounds>> families = new ArrayList<>();
        int origin = 0;
        for (int size : TILE_SIZES) {
            List<ErydonCuPomLookupLayout.SpriteBounds> phases = new ArrayList<>();
            for (int phase = 0; phase < 36; phase++) {
                int shuffled = phase * 7 % 36;
                phases.add(new ErydonCuPomLookupLayout.SpriteBounds(
                        origin + shuffled % 6 * size, shuffled / 6 * size, size, size));
            }
            families.add(List.copyOf(phases));
            origin += 6 * size;
        }
        return List.copyOf(families);
    }

    private static List<ErydonCuPomLookupLayout.SpriteBounds> tiledGrout() {
        List<ErydonCuPomLookupLayout.SpriteBounds> tiles = new ArrayList<>();
        for (int style = 0; style < 4; style++) {
            for (int tier = 0; tier < TILE_SIZES.length; tier++) {
                int size = TILE_SIZES[tier];
                tiles.add(new ErydonCuPomLookupLayout.SpriteBounds(
                        style * 192 + tier * 64, 512, size, size));
            }
        }
        return List.copyOf(tiles);
    }

    private static final class Gpu implements AutoCloseable {
        private final int program, vertex, fragment, vao, framebuffer, target, lookup;
        private int atlasWidth, atlasHeight;

        Gpu() {
            String vertexHelper = ErydonCuPomShaderBridge.vertexSource().replace("texture2DLod(", "textureLod(");
            String vertexSource = """
                    #version 330 core
                    uniform ivec2 atlasSize;
                    uniform vec4 testCropBounds;
                    uniform vec2 testAtlasUv;
                    uniform float testRenderType;
                    out vec4 vTexCoordAM;
                    out vec2 testLocalUv;
                    flat out int erydonPomRecord;
                    flat out vec4 erydonPomTiledPartner;
                    flat out int erydonPomTiledMode;
                    """ + vertexHelper + """
                    void main() {
                        vec2 positions[3] = vec2[3](vec2(-1,-1), vec2(3,-1), vec2(-1,3));
                        gl_Position = vec4(positions[gl_VertexID], 0, 1);
                        vTexCoordAM = testCropBounds;
                        vec2 signValue = (testAtlasUv - vTexCoordAM.xy) / vTexCoordAM.zw * 2.0 - 1.0;
                        vec2 radius = vTexCoordAM.zw * 0.5;
                        vec2 midpoint = vTexCoordAM.xy + radius;
                        erydonPomRecord = erydonCtmPomFindRecord(midpoint, vec2(atlasSize));
                        erydonPomTiledPartner = vec4(0.0);
                        erydonPomTiledMode = -1;
                        if (erydonPomRecord >= 0) {
                            bool tiledDraw = erydonCtmPomTiledTag(testRenderType);
                            if (tiledDraw && erydonPomRecord < ERYDON_CTM_POM_TILE_LOCAL)
                                erydonPomRecord += ERYDON_CTM_POM_TILE_LOCAL;
                            erydonCtmPomApplyExactBounds(testAtlasUv, vec2(atlasSize), erydonPomRecord,
                                    vTexCoordAM, signValue, radius, midpoint);
                            if (tiledDraw)
                                erydonCtmPomReadTiledPair(testRenderType, erydonPomRecord, vec2(atlasSize),
                                        erydonPomTiledPartner, erydonPomTiledMode);
                        }
                        testLocalUv = signValue * 0.5 + 0.5;
                    }
                    """;
            String fragmentHelper = ErydonCuPomShaderBridge.fragmentSource().replace("texture2D(", "texture(");
            String fragmentSource = """
                    #version 330 core
                    uniform ivec2 atlasSize;
                    uniform mat4 gbufferModelViewInverse;
                    uniform vec3 tangent, binormal, normal;
                    uniform vec2 testRayOffset;
                    in vec4 vTexCoordAM;
                    in vec2 testLocalUv;
                    flat in int erydonPomRecord;
                    flat in vec4 erydonPomTiledPartner;
                    flat in int erydonPomTiledMode;
                    out vec4 result;
                    """ + fragmentHelper + """
                    void main() {
                        result = vec4(erydonCtmPomAtlasUv(testLocalUv + testRayOffset), testLocalUv);
                    }
                    """;
            vertex = compile(GL20.GL_VERTEX_SHADER, vertexSource);
            fragment = compile(GL20.GL_FRAGMENT_SHADER, fragmentSource);
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vertex);
            GL20.glAttachShader(program, fragment);
            GL20.glLinkProgram(program);
            assertEquals(GL11.GL_TRUE, GL20.glGetProgrami(program, GL20.GL_LINK_STATUS), GL20.glGetProgramInfoLog(program));
            vao = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vao);
            target = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, target);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, 1, 1, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
            framebuffer = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, target, 0);
            assertEquals(GL30.GL_FRAMEBUFFER_COMPLETE, GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER));
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glViewport(0, 0, 1, 1);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL20.glUseProgram(program);
            lookup = GL11.glGenTextures();
            upload(ErydonCuPomLookupLayout.encode(ATLAS, ATLAS, List.of(BOUNDS)).rgba());
            GL20.glUniform1i(uniform("erydonCtmPomLookup"), 0);
            setAtlasSize(ATLAS, ATLAS);
            GL20.glUniformMatrix4fv(uniform("gbufferModelViewInverse"), false,
                    new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
        }

        void upload(byte[] rgba) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, lookup);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            ByteBuffer bytes = BufferUtils.createByteBuffer(rgba.length);
            bytes.put(rgba).flip();
            int width = ErydonCuPomLookupLayout.LOOKUP_WIDTH;
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, rgba.length / (width * 4),
                    0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
        }

        void setAtlasSize(int width, int height) {
            atlasWidth = width;
            atlasHeight = height;
            GL20.glUniform2i(uniform("atlasSize"), width, height);
        }

        void basis(float[][] value) {
            GL20.glUniform3fv(uniform("tangent"), value[0]);
            GL20.glUniform3fv(uniform("binormal"), value[1]);
            GL20.glUniform3fv(uniform("normal"), value[2]);
        }

        float[] sample(int phase, float[] crop, float u, float v, float rayU, float rayV) {
            var bounds = phase < 0 ? new ErydonCuPomLookupLayout.SpriteBounds(512, 512, 16, 16) : BOUNDS.get(phase);
            return sample(bounds, 0, crop, u, v, rayU, rayV);
        }

        float[] sample(ErydonCuPomLookupLayout.SpriteBounds bounds, int renderType,
                       float[] crop, float u, float v, float rayU, float rayV) {
            GL20.glUniform4f(uniform("testCropBounds"), (bounds.x() + crop[0] * bounds.width()) / atlasWidth,
                    (bounds.y() + crop[1] * bounds.height()) / atlasHeight,
                    crop[2] * bounds.width() / atlasWidth, crop[3] * bounds.height() / atlasHeight);
            GL20.glUniform2f(uniform("testAtlasUv"), (bounds.x() + u * bounds.width()) / atlasWidth,
                    (bounds.y() + v * bounds.height()) / atlasHeight);
            GL20.glUniform1f(uniform("testRenderType"), renderType);
            GL20.glUniform2f(uniform("testRayOffset"), rayU, rayV);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
            FloatBuffer pixel = BufferUtils.createFloatBuffer(4);
            GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RGBA, GL11.GL_FLOAT, pixel);
            float[] result = new float[4];
            pixel.get(result);
            return result;
        }

        private int uniform(String name) { return GL20.glGetUniformLocation(program, name); }

        @Override public void close() {
            GL20.glUseProgram(0);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            GL30.glBindVertexArray(0);
            GL30.glDeleteFramebuffers(framebuffer);
            GL11.glDeleteTextures(target);
            GL11.glDeleteTextures(lookup);
            GL30.glDeleteVertexArrays(vao);
            GL20.glDeleteProgram(program);
            GL20.glDeleteShader(vertex);
            GL20.glDeleteShader(fragment);
        }

        private static int compile(int type, String source) {
            int shader = GL20.glCreateShader(type);
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            assertEquals(GL11.GL_TRUE, GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS), GL20.glGetShaderInfoLog(shader));
            return shader;
        }
    }
}
