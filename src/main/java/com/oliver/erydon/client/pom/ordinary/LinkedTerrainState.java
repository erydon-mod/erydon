package com.oliver.erydon.client.pom.ordinary;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.opengl.ARBProgramInterfaceQuery;
import org.lwjgl.opengl.ARBSeparateShaderObjects;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryStack;

final class LinkedTerrainState {
    private final int stockProgram, ordinaryProgram, maxUnits;
    private final List<Sampler> manifest;
    private final List<Numeric> numeric;
    private boolean mapped;

    private record Uniform(String name, int type, int size, int location) {}

    private record Sampler(String name, int binding, int stockLocation, int ordinaryLocation) {}

    private record Resource(int unit, int object, int sampler) {}

    private record Numeric(String name, int type, int components, int stockLocation, int ordinaryLocation) {}

    private record Manifest(List<Sampler> samplers, List<Numeric> numeric) {}

    LinkedTerrainState(int stockProgram, int ordinaryProgram) {
        this.stockProgram = stockProgram;
        this.ordinaryProgram = ordinaryProgram;
        var caps = GL.getCapabilities();
        if (!caps.GL_ARB_program_interface_query || !caps.GL_ARB_separate_shader_objects) {
            throw new IllegalStateException("Missing linked resource introspection or program uniforms");
        }
        int stage = GL43.GL_SHADER_STORAGE_BLOCK;
        if (ARBProgramInterfaceQuery.glGetProgramInterfacei(stockProgram, stage, GL43.GL_ACTIVE_RESOURCES) != 0
                || ARBProgramInterfaceQuery.glGetProgramInterfacei(ordinaryProgram, stage, GL43.GL_ACTIVE_RESOURCES) != 0
                || GL20.glGetProgrami(stockProgram, GL31.GL_ACTIVE_UNIFORM_BLOCKS) != 0
                || GL20.glGetProgrami(ordinaryProgram, GL31.GL_ACTIVE_UNIFORM_BLOCKS) != 0) {
            throw new IllegalStateException("Linked SOLID programs need an independent block binding");
        }
        maxUnits = GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS);
        var link = discover(stockProgram, ordinaryProgram);
        manifest = link.samplers;
        numeric = link.numeric;
        if (manifest.stream().noneMatch(entry -> entry.name.equals("erydonMetalLookup"))) {
            throw new IllegalStateException("Missing linked metal lookup from common sampler manifest");
        }
    }

    StaticProof captureStock() {
        if (mapped) return null;
        return new StaticProof(readResources(stockProgram, false), readNumeric(stockProgram, false));
    }

    void compareAndMap(StaticProof proof) {
        if (mapped) return;
        if (proof == null || proof.stock.size() != manifest.size()) throw new IllegalStateException("Missing stock bindings");
        var alternate = readResources(ordinaryProgram, true);
        for (int i = 0;i<manifest.size();i++) {
            Resource old = proof.stock.get(i), now = alternate.get(i);
            if (old.object != now.object || old.sampler != now.sampler) {
                throw new IllegalStateException("Stock and alternate bind different texture/sampler objects for "+manifest.get(i).name);
            }
        }
        List<int[]> values = readNumeric(ordinaryProgram, true);
        for (int i = 0;i<values.size();i++) {
            if (!Arrays.equals(proof.numeric.get(i), values.get(i))) {
                throw new IllegalStateException("Initial numeric uniform mismatch: "+numeric.get(i).name);
            }
        }
        for (int i = 0;i<manifest.size();i++) {
            ARBSeparateShaderObjects.glProgramUniform1i(ordinaryProgram, manifest.get(i).ordinaryLocation, proof.stock.get(i).unit);
        }
        mapped = true;
    }

    private List<Resource> readResources(int program, boolean ordinary) {
        var resources = new ArrayList<Resource>(manifest.size());
        int previous = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        try {
            for (Sampler sampler:manifest) {
                int location = ordinary?sampler.ordinaryLocation:sampler.stockLocation;
                int unit = GL20.glGetUniformi(program, location);
                if (unit<0 || unit >= maxUnits) throw new IllegalStateException("Invalid unit for "+sampler.name);
                GL13.glActiveTexture(GL13.GL_TEXTURE0+unit);
                int object = GL11.glGetInteger(sampler.binding);
                int samplerObject = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, unit);
                if (object == 0) throw new IllegalStateException("Unbound linked resource "+sampler.name);
                resources.add(new Resource(unit, object, samplerObject));
            }
        } finally {
            GL13.glActiveTexture(previous);
        }
        return resources;
    }

    private List<int[]> readNumeric(int program, boolean ordinary) {
        var values = new ArrayList<int[]>(numeric.size());
        try (var stack = MemoryStack.stackPush()) {
            FloatBuffer floats = stack.mallocFloat(16);
            IntBuffer integers = stack.mallocInt(16);
            for (Numeric row:numeric) {
                int location = ordinary?row.ordinaryLocation:row.stockLocation;
                int[] bits = new int[row.components];
                if (floatValue(row.type)) {
                    GL20.glGetUniformfv(program, location, floats);
                    for (int i = 0;i<bits.length;i++) bits[i] = Float.floatToRawIntBits(floats.get(i));
                } else {
                    GL20.glGetUniformiv(program, location, integers);
                    for (int i = 0;i<bits.length;i++) bits[i] = integers.get(i);
                }
                values.add(bits);
            }
        }
        return values;
    }

    static final class StaticProof {
        private final List<Resource> stock;
        private final List<int[]> numeric;
        StaticProof(List<Resource> stock, List<int[]> numeric) {
            this.stock = stock;
            this.numeric = numeric;
        }
    }

    private static Manifest discover(int stock, int ordinary) {
        Map<String, Uniform> old = uniforms(stock);
        var samplers = new ArrayList<Sampler>();
        var numeric = new ArrayList<Numeric>();
        for (Uniform row:uniforms(ordinary).values()) {
            Uniform input = old.get(row.name);
            if (input == null || input.type != row.type || input.size != row.size) {
                throw new IllegalStateException("Unmatched ordinary uniform "+row.name);
            }
            int binding = textureBinding(row.type);
            if (binding != 0) {
                if (row.size != 1 || row.location<0 || input.location<0) {
                    throw new IllegalStateException("Sampler arrays or inactive location unsupported: "+row.name);
                }
                samplers.add(new Sampler(row.name, binding, input.location, row.location));
            } else {
                int width = numericWidth(row.type);
                if (width == 0 || row.size != 1 || row.location<0 || input.location<0) {
                    throw new IllegalStateException("Unexpected active uniform "+row.name+" type "+Integer.toHexString(row.type));
                }
                numeric.add(new Numeric(row.name, row.type, width, input.location, row.location));
            }
        }
        return new Manifest(List.copyOf(samplers), List.copyOf(numeric));
    }

    private static Map<String, Uniform> uniforms(int program) {
        var result = new LinkedHashMap<String, Uniform>();
        try (var stack = MemoryStack.stackPush()) {
            IntBuffer size = stack.mallocInt(1), type = stack.mallocInt(1);
            int count = GL20.glGetProgrami(program, GL20.GL_ACTIVE_UNIFORMS);
            for (int i = 0;i<count;i++) {
                String name = GL20.glGetActiveUniform(program, i, size, type);
                if (name.isEmpty() || result.put(name, new Uniform(name, type.get(0), size.get(0),
                        GL20.glGetUniformLocation(program, name))) != null) {
                    throw new IllegalStateException("Invalid active uniform manifest");
                }
            }
        }
        return result;
    }

    private static int textureBinding(int type) {
        return switch (type) {
            // sampler2D / sampler2DShadow / isampler2D / usampler2D
            case 0x8b5e, 0x8b62, 0x8dca, 0x8dd2 -> GL11.GL_TEXTURE_BINDING_2D;
            // sampler3D / isampler3D / usampler3D
            case 0x8b5f, 0x8dcb, 0x8dd3 -> GL12.GL_TEXTURE_BINDING_3D;
            default -> 0;
        };
    }

    private static int numericWidth(int type) {
        return switch (type) {
            case GL11.GL_FLOAT, GL11.GL_INT, GL11.GL_UNSIGNED_INT, 0x8b56 -> 1;
            case 0x8b50, 0x8b53, 0x8b57, 0x8dc6 -> 2;
            case 0x8b51, 0x8b54, 0x8b58, 0x8dc7 -> 3;
            case 0x8b52, 0x8b55, 0x8b59, 0x8dc8, 0x8b5a -> 4;
            case 0x8b5b -> 9;
            case 0x8b5c -> 16;
            case 0x8b65, 0x8b67 -> 6;
            case 0x8b66, 0x8b69 -> 8;
            case 0x8b68, 0x8b6a -> 12;
            default -> 0;
        };
    }

    private static boolean floatValue(int type) {
        return type == GL11.GL_FLOAT || type >= 0x8b50 && type <= 0x8b52
                || type >= 0x8b5a && type <= 0x8b5c || type >= 0x8b65 && type <= 0x8b6a;
    }
}
