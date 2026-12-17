package com.oliver.erydon.client.pom.ordinary;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.lwjgl.opengl.GL;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL43.*;

@EnabledIfEnvironmentVariable(named = "ERYDON_CU_GL_VALIDATE", matches = "(?i:true|1)")
class LinkedTerrainStateTest {
    private static final String HISTORY =
            "layout(std430, binding = 8) readonly buffer actStateBuffer { uint actState[]; };";
    private static final List<Integer> programs = new ArrayList<>();
    private static long window;

    @BeforeAll
    static void start() {
        assertTrue(glfwInit());
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        window = glfwCreateWindow(1, 1, "Terrain bindings", 0, 0);
        assertNotEquals(0, window);
        glfwMakeContextCurrent(window);
        GL.createCapabilities();
    }

    @AfterAll
    static void stop() {
        if (window != 0) {
            programs.forEach(id -> glDeleteProgram(id));
            GL.setCapabilities(null);
            glfwMakeContextCurrent(0);
            glfwDestroyWindow(window);
        }
        glfwTerminate();
    }

    @Test
    void acceptsOnlyTheSharedReadOnlyCameraHistoryInterfaceOrNoStorage() {
        int plain = program("");
        int history = program(HISTORY);
        assertDoesNotThrow(() -> new LinkedTerrainState(plain, program("")));
        assertDoesNotThrow(() -> new LinkedTerrainState(history, program(HISTORY)));
        assertThrows(IllegalStateException.class, () -> new LinkedTerrainState(plain, history));
        assertThrows(IllegalStateException.class, () -> new LinkedTerrainState(history, plain));
        for (String invalid : List.of(HISTORY.replace("readonly", ""), HISTORY.replace("8", "7"),
                HISTORY.replace("actStateBuffer", "otherBuffer"), HISTORY.replace("[]", "[32]"),
                "#define readonly\n" + HISTORY,
                HISTORY.replace("uint actState", "uint padding; uint actState"))) {
            int other = program(invalid);
            assertThrows(IllegalStateException.class, () -> new LinkedTerrainState(history, other), invalid);
        }
    }

    @Test
    void rejectsMissingReboundAndPartialStorageEvenAfterSamplerMapping() {
        int stock = program(HISTORY), alternate = program(HISTORY);
        var link = new LinkedTerrainState(stock, alternate);
        int first = glGenBuffers(), second = glGenBuffers(), texture = glGenTextures();
        try {
            glBindTexture(GL_TEXTURE_2D, texture);
            assertThrows(IllegalStateException.class, link::captureStock);
            bind(first, 16);
            assertThrows(IllegalStateException.class, link::captureStock);
            bind(first, 1024);
            link.compareAndMap(link.captureStock());
            var proof = link.captureStock();
            bind(second, 1024);
            assertThrows(IllegalStateException.class, () -> link.compareAndMap(proof));
            assertEquals(second, glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING, 8));
            glBindBufferRange(GL_SHADER_STORAGE_BUFFER, 8, second, 0L, 128L);
            assertThrows(IllegalStateException.class, link::captureStock);
            int alignment = glGetInteger(GL_SHADER_STORAGE_BUFFER_OFFSET_ALIGNMENT);
            bind(second, alignment + 1024L);
            glBindBufferRange(GL_SHADER_STORAGE_BUFFER, 8, second, alignment, 1024L);
            assertThrows(IllegalStateException.class, link::captureStock);
            bind(first, 1024);
            glShaderStorageBlockBinding(alternate, 0, 7);
            assertThrows(IllegalStateException.class, () -> link.compareAndMap(link.captureStock()));
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            glDeleteBuffers(first);
            glDeleteBuffers(second);
            glDeleteTextures(texture);
        }
    }

    private static void bind(int buffer, long bytes) {
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
        glBufferData(GL_SHADER_STORAGE_BUFFER, bytes, GL_DYNAMIC_DRAW);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 8, buffer);
    }

    private static int program(String declaration) {
        int program = glCreateProgram();
        programs.add(program);
        String header = "#version 430 core\n" + declaration + "\n";
        attach(program, GL_VERTEX_SHADER, header + "void main() { gl_Position = vec4(1.0); }");
        String index = declaration.isEmpty() ? "1.0" : "float(actState[uint(gl_FragCoord.x) & 3u])";
        attach(program, GL_FRAGMENT_SHADER, header + "uniform sampler2D erydonMetalLookup; out vec4 color;"
                + "void main() { color = texture(erydonMetalLookup, vec2(0)) * " + index + "; }");
        glLinkProgram(program);
        assertEquals(GL_TRUE, glGetProgrami(program, GL_LINK_STATUS), glGetProgramInfoLog(program));
        return program;
    }

    private static void attach(int program, int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        assertEquals(GL_TRUE, glGetShaderi(shader, GL_COMPILE_STATUS), glGetShaderInfoLog(shader));
        glAttachShader(program, shader);
        glDeleteShader(shader);
    }
}
