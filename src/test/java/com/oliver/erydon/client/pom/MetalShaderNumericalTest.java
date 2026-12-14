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
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Numerical offscreen proof of the actual shader helpers, not a visual acceptance test. */
@EnabledIf("configured")
@Execution(ExecutionMode.SAME_THREAD)
class MetalShaderNumericalTest {
    static boolean configured() { return InstalledShaderTestSupport.driverValidationEnabled(); }

    @AfterAll static void closeCompiler() { InstalledShaderTestSupport.close(); }

    @Test void realGpuReadsCpuCoveragePyramidAndReconstructsOpposedSubpixelBevels() throws Exception {
        InstalledShaderTestSupport.ensureContext();
        byte[] line = new byte[64 * 64];
        for (int y = 0; y < 64; y++) line[y * 64 + 31] = (byte) 255;
        byte[] solid = new byte[16 * 16];
        Arrays.fill(solid, (byte) 255);
        byte[] line32 = new byte[32 * 32], line16 = new byte[16 * 16];
        for (int y = 0; y < 32; y++) line32[y * 32 + 15] = (byte) 255;
        for (int y = 0; y < 16; y++) line16[y * 16 + 7] = (byte) 255;
        var lookup = MetallicLookupLayout.encode(128, 64, List.of(
                new MetallicLookupLayout.SpriteData(0, 0, 64, 64, 2, 1, 0, false, line, 0xff2f89dd),
                new MetallicLookupLayout.SpriteData(64, 0, 16, 16, 3, 2, 0, false, solid),
                new MetallicLookupLayout.SpriteData(80, 0, 16, 16, 3, 0, 0, false, solid),
                new MetallicLookupLayout.SpriteData(64, 16, 32, 32, 2, 1, 0, false, line32),
                new MetallicLookupLayout.SpriteData(96, 16, 16, 16, 2, 1, 0, false, line16)));

        int program = 0, vertex = 0, fragment = 0, vao = 0, framebuffer = 0, target = 0, texture = 0;
        int albedoAtlas = 0, normalAtlas = 0, specularAtlas = 0;
        try {
            String helper = resource("erydon_metal_lookup.glsl");
            String vertexSource = "#version 330 core\n" + helper + """
                    uniform vec2 testUv;
                    flat out ivec4 erydonMetalBounds;
                    flat out ivec4 erydonMetalInfo;
                    flat out ivec2 erydonMetalAtlas;
                    flat out vec3 erydonMetalAlbedoMean;
                    void main() {
                        ivec4 header = erydonMetalBytes(0);
                        erydonMetalAtlas = ivec2(erydonMetalU16(header.xy), erydonMetalU16(header.zw));
                        erydonReadMetal(testUv, erydonMetalAtlas, erydonMetalBounds, erydonMetalInfo, erydonMetalAlbedoMean);
                        vec2 positions[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
                        gl_Position = vec4(positions[gl_VertexID], 0.0, 1.0);
                    }
                    """;
            String fragmentSource = "#version 330 core\n" + helper + resource("erydon_metal_fragment.glsl")
                    + resource("erydon_inlay_projection.glsl") + """
                    uniform sampler2D tex;
                    uniform sampler2D normals;
                    uniform sampler2D specular;
                    uniform vec2 testGrooveStart;
                    uniform vec2 testGrooveRay;
                    uniform vec3 testView;
                    uniform float testDistance;
                    uniform int testRibbon;
                    uniform mat2 testRibbonToBase;
                    uniform vec2 testBaseLocal;
                    uniform vec3 testProjectionWorld, testProjectionMidBlock, testProjectionNormal;
                    uniform float testRenderType;
                    uniform int testNeighbourPhases;
                    const float ERYDON_INLAY_POM_DISTANCE = 32.0;
                    const float ERYDON_INLAY_POM_DEPTH = 1.0;
                    vec4 erydonInlayBaseBounds = vec4(64, 0, 16, 16);
                    int erydonInlaySubstrateRecord = 0;
                    int erydonInlayRibbon = 0;
                    vec2 erydonInlayBaseLocal = vec2(0.0);
                    vec2 texCoord, dcdx = vec2(0.0), dcdy = vec2(0.0);
                    vec3 viewVector;
                    vec4 glColor = vec4(1.0);
                    vec4 erydonInlayNormalSample, erydonInlaySpecularSample;
                    float erydonInlayMetalCoverage;
                    vec3 erydonInlayWallNormal;
                    // This fixture supplies one substrate tile; the real transport/phase mapping is tested separately.
                    bool erydonCtmPomRepeatDelta(vec2 tiles, out vec2 delta) { delta = vec2(0.0); return false; }
                    float erydonCtmPomRecordCount() { return testNeighbourPhases == 1 ? 36.0 : 1.0; }
                    vec4 erydonCtmPomReadBoundsPx(float record) {
                        if (testNeighbourPhases == 1) {
                            if (record == 1.0) return vec4(80, 0, 16, 16);
                            if (record == 5.0) return vec4(96, 0, 16, 16);
                            if (record == 6.0) return vec4(80, 16, 16, 16);
                            if (record == 30.0) return vec4(96, 16, 16, 16);
                        }
                        return erydonInlayBaseBounds;
                    }
                    """ + MetallicShaderAdapter.inlaySource(false) + """
                    uniform vec2 testUv;
                    uniform vec2 testDx;
                    uniform vec2 testDy;
                    uniform int testMode;
                    uniform vec3 testSampledAlbedo;
                    uniform vec3 testTint;
                    uniform float testCoverage;
                    uniform vec3 testMetalComponent;
                    uniform vec3 testLight;
                    uniform float testRoughness;
                    uniform vec3 testNativeNormal;
                    uniform int testKind;
                    layout(location = 0) out vec4 result;
                    void main() {
                        result = vec4(0.0);
                        if (erydonMetalInfo.x == 0) return;
                        float coverage = erydonMetalMask(testUv, erydonMetalBounds, erydonMetalInfo, testDx, testDy);
                        if (testMode == 1) {
                            vec2 bevel = erydonMetalBevel(testUv, erydonMetalBounds, erydonMetalInfo, 0.0);
                            result = vec4(bevel, coverage, 1.0);
                        } else if (testMode == 2) {
                            result = vec4(erydonMetalAlbedoMean, 1.0);
                        } else if (testMode == 3) {
                            result = vec4(erydonMetalAlbedo(testSampledAlbedo, erydonMetalAlbedoMean,
                                    erydonConductorF0(1, testSampledAlbedo), testCoverage, testTint), 1.0);
                        } else if (testMode == 4) {
                            result = vec4(erydonMetalBroadLighting(testSampledAlbedo, testMetalComponent,
                                    testLight, testRoughness), 1.0);
                        } else if (testMode == 5) {
                            result = vec4(erydonMetalNormal(testNativeNormal, vec2(0.25, -0.15), testKind), 1.0);
                        } else if (testMode == 6 || testMode == 7) {
                            vec2 hit;
                            vec3 wall;
                            float floorHit = erydonInlayTraceGroove(testGrooveStart, testGrooveRay, hit, wall);
                            result = testMode == 6 ? vec4(hit, floorHit, wall.x) : vec4(wall, floorHit);
                        } else if (testMode >= 8) {
                            texCoord = testUv;
                            viewVector = testView;
                            dcdx = testDx / vec2(erydonMetalAtlas);
                            dcdy = testDy / vec2(erydonMetalAtlas);
                            erydonInlayRibbon = testRibbon;
                            if (testRibbon == 1) {
                                vec2 delta = dcdx * (gl_FragCoord.x - 0.5) + dcdy * (gl_FragCoord.y - 0.5);
                                texCoord += delta;
                                vec2 plane = delta * vec2(erydonMetalAtlas) / vec2(erydonMetalBounds.zw);
                                if (testMode == 15) {
                                    // Constant-height centre tread. Run the actual projection through the
                                    // derivative frame instead of supplying an already-correct matrix.
                                    erydonInlayBaseLocal = erydonInlayProjectBase(
                                            testProjectionWorld + vec3(plane.x, 0.0, plane.y),
                                            testProjectionMidBlock, testProjectionNormal);
                                } else erydonInlayBaseLocal = testBaseLocal + testRibbonToBase * plane;
                            }
                            vec2 sampledUv = testUv;
                            vec4 color = vec4(0.0);
                            erydonInlayTrace(sampledUv, color, testDistance);
                            if (testMode == 8) result = color;
                            else if (testMode == 9) result = vec4(erydonInlayWallNormal, erydonInlayMetalCoverage);
                            else if (testMode == 11) result = vec4(vec3(erydonInlayShadow(testLight, 0.0)), erydonInlayMetalCoverage);
                            else if (testMode == 12 || testMode == 15) result = vec4(erydonInlayNormalSample.rg, erydonInlaySpecularSample.g, erydonInlayNormalSample.a);
                            else if (testMode == 13) result = vec4(erydonInlayProjectBase(testProjectionWorld, testProjectionMidBlock, testProjectionNormal), 0.0, 1.0);
                            else if (testMode == 14) {
                                int ribbon;
                                int record = erydonInlayDecodeRecord(testRenderType, ribbon);
                                result = vec4(float(record), float(ribbon), 0.0, 1.0);
                            }
                            else result = vec4(sampledUv, erydonInlaySpecularSample.g, erydonInlayNormalSample.a);
                        } else {
                            result = vec4(coverage, float(erydonMetalInfo.x), float(erydonMetalInfo.y), 1.0);
                        }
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
            texture = GL11.glGenTextures();
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            uploadLookup(lookup);

            target = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, target);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, 1, 1, 0,
                    GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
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
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "erydonMetalLookup"), 0);
            albedoAtlas = atlas(program, "tex", 1, new int[]{204, 102, 26, 255}, new int[]{51, 77, 102, 255});
            normalAtlas = atlas(program, "normals", 2, new int[]{185, 128, 255, 255}, new int[]{128, 128, 255, 255});
            specularAtlas = atlas(program, "specular", 3, new int[]{230, 255, 0, 255}, new int[]{80, 10, 0, 255});
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);

            float[] close = sample(program, 31.5f, 32.5f, 0.1f, 0, 0, 0.1f, 0);
            assertArrayEquals(new float[]{1, 2, 1, 1}, close, 0.00001f);

            // Mip 2 has exactly a quarter-metal footprint, unlike categorical PBR mips.
            float[] minified = sample(program, 30, 30, 4, 0, 0, 4, 0);
            assertEquals(64.0f / 255.0f, minified[0], 0.00001f);
            float diagonal = (float) Math.sqrt(8.0);
            float[] rotated = sample(program, 30, 30, diagonal, diagonal, -diagonal, diagonal, 0);
            assertEquals(minified[0], rotated[0], 0.00001f, "Rotating an isotropic footprint must not change its mip");

            float[] left = sample(program, 31.05f, 32.5f, 0, 0, 0, 0, 1);
            float[] right = sample(program, 31.95f, 32.5f, 0, 0, 0, 0, 1);
            assertTrue(left[0] < -0.1f && right[0] > 0.1f, "One-texel strips need distinct left/right slopes");
            assertEquals(-left[0], right[0], 0.00002f);
            assertEquals(0, left[1], 0.00001f);
            assertEquals(1, left[2], 0.00001f, "Bevel shaping must not reduce the source silhouette");

            assertArrayEquals(new float[]{1, 3, 2, 1}, sample(program, 72, 8, 16, 0, 0, 16, 0), 0.00001f);
            assertArrayEquals(new float[4], sample(program, 104, 8, 0, 0, 0, 0, 0), 0.00001f,
                    "Unknown sprites stay outside the metal path");
            assertArrayEquals(new float[4], sample(program, 88, 8, 0, 0, 0, 0, 0), 0.00001f,
                    "Unknown alloys must not be shaded as silver in later passes");

            float[] mean = {221.0f / 255.0f, 137.0f / 255.0f, 47.0f / 255.0f};
            assertArrayEquals(new float[]{mean[0], mean[1], mean[2], 1},
                    sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 2), 0.00001f,
                    "The fifth record texel must preserve authored metal mean RGB in channel order");
            assertArrayEquals(new float[]{230.0f / 255.0f, 230.0f / 255.0f, 230.0f / 255.0f, 1},
                    sample(program, 72, 8, 0, 0, 0, 0, 2), 0.00001f,
                    "The compatibility constructor must also write its default mean colour");

            float[] stone = {0.35f, 0.4f, 0.45f};
            float[] f0 = {0.92f, 0.418036f, 0.00975945f};
            for (float[] tint : List.of(new float[]{1, 1, 1}, new float[]{0.6f, 0.8f, 0.9f})) {
                for (float coverage : new float[]{0, 0.25f, 1}) {
                    float[] sampled = new float[3];
                    float[] expected = new float[]{0, 0, 0, 1};
                    for (int channel = 0; channel < 3; channel++) {
                        sampled[channel] = ((1 - coverage) * stone[channel] + coverage * mean[channel]) * tint[channel];
                        expected[channel] = ((1 - coverage) * stone[channel]
                                + coverage * (float) Math.pow(f0[channel], 1.0 / 2.2)) * tint[channel];
                    }
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testSampledAlbedo"), sampled[0], sampled[1], sampled[2]);
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testTint"), tint[0], tint[1], tint[2]);
                    GL20.glUniform1f(GL20.glGetUniformLocation(program, "testCoverage"), coverage);
                    float[] corrected = sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 3);
                    assertArrayEquals(expected, corrected, 0.00001f,
                            "Replace only the metal contribution; retain stone and apply tint once at coverage " + coverage);
                    if (coverage == 1) {
                        double red = corrected[0] / tint[0], green = corrected[1] / tint[1];
                        assertEquals(160.0 / 229.0, green / red, 0.0001,
                                "Bronze must retain the authored gold hue instead of a pale cream replacement");
                        assertEquals(29.0 / 229.0, (corrected[2] / tint[2]) / red, 0.0001,
                                "Bronze must retain the blue proportion of canonical #e5a01d");
                    }
                    if (coverage == 0) {
                        for (int channel = 0; channel < 3; channel++) {
                            assertEquals(Float.floatToIntBits(sampled[channel]), Float.floatToIntBits(corrected[channel]),
                                    "Zero coverage must preserve the original sampled colour exactly");
                        }
                    }
                }
            }

            float[] metal = {0.7f, 0.5f, 0.25f};
            for (float roughness : new float[]{2.0f / 255, 0.22f, 0.65f}) {
                for (float coverage : new float[]{0, 0.25f, 1}) {
                    for (float[] light : List.of(new float[]{0, 0, 0}, new float[]{0.4f, 0.7f, 0.9f})) {
                        float[] component = new float[3], lit = new float[3], expected = {0, 0, 0, 1};
                        float broad = (float) Math.pow(Math.max(roughness * roughness, 0.06), 1.0 / 2.2);
                        for (int channel = 0; channel < 3; channel++) {
                            component[channel] = coverage * metal[channel];
                            lit[channel] = ((1 - coverage) * stone[channel] + component[channel]) * light[channel];
                            expected[channel] = (1 - coverage) * stone[channel] * light[channel]
                                    + component[channel] * light[channel] * broad;
                        }
                        GL20.glUniform3f(GL20.glGetUniformLocation(program, "testSampledAlbedo"), lit[0], lit[1], lit[2]);
                        GL20.glUniform3f(GL20.glGetUniformLocation(program, "testMetalComponent"), component[0], component[1], component[2]);
                        GL20.glUniform3f(GL20.glGetUniformLocation(program, "testLight"), light[0], light[1], light[2]);
                        GL20.glUniform1f(GL20.glGetUniformLocation(program, "testRoughness"), roughness);
                        float[] broadResult = sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 4);
                        assertArrayEquals(expected, broadResult, 0.00001f,
                                "Only metal diffuse is replaced; stone survives and dark lighting creates no constant glow");
                        if (coverage == 0) for (int channel = 0; channel < 3; channel++) {
                            assertEquals(Float.floatToIntBits(lit[channel]), Float.floatToIntBits(broadResult[channel]));
                        }
                    }
                }
            }

            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testNativeNormal"), 0.8f, 0, 0.6f);
            for (int kind : new int[]{2, 3}) {
                GL20.glUniform1i(GL20.glGetUniformLocation(program, "testKind"), kind);
                float[] normal = sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 5);
                assertArrayEquals(new float[]{0.8f, 0, 0.6f, 1}, normal, 0,
                        "Embedded groove walls and standalone metal must retain their authored/POM normal exactly");
            }

            GL20.glUniform2f(GL20.glGetUniformLocation(program, "testGrooveStart"), 31.5f / 64, 32.5f / 64);
            for (float ray : new float[]{0, 0.25f, 1, -1, 100}) {
                GL20.glUniform2f(GL20.glGetUniformLocation(program, "testGrooveRay"), ray, 0);
                float[] hit = sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 6);
                boolean floorHit = ray == 0 || ray == 0.25f;
                float expectedX = floorHit ? 31.5f + ray : ray > 0 ? 32 : 31;
                assertArrayEquals(new float[]{expectedX / 64, 32.5f / 64, floorHit ? 1 : 0,
                        floorHit ? 0 : ray > 0 ? -1 : 1}, hit, 0.00001f,
                        "The DDA must find the first one-texel wall even for a very long oblique ray");
            }
            GL20.glUniform2f(GL20.glGetUniformLocation(program, "testGrooveStart"), 30.5f / 64, 32.5f / 64);
            assertArrayEquals(new float[]{0, 0, 0, 0}, sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 7), 0,
                    "Starting outside the groove must retain the substrate without inventing a wall normal");
            // An unknown next CTM mask retains the local floor; it must not read the neighboring atlas sprite.
            GL20.glUniform2f(GL20.glGetUniformLocation(program, "testGrooveStart"), 15.5f / 16, 0.5f);
            GL20.glUniform2f(GL20.glGetUniformLocation(program, "testGrooveRay"), 2, 0);
            assertArrayEquals(new float[]{15.5f / 16, 0.5f, 1, 0}, sample(program, 72, 8, 0, 0, 0, 0, 6), 0.00001f,
                    "An unsupported next-tile cavity must fall back locally without a seam wall or atlas bleed");

            float[] metalColor = {204.0f / 255, 102.0f / 255, 26.0f / 255, 1};
            float[] baseColor = {51.0f / 255, 77.0f / 255, 102.0f / 255, 1};
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 0, 0, -1);
            assertArrayEquals(metalColor, sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 8), 0.00001f,
                    "Frontal viewing must see the metal floor through its original one-texel opening");
            assertArrayEquals(new float[]{185F / 255, 128F / 255, 1, 1},
                    sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 12), 0.00001f,
                    "The metal floor must retain its authored trim bevel and metallic specular category");
            assertArrayEquals(baseColor, sample(program, 30.5f, 32.5f, 0, 0, 0, 0, 8), 0.00001f,
                    "A pixel outside the groove must reproduce the actual substrate color");
            float partial = sample(program, 30f, 30f, 4, 0, 0, 4, 9)[3];
            assertTrue(partial > 0 && partial < 0.999f, "Expected a partially covered footprint");
            assertEquals(10f / 255, sample(program, 30f, 30f, 4, 0, 0, 4, 10)[2], 0.00001f,
                    "Partial coverage must keep the stone specular sample");
            for (float direction : new float[]{-4, 4}) {
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), direction, 0, -1);
                assertArrayEquals(baseColor, sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 8), 0.00001f,
                        "Oblique viewing must expose a stone wall, not a shaded metal outline");
                assertArrayEquals(new float[]{direction > 0 ? -1 : 1, 0, 0, 0},
                        sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 9), 0.00001f);
                float[] substrate = sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 10);
                assertTrue(substrate[0] >= 64.5f / 128 && substrate[0] <= 79.5f / 128);
                assertTrue(substrate[1] >= 0.5f / 64 && substrate[1] <= 15.5f / 64);
                assertEquals(10.0f / 255, substrate[2], 0.00001f, "The wall must retain the substrate's dielectric material");
                assertEquals(1, substrate[3], 0.00001f);
            }
            for (float[] fixture : List.of(new float[]{16, 103.5f, 24}, new float[]{32, 79.5f, 32}, new float[]{64, 31.5f, 32.5f})) {
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 1, 0, -1);
                assertArrayEquals(new float[]{0, 0, 0, 1}, sample(program, fixture[1], fixture[2], 0, 0, 0, 0, 9), 0.00001f,
                        "A shallow ray reaches each resolution's one-pixel metal floor");
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 6, 0, -1);
                float[] expected = fixture[0] == 16 ? new float[]{0, 0, 0, 1} : new float[]{-1, 0, 0, 0};
                assertArrayEquals(expected, sample(program, fixture[1], fixture[2], 0, 0, 0, 0, 9), 0.00001f,
                        "Recess depth is measured in block space: .25/64 times the actual texture resolution");
            }
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 0, 0, -1);
            for (float[] position : List.of(new float[]{103.5f, 24}, new float[]{79.5f, 32}, new float[]{31.5f, 32.5f})) {
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testLight"), 0, 0, 1);
                assertEquals(1, sample(program, position[0], position[1], 0, 0, 0, 0, 11)[0], 0.00001f,
                        "Direct light through the opening reaches the metal floor");
                for (float direction : new float[]{-16, 16}) {
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testLight"), direction, 0, 1);
                    assertEquals(0, sample(program, position[0], position[1], 0, 0, 0, 0, 11)[0], 0.00001f,
                            "The stone lip occludes steep direct light at every supported texture resolution");
                }
            }
            assertEquals(1, sample(program, 30.5f, 32.5f, 0, 0, 0, 0, 11)[0], 0.00001f,
                    "Plain stone must not acquire cavity occlusion");
            assertEquals(1, sample(program, 31.5f, 32.5f, 4, 0, 0, 4, 11)[0], 0.00001f,
                    "Minified coverage must not acquire an unresolved full-strength cavity shadow");
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "testDistance"), 32);
            assertEquals(1, sample(program, 31.5f, 32.5f, 0, 0, 0, 0, 11)[0], 0.00001f,
                    "The existing distance fade must disable cavity occlusion with its depth");
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "testDistance"), 0);

            // Actual texture alpha, rather than a mocked height function: check both directions of substrate POM.
            var halfHeight = BufferUtils.createByteBuffer(16 * 16 * 4);
            for (int i = 0; i < 16 * 16; i++) halfHeight.put(new byte[]{(byte) 128, (byte) 128, (byte) 255, (byte) 128});
            halfHeight.flip();
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, normalAtlas);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 64, 0, 16, 16, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, halfHeight);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for (float direction : new float[]{-0.5f, 0.5f}) {
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), direction, 0, -1);
                float[] displaced = sample(program, 30.5f, 32.5f, 0, 0, 0, 0, 10);
                double height = 128.0 / 255;
                double local = 30.5 / 64 + direction * 0.25 * (1 - Math.pow(height, 64)) * (1 - height);
                assertEquals((64 + local * 16) / 128, displaced[0], 0.00003,
                        "Substrate displacement must preserve native depth direction and ceiling fade");
                assertEquals(128.0f / 255, displaced[3], 0.00001f);
            }

            // Actual rotated ribbon mapping must not stretch the stone, its PBR
            // companions, or the existing relief into tile14's cropped strip.
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "testRibbon"), 1);
            GL20.glUniform2f(GL20.glGetUniformLocation(program, "testBaseLocal"), .7F, .3F);
            var directionalNormal = BufferUtils.createByteBuffer(16 * 16 * 4);
            for (int i = 0; i < 16 * 16; i++) directionalNormal.put(new byte[]{(byte) 179, (byte) 102, (byte) 255, (byte) 128});
            directionalNormal.flip();
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, normalAtlas);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 64, 0, 16, 16, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, directionalNormal);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for (double angle : new double[]{Math.atan(.5), Math.PI / 4, -Math.atan(.5), -Math.PI / 4}) {
                for (float mirror : new float[]{-1, 1}) {
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle), length = 2.5F;
                    float m00 = c * length, m10 = s * length, m01 = -s * mirror, m11 = c * mirror;
                    FloatBuffer matrix = BufferUtils.createFloatBuffer(4).put(new float[]{m00, m10, m01, m11});
                    matrix.flip();
                    GL20.glUniformMatrix2fv(GL20.glGetUniformLocation(program, "testRibbonToBase"), false, matrix);
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 0, 0, -1);
                    float[] mapped = sample(program, 30.5f, 32.5f, .01F, 0, 0, .01F, 10);
                    assertArrayEquals(new float[]{(64 + .7F * 16) / 128, .3F * 16 / 64, 10F / 255, 128F / 255}, mapped, .00003F,
                            "Diagonal stone UV, dielectric specular and height must retain the original world cell");
                    float nx = 179F / 255 * 2 - 1, ny = 102F / 255 * 2 - 1;
                    float[] normals = sample(program, 30.5f, 32.5f, .01F, 0, 0, .01F, 12);
                    assertArrayEquals(new float[]{(c * nx + s * ny) * .5F + .5F,
                            (-s * mirror * nx + c * mirror * ny) * .5F + .5F, 10F / 255, 128F / 255}, normals, .00003F,
                            "Stone normals must convert into the diagonal tangent frame, retaining material and alpha");
                    for (float direction : new float[]{-.5F, .5F}) {
                        GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), direction, 0, -1);
                        float[] displaced = sample(program, 30.5f, 32.5f, .01F, 0, 0, .01F, 10);
                        double height = 128.0 / 255;
                        double relief = direction * .25 * (1 - Math.pow(height, 64)) * (1 - height);
                        assertEquals((64 + (.7 + c * relief) * 16) / 128, displaced[0], .00003,
                                "Ribbon length must not scale alpha-driven world-space POM depth");
                        assertEquals((.3 + s * relief) * 16 / 64, displaced[1], .00003);
                    }
                }
            }
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "testNeighbourPhases"), 1);
            for (int[] phase : List.of(new int[]{80, 0, 17}, new int[]{96, 0, 23}, new int[]{80, 16, 31}, new int[]{96, 16, 47})) {
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, normalAtlas);
                directionalNormal.rewind();
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, phase[0], phase[1], 16, 16, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, directionalNormal);
                var phaseSpecular = BufferUtils.createByteBuffer(16 * 16 * 4);
                for (int i = 0; i < 16 * 16; i++) phaseSpecular.put(new byte[]{(byte) 128, (byte) phase[2], 0, (byte) 255});
                phaseSpecular.flip();
                GL13.glActiveTexture(GL13.GL_TEXTURE3);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, specularAtlas);
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, phase[0], phase[1], 16, 16, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, phaseSpecular);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for (double angle : new double[]{Math.atan(.5), Math.PI / 4, -Math.atan(.5), -Math.PI / 4}) {
                float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                FloatBuffer matrix = BufferUtils.createFloatBuffer(4).put(new float[]{c * 2.5F, s * 2.5F, -s, c});
                matrix.flip();
                GL20.glUniformMatrix2fv(GL20.glGetUniformLocation(program, "testRibbonToBase"), false, matrix);
                for (int axis = 0; axis < 2; axis++) for (int direction : new int[]{-1, 1}) {
                    float u = axis == 0 ? direction > 0 ? .95F : .05F : .3F;
                    float v = axis == 1 ? direction > 0 ? .95F : .05F : .3F;
                    GL20.glUniform2f(GL20.glGetUniformLocation(program, "testBaseLocal"), u, v);
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"),
                            direction * (axis == 0 ? c : s), direction * (axis == 0 ? -s : c), -1);
                    float[] crossed = sample(program, 10.5F, 32.5F, .01F, 0, 0, .01F, 10);
                    double height = 128.0 / 255;
                    double relief = direction * .25 * (1 - Math.pow(height, 64)) * (1 - height);
                    double hitU = u + (axis == 0 ? relief : 0), hitV = v + (axis == 1 ? relief : 0);
                    int[] phase = axis == 0 ? direction > 0 ? new int[]{80, 0, 17} : new int[]{96, 0, 23}
                            : direction > 0 ? new int[]{80, 16, 31} : new int[]{96, 16, 47};
                    assertArrayEquals(new float[]{(float) ((phase[0] + (hitU - Math.floor(hitU)) * 16) / 128),
                                    (float) ((phase[1] + (hitV - Math.floor(hitV)) * 16) / 64), phase[2] / 255F, 128F / 255},
                            crossed, .00004F, "Both U/V directions must sample the actual neighbouring CTM phase through a diagonal tangent");
                }
            }
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "testNeighbourPhases"), 0);
            // Iris's real signed mid-block packing must identify the same cell
            // for all six faces, including exact 0/1 and 0.001 safety edges.
            for (float[] normal : List.of(new float[]{1, 0, 0}, new float[]{-1, 0, 0}, new float[]{0, 0, 1},
                    new float[]{0, 0, -1}, new float[]{0, 1, 0}, new float[]{0, -1, 0})) {
                for (float[] local : List.of(new float[]{.37F, .001F, .62F}, new float[]{0, 1, 0}, new float[]{1, 0, 1})) {
                    int packed = net.irisshaders.iris.vertices.ExtendedDataHelper.computeMidBlock(local[0], local[1], local[2], 0, 0, 0);
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionWorld"), -17 + local[0], 63 + local[1], 28 + local[2]);
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionMidBlock"), (byte) packed, (byte) (packed >> 8), (byte) (packed >> 16));
                    GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionNormal"), normal[0], normal[1], normal[2]);
                    float u = normal[0] != 0 ? local[2] : local[0];
                    if (normal[0] > 0 || normal[2] < 0) u = 1 - u;
                    float v = normal[1] > 0 ? local[2] : normal[1] < 0 ? 1 - local[2] : 1 - local[1];
                    assertArrayEquals(new float[]{u, v, 0, 1}, sample(program, 30.5f, 32.5f, .01F, 0, 0, .01F, 13), .00003F,
                            "Full-position projection must retain Synapheia's face basis at integer boundaries");
                }
            }
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testView"), 0, 0, -1);
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionNormal"), 0, 1, 0);
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionMidBlock"), 0, -16, -8);
            for (int column = -1; column <= 1; column++) {
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "testProjectionWorld"), column + .5F, .75F, .625F);
                assertArrayEquals(new float[]{179F / 255, 102F / 255, 10F / 255, 128F / 255},
                        sample(program, 30.5F, 32.5F, .25F, 0, 0, .25F, 15), .00003F,
                        "A level ribbon must preserve both stone normal axes and dielectric specular");
                assertArrayEquals(new float[]{185F / 255, 128F / 255, 1, 1},
                        sample(program, 31.5F, 32.5F, .25F, 0, 0, .25F, 15), .00003F,
                        "The adjacent groove floor must retain the authored metal normal and specular");
            }
            for (int record : new int[]{0, 17, 8783, InlaySubstrateTransport.MAX_RECORD - 1}) {
                for (boolean ribbon : new boolean[]{false, true}) {
                    GL20.glUniform1f(GL20.glGetUniformLocation(program, "testRenderType"), InlaySubstrateTransport.encodedRenderType(record, ribbon));
                    assertArrayEquals(new float[]{record, ribbon ? 1 : 0, 0, 1},
                            sample(program, 30.5f, 32.5f, .01F, 0, 0, .01F, 14), 0,
                            "The real shader must decode the signed Iris short without changing its CTM phase");
                }
            }
            // The 32K square puts the coverage byte offset above 2^24. Both stages
            // must preserve its low bits when distinguishing a metal stroke from stone.
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            for (int[] size : List.of(new int[]{32768, 16384}, new int[]{16384, 32768}, new int[]{32768, 32768})) {
                int width = size[0], height = size[1];
                int x = width - 128, y = height - 64;
                var wide = MetallicLookupLayout.encode(width, height, List.of(
                        new MetallicLookupLayout.SpriteData(x, y, 64, 64, 1, 2, 0, false, line),
                        new MetallicLookupLayout.SpriteData(x + 64, y, 64, 64, 1, 1, 0, false, line)));
                uploadLookup(wide);
                float v = (y + 32.5f) / height;
                for (int i = 0; i < 2; i++) {
                    float stroke = (x + i * 64 + 31.5f) / width;
                    assertArrayEquals(new float[]{1, 1, 2-i, 1}, sampleUv(program, stroke, v, 0, 0, 0, 0, 0), 0.00001f);
                    assertArrayEquals(new float[]{0, 1, 2-i, 1}, sampleUv(program, stroke + 1f/width, v, 0, 0, 0, 0, 0), 0.00001f);
                    assertEquals(64f / 255f, sampleUv(program, (x + i * 64 + 30f) / width, (y + 30f) / height,
                            4, 0, 0, 4, 0)[0], 0.00001f);
                }
                assertArrayEquals(new float[4], sampleUv(program, (x - .5f) / width, v, 0, 0, 0, 0, 0), 0.00001f);
            }
        } finally {
            GL20.glUseProgram(0);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            GL30.glBindVertexArray(0);
            if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
            if (target != 0) GL11.glDeleteTextures(target);
            if (texture != 0) GL11.glDeleteTextures(texture);
            if (albedoAtlas != 0) GL11.glDeleteTextures(albedoAtlas);
            if (normalAtlas != 0) GL11.glDeleteTextures(normalAtlas);
            if (specularAtlas != 0) GL11.glDeleteTextures(specularAtlas);
            if (vao != 0) GL30.glDeleteVertexArrays(vao);
            if (program != 0) GL20.glDeleteProgram(program);
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
        }
    }

    private static int atlas(int program, String sampler, int unit, int[] overlay, int[] substrate) {
        var pixels = BufferUtils.createByteBuffer(128 * 64 * 4);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 128; x++) {
            int[] color = x < 64 ? overlay : x < 80 && y < 16 ? substrate : new int[]{255, 0, 255, 255};
            for (int value : color) pixels.put((byte) value);
        }
        pixels.flip();
        int texture = GL11.glGenTextures();
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 128, 64, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, sampler), unit);
        return texture;
    }

    private static void uploadLookup(MetallicLookupLayout.Encoded lookup) {
        byte[] rgba = lookup.rgba();
        ByteBuffer bytes = BufferUtils.createByteBuffer(rgba.length);
        bytes.put(rgba).flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, lookup.width(), lookup.height(), 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
    }

    private static float[] sample(int program, float x, float y, float dxX, float dxY, float dyX, float dyY, int mode) {
        return sampleUv(program, x / 128.0f, y / 64.0f, dxX, dxY, dyX, dyY, mode);
    }

    private static float[] sampleUv(int program, float u, float v, float dxX, float dxY, float dyX, float dyY, int mode) {
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "testUv"), u, v);
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "testDx"), dxX, dxY);
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "testDy"), dyX, dyY);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "testMode"), mode);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        FloatBuffer pixel = BufferUtils.createFloatBuffer(4);
        GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RGBA, GL11.GL_FLOAT, pixel);
        float[] result = new float[4];
        pixel.get(result);
        for (float value : result) assertTrue(Float.isFinite(value), "Shader result must remain finite");
        return result;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
            String log = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            fail(log);
        }
        return shader;
    }

    private static String resource(String file) throws Exception {
        try (var input = MetalShaderNumericalTest.class.getResourceAsStream("/assets/erydon/shaders/include/" + file)) {
            assertNotNull(input, file);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
