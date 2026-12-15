package com.oliver.erydon.client.pom;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.lwjgl.opengl.GL20;

import static org.junit.jupiter.api.Assertions.*;

class GlazingReflectionHistoryTest {
    static boolean driverConfigured() { return InstalledShaderTestSupport.driverValidationEnabled(); }
    @AfterAll static void closeCompiler() { InstalledShaderTestSupport.close(); }

    @Test @EnabledIf("driverConfigured")
    void onlyTheTwoWindowSurfacesGetTagsAndOtherMaterialMasksSurvive() {
        InstalledShaderTestSupport.ensureContext();
        try (var gpu = new GlazingReflectionBlendTest.PixelGpu()) {
            int p = gpu.program("""
                    #version 330 compatibility
                    uniform float materialMask, materialMaskPh, erydonMetalCoverage;
                    void main() {
                        gl_FragData[2] = vec4(1.0, materialMask, 0.6, 1.0);
                    """ + GlazingReflectionHistory.TAG + """
                        gl_FragData[0] = gl_FragData[2];
                    }
                    """);
            GL20.glUseProgram(p);
            for (int flag : new int[]{-1, 0, 1}) {
                GL20.glUniform1f(GL20.glGetUniformLocation(p, "materialMaskPh"), flag);
                for (int mask : new int[]{0, 241, 243, 244, 252}) {
                    GL20.glUniform1f(GL20.glGetUniformLocation(p, "materialMask"), mask / 255f);
                    int expected = mask != 0 || flag == 0 ? mask : flag < 0 ? 246 : 247;
                    assertArrayEquals(new float[]{1, expected / 255f, .6f, 1}, gpu.draw(p, 0, false), .00001f);
                }
            }
            GL20.glUniform1f(GL20.glGetUniformLocation(p, "materialMask"), 0);
            GL20.glUniform1f(GL20.glGetUniformLocation(p, "erydonMetalCoverage"), .1f);
            assertEquals(0, gpu.draw(p, 0, false)[1]);
        }
    }

    // One pixel of the real filter, with the previous colour and surface supplied independently.
    private static final String PROBE = """
            #version 330 compatibility
            uniform vec4 testPrior, testNormal;
            uniform float testLight, testHit, frameTime;
            uniform int testOutput, materialMaskInt;
            const int colortex1 = 1, colortex7 = 7;
            vec4 texelFetch(int target, ivec2 pixel, int level) {
                return target == 1 ? testNormal : testPrior;
            }
            void main() {
                bool opaqueSurface = testOutput == 4, entityOrParticle = testOutput == 5;
                vec3 cameraPosition = vec3(0.0), previousCameraPosition = vec3(testOutput == 1 ? 0.01 : 0.0);
                mat4 gbufferModelView = mat4(1.0), gbufferPreviousModelView = mat4(testOutput == 2 ? 0.99 : 1.0);
                mat4 gbufferProjection = mat4(1.0), gbufferPreviousProjection = mat4(testOutput == 3 ? 1.01 : 1.0);
                float lViewPos = testOutput == 6 ? 32.0 : 16.0;
                int frameCounter = testOutput == 7 ? 1 : 30;
                vec4 texture4 = vec4(0.0, 0.0, 1.0, 0.7);
                float erydonReflectionMaterial = 0.0;
                vec4 reflectOutput = vec4(testLight, testLight, testLight, testHit);
            """ + GlazingReflectionHistory.FILTER + """
                gl_FragData[0] = vec4(reflectOutput.r, erydonReflectionMaterial, 0.0, reflectOutput.a);
            }
            """;

    @Test @EnabledIf("driverConfigured")
    void stationaryHitsAndMissesUseConfidenceWithoutDarkeningThePane() {
        InstalledShaderTestSupport.ensureContext();
        try (var gpu = new GlazingReflectionBlendTest.PixelGpu()) {
            int program = gpu.program(PROBE);
            for (int mask : new int[]{246, 247}) {
                float tag = mask == 246 ? .25f : .75f;
                float[] drop = draw(gpu, program, mask, 0, tag, 1, 135, 72, 1, 1, 1f / 30);
                assertEquals(72 + 63 * Math.pow(.5, 1 / 4.5), drop[0], .001);
                assertEquals(tag, drop[1], .00001);
                assertEquals(1, drop[3], .00001);
                float[] miss = draw(gpu, program, mask, 0, tag, 1, 135, 0, 1, 0, .15f);
                assertEquals(135, miss[0], .001);
                assertEquals(.5, miss[3], .00001);
                float[] hit = draw(gpu, program, mask, 0, tag, 1, 0, 72, 0, 1, .15f);
                assertEquals(72, hit[0], .001);
                assertEquals(.5, hit[3], .00001);
                for (int fps : new int[]{15, 30, 60}) {
                    float keep = draw(gpu, program, mask, 0, tag, 1, 1, 0, 1, 1, 1f / fps)[0];
                    assertEquals(Math.pow(.5, 1 / .15), Math.pow(keep, fps), .00001, fps + " FPS");
                }
            }
        }
    }

    @Test @EnabledIf("driverConfigured")
    void motionNewSurfacesAndOtherMaterialsTakeTheCurrentSampleImmediately() {
        InstalledShaderTestSupport.ensureContext();
        try (var gpu = new GlazingReflectionBlendTest.PixelGpu()) {
            int p = gpu.program(PROBE);
            // Translation, rotation, zoom, opaque, entity, depth, first frame.
            for (int mode = 1; mode <= 7; mode++)
                assertEquals(72, draw(gpu, p, 246, mode, .25f, 1, 135, 72, 1, 1, .03f)[0], 0, "mode " + mode);
            for (int mask : new int[]{0, 241, 242, 243, 244, 245, 247, 252})
                assertEquals(72, draw(gpu, p, mask, 0, .25f, 1, 135, 72, 1, 1, .03f)[0], 0);
            for (float tag : new float[]{0, .5f, .75f, 1})
                assertEquals(72, draw(gpu, p, 246, 0, tag, 1, 135, 72, 1, 1, .03f)[0], 0);
            assertEquals(72, draw(gpu, p, 246, 0, .25f, -1, 135, 72, 1, 1, .03f)[0], 0);
            assertEquals(72, draw(gpu, p, 246, 0, .25f, 1, 135, 72, 1, 1, 1)[0], 0);
        }
    }

    private static float[] draw(GlazingReflectionBlendTest.PixelGpu gpu, int p, int mask, int mode,
                                float tag, float normal, float prior, float light, float priorHit, float hit, float dt) {
        GL20.glUseProgram(p);
        GL20.glUniform1i(GL20.glGetUniformLocation(p, "materialMaskInt"), mask);
        GL20.glUniform1f(GL20.glGetUniformLocation(p, "frameTime"), dt);
        GL20.glUniform1f(GL20.glGetUniformLocation(p, "testLight"), light);
        GL20.glUniform1f(GL20.glGetUniformLocation(p, "testHit"), hit);
        GL20.glUniform4f(GL20.glGetUniformLocation(p, "testPrior"), prior, prior, prior, priorHit);
        GL20.glUniform4f(GL20.glGetUniformLocation(p, "testNormal"), 0, 0, normal, Math.round(tag * 127) / 127f);
        return gpu.draw(p, mode, false);
    }
}
