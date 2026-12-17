package com.oliver.erydon.client.pom.ordinary;

import net.irisshaders.iris.pipeline.SodiumTerrainPipeline;
import org.lwjgl.opengl.GL20C;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Bind the generated specialization to the exact sources approved before compilation. */
public final class OrdinaryTerrainShaders {
    private record Signature(String vertex, String stock, String ordinary) {}

    private static final Signature[] VERIFIED = {
            new Signature("03a8fcbcba8a967f74c43760eb86e212f42710ac17451166b72c00b4597f9960",
                    "90c9a87d42a9c1e7c79eca705da6fd10b7014a8f3b73d275099a1b5a53b2b9d1",
                    "d6b5dec3113e9381fb00d7cb4f5edb18b374bbad136aea18d4cb6a72ed2b0bcf"),
            new Signature("ac04e83b4d0e375c4cb44883e9084c21959eae972f9f97b3e824b8c151606465",
                    "d571380cf1fa8eb633ee3d0acc4a4ad718e1468f91431998feddc9530b9ee856",
                    "4842ea12ef80cf2a5c74d42ea1b49d479f0dd7fb9ec1fb0c9ac9f05f22dc3d6e")
    };
    private static final String MATERIAL = "void GetCustomMaterials(";
    private static final String RAW = "ivec4 erydonInfo = erydonMetalInfo;";
    private static final Pattern INLAY = Pattern.compile("\\berydonInlayActive\\b");

    private OrdinaryTerrainShaders() {}

    public record Candidate(String vertex, String original, String alternative) {}

    public static Candidate prepare(SodiumTerrainPipeline pipeline) {
        if (pipeline == null || !TerrainRouteProfile.enabled()) return null;
        var bufferOverrides = pipeline.getTerrainSolidBufferOverrides();
        if (pipeline.getTerrainSolidFramebuffer() == null || pipeline.getTerrainSolidBlendOverride() != null
                || bufferOverrides != null && !bufferOverrides.isEmpty()
                || pipeline.getTerrainSolidGeometryShaderSource().isPresent()
                || pipeline.getTerrainSolidTessControlShaderSource().isPresent()
                || pipeline.getTerrainSolidTessEvalShaderSource().isPresent()) return null;
        String vertex = pipeline.getTerrainSolidVertexShaderSource().orElse("");
        String fragment = pipeline.getTerrainSolidFragmentShaderSource().orElse("");
        return select(vertex, fragment);
    }

    static Candidate select(String vertex, String fragment) {
        return select(vertex, fragment, TerrainRouteProfile.EXPERIMENTAL);
    }

    static Candidate select(String vertex, String fragment, boolean experimental) {
        if (vertex == null || fragment == null || vertex.isEmpty() || fragment.isEmpty()) return null;
        String vertexSha = digest(vertex), fragmentSha = digest(fragment);
        if (signature(vertexSha, fragmentSha) == null) {
            if (experimental && fragment.contains(MATERIAL) && !fragment.contains("erydonOrdinaryInlayInactive")) {
                try {
                    String body = materialBody(fragment);
                    if (OrdinaryTerrainContract.accepts(vertex, fragment, body)) {
                        return new Candidate(vertex, fragment, specialize(fragment, body));
                    }
                } catch (IllegalArgumentException refused) {
                    TerrainRouteProfile.trace(refused.getMessage());
                }
            }
            TerrainRouteProfile.trace("unrecognized source pair " + vertexSha + " " + fragmentSha);
            return null;
        }
        return new Candidate(vertex, fragment, specialize(fragment));
    }

    /** Check the effective GL sources again after every other mod's compilation hooks have run. */
    static boolean matchLinked(int stock, int ordinary, Candidate prepared) {
        var original = readLinked(stock);
        var candidate = readLinked(ordinary);
        if (prepared == null || original == null || candidate == null
                || !original.vertex.equals(candidate.vertex) || !prepared.vertex.equals(original.vertex)
                || !prepared.original.equals(original.fragment) || !prepared.alternative.equals(candidate.fragment)) return false;
        var verified = signature(digest(original.vertex), digest(original.fragment));
        return verified != null ? verified.ordinary.equals(digest(candidate.fragment)) : TerrainRouteProfile.EXPERIMENTAL;
    }

    private static Signature signature(String vertexSha, String fragmentSha) {
        for (Signature verified : VERIFIED) {
            if (verified.vertex.equals(vertexSha) && verified.stock.equals(fragmentSha)) return verified;
        }
        return null;
    }

    private record Stages(String vertex, String fragment) {}

    private static Stages readLinked(int program) {
        if (GL20C.glGetProgrami(program, GL20C.GL_ATTACHED_SHADERS) != 2) return null;
        int[] shaders = new int[2];
        GL20C.glGetAttachedShaders(program, (int[]) null, shaders);
        String vertex = null, fragment = null;
        for (int shader : shaders) {
            switch (GL20C.glGetShaderi(shader, GL20C.GL_SHADER_TYPE)) {
                case GL20C.GL_VERTEX_SHADER -> vertex = GL20C.glGetShaderSource(shader);
                case GL20C.GL_FRAGMENT_SHADER -> fragment = GL20C.glGetShaderSource(shader);
                default -> { return null; }
            }
        }
        return vertex == null || fragment == null ? null : new Stages(vertex, fragment);
    }

    /** Every certified vertex produces ivec4(0), and the fragment enables inlay only for class 1. */
    static String specialize(String fragment) {
        return specialize(fragment, materialBody(fragment));
    }

    private static String materialBody(String fragment) {
        int start = unique(fragment, MATERIAL);
        int open = fragment.indexOf('{', start);
        if (open < 0) throw new IllegalArgumentException("Missing material function");
        int depth = 1;
        int end = open + 1;
        for (; end < fragment.length() && depth > 0; end++) {
            char c = fragment.charAt(end);
            if (c == '{') depth++;
            if (c == '}') depth--;
        }
        if (depth != 0) throw new IllegalArgumentException("Unclosed material function");
        String body = fragment.substring(start, end);
        unique(body, RAW);
        if (INLAY.matcher(body).results().count() != 9 || body.contains("discard")) {
            throw new IllegalArgumentException("Unrecognized material body");
        }
        return body;
    }

    private static String specialize(String fragment, String body) {
        int start = fragment.indexOf(MATERIAL);
        String specialized = INLAY.matcher(body.replace(RAW, "ivec4 erydonInfo = ivec4(0);"))
                .replaceAll("erydonOrdinaryInlayInactive");
        return fragment.substring(0, start) + "const bool erydonOrdinaryInlayInactive = false;\n"
                + specialized + fragment.substring(start + body.length());
    }

    private static int unique(String text, String marker) {
        int offset = text.indexOf(marker);
        if (offset < 0 || text.indexOf(marker, offset + marker.length()) >= 0) {
            throw new IllegalArgumentException("Unrecognized material program");
        }
        return offset;
    }

    static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
