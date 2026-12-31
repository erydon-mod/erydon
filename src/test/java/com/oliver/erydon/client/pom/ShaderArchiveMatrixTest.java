package com.oliver.erydon.client.pom;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.irisshaders.iris.features.FeatureFlags;
import net.irisshaders.iris.gl.shader.StandardMacros;
import net.irisshaders.iris.helpers.StringPair;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.opengl.GL20;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ShaderArchiveMatrixTest {
    static boolean selected() { return System.getenv("ERYDON_SHADER_MATRIX") != null; }

    static Map<String,String> selection(String json) {
        Map<String,String> selected = new Gson().fromJson(json, new TypeToken<Map<String,String>>() {}.getType());
        if (selected == null || selected.isEmpty() || selected.values().stream().anyMatch(s -> s == null || s.isBlank()))
            throw new IllegalArgumentException("ERYDON_SHADER_INCOMPLETE empty selection");
        return selected;
    }

    @Test void missingEmptyWrongOrEditedInputsAreIncomplete(@TempDir Path dir) throws Exception {
        assertThrows(IllegalArgumentException.class, () -> selection("{}"));
        assertThrows(IllegalArgumentException.class, () -> selection("{\"unknown\":\"\"}"));
        var releases = ShaderArchiveMatrix.releases();
        assertEquals(13, releases.size());
        var zip = dir.resolve("BSL.zip");
        var bsl = releases.get("7va59jcf");
        assertThrows(IllegalArgumentException.class, () -> ShaderArchiveMatrix.verify(zip, bsl));
        Files.createFile(zip);
        assertThrows(IllegalArgumentException.class, () -> ShaderArchiveMatrix.verify(zip, bsl));
        Files.writeString(zip, "edited");
        assertThrows(IllegalArgumentException.class, () -> ShaderArchiveMatrix.verify(zip, bsl));
        assertThrows(IllegalArgumentException.class, () -> ShaderArchiveMatrix.verify(zip, releases.get("unknown")));
    }

    @TestFactory @EnabledIf("selected")
    Stream<DynamicTest> explicitArchives() {
        return selection(System.getenv("ERYDON_SHADER_MATRIX")).entrySet().stream().map(entry ->
                DynamicTest.dynamicTest(entry.getKey(), () -> {
                    try {
                        ShaderArchiveMatrix.run(entry.getKey(), Path.of(entry.getValue()),
                                InstalledShaderTestSupport.driverValidationEnabled() ? new Compiler() : null);
                    } catch (Throwable failure) {
                        System.err.println("ERYDON_SHADER_INCOMPLETE " + entry.getKey());
                        throw failure;
                    }
                }));
    }

    @AfterAll static void close() { InstalledShaderTestSupport.close(); }

    private static final class Compiler implements ShaderArchiveMatrix.Driver {
        public List<StringPair> environment() {
            InstalledShaderTestSupport.ensureContext();
            if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread())
                com.mojang.blaze3d.systems.RenderSystem.initRenderThread();
            net.irisshaders.iris.gl.IrisRenderSystem.initRenderer();
            var definitions = new ArrayList<StringPair>();
            definitions.add(new StringPair("MC_GL_VERSION", StandardMacros.getGlVersion(GL20.GL_VERSION)));
            definitions.add(new StringPair("MC_GLSL_VERSION", StandardMacros.getGlVersion(GL20.GL_SHADING_LANGUAGE_VERSION)));
            StandardMacros.getRenderStages().forEach((key,value) -> definitions.add(new StringPair(key,value)));
            definitions.add(new StringPair(StandardMacros.getOsString(), ""));
            definitions.add(new StringPair(StandardMacros.getVendor(), ""));
            definitions.add(new StringPair(StandardMacros.getRenderer(), ""));
            return definitions;
        }
        public List<StringPair> features() {
            return Arrays.stream(FeatureFlags.values()).filter(FeatureFlags::isUsable)
                    .map(f -> new StringPair("IRIS_FEATURE_" + f.name(), "")).toList();
        }
        public void compute(String label, String source) {
            InstalledShaderTestSupport.validateCompute(label, source);
        }
        public void link(String label, String program, String vertex, String geometry, String fragment) {
            InstalledShaderTestSupport.validateProgram(label, vertex, geometry, fragment,
                    program.startsWith("gbuffers_") || program.equals("shadow"));
        }
    }
}
