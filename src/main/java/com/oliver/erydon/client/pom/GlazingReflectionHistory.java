package com.oliver.erydon.client.pom;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Optional paired change after the existing Complementary material and history adapters. */
public final class GlazingReflectionHistory {
    private static final Pattern WATER_OUTPUT = Pattern.compile(
            "gl_FragData\\[2\\]\\s*=\\s*vec4\\(erydonMetalCoverage > 0\\.0 \\? smoothnessG : 1\\.0, materialMask, skyLightFactor, erydonMetalPacked\\)\\s*;");
    private static final Pattern REFLECTION = Pattern.compile(
            "reflectOutput\\s*=\\s*reflection\\s*;(?=\\s*if\\s*\\(opaqueSurface\\)\\s*\\{)");
    private static final Pattern TRANSLUCENT_TRACE = Pattern.compile(
            "if\\s*\\(z0\\s*!=\\s*z1\\)\\s*\\{\\s*vec4\\s+reflection\\s*=\\s*getWSR\\([^;]+,\\s*true\\s*\\)\\s*;");
    private static final Pattern MASK_CONFLICT = Pattern.compile("(?<!\\.)\\b24[67]\\b");
    private static final String MARKER = "// ERYDON stationary glass reflections";

    // Mark only the surface material buffer. Never change the pane, transmission, or SSR outputs.
    static final String TAG = MARKER + """

            if (materialMask == 0.0 && erydonMetalCoverage == 0.0) {
                if (materialMaskPh < -0.5) gl_FragData[2].g = 246.0 / 255.0;
                if (materialMaskPh > 0.5) gl_FragData[2].g = 247.0 / 255.0;
            }
            """;

    // CU stores opaque depth in reflection.a, but translucent alpha is the confidence of a
    // world-space hit. Smooth premultiplied hits and misses so a miss never adds black glass.
    static final String FILTER = MARKER + """

            if (!opaqueSurface && !entityOrParticle && (materialMaskInt == 246 || materialMaskInt == 247)) {
                // Keep the two pane types and approximate depth apart from stone/metal tags 0, 0.5, 1.
                erydonReflectionMaterial = (materialMaskInt == 246 ? 0.05 : 0.55)
                        + 0.05 * clamp(log2(max(lViewPos, 1.0)), 0.0, 8.0);
                if (cameraPosition == previousCameraPosition && gbufferModelView == gbufferPreviousModelView
                        && gbufferProjection == gbufferPreviousProjection && frameCounter > 1
                        && frameTime > 0.0 && frameTime < 0.5) {
                    // Both history targets follow REFLECTION_RES, including half resolution.
                    ivec2 pixel = ivec2(gl_FragCoord.xy);
                    vec4 prevPane = texelFetch(colortex1, pixel, 0);
                    if (abs(prevPane.a - erydonReflectionMaterial) < 0.004
                            && all(equal(prevPane.rgb, texture4.rgb))) {
                        vec4 prior = texelFetch(colortex7, pixel, 0);
                        float keep = exp2(-frameTime / 0.15);
                        float hit = mix(reflectOutput.a, prior.a, keep);
                        vec3 weighted = mix(reflectOutput.rgb * reflectOutput.a, prior.rgb * prior.a, keep);
                        reflectOutput = vec4(weighted / max(hit, 0.00001), hit);
                    }
                }
            }
            """;

    public static boolean supported(String water, String composite) {
        return water != null && composite != null
                && !water.contains(MARKER) && !composite.contains(MARKER)
                && water.contains("// ERYDON two-way mirror coating") && water.contains("materialMaskPh > 0.5")
                && unique(WATER_OUTPUT, water) && unique(TRANSLUCENT_TRACE, composite)
                && unique(REFLECTION, composite) && composite.contains("bool opaqueSurface = z0 == z1;")
                && composite.contains("bool entityOrParticle =") && composite.contains("float lViewPos =")
                && composite.contains("uniform float frameTime;") && composite.contains("uniform int frameCounter;")
                && composite.contains("uniform vec3 cameraPosition;") && composite.contains("uniform vec3 previousCameraPosition;")
                && composite.contains("uniform mat4 gbufferModelView;") && composite.contains("uniform mat4 gbufferPreviousModelView;")
                && composite.contains("uniform mat4 gbufferProjection;") && composite.contains("uniform mat4 gbufferPreviousProjection;")
                && composite.contains("gl_FragData[1] = vec4(texture4.rgb, erydonReflectionMaterial);")
                && !MASK_CONFLICT.matcher(water).find() && !MASK_CONFLICT.matcher(composite).find();
    }

    private static boolean unique(Pattern pattern, String source) {
        Matcher matcher = pattern.matcher(source);
        return matcher.find() && !matcher.find();
    }

    /** Only called for dimensions that passed both checks during program-set preflight. */
    public static String adapt(String program, String source) {
        if (source == null || source.contains(MARKER)) return source;
        return switch (program) {
            case "gbuffers_water" -> WATER_OUTPUT.matcher(source).replaceFirst("$0\n" + TAG);
            case "composite" -> REFLECTION.matcher(source).replaceFirst("$0\n" + FILTER);
            default -> source;
        };
    }

    private GlazingReflectionHistory() { }
}
