package com.oliver.erydon.client.compat.sodium;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Observes a failed CPU staging allocation without changing Sodium's allocation or exception. */
public final class SodiumChunkBufferDiagnostics {
    public static final String DISABLE_PROPERTY = "erydon.debug.disableSodiumChunkBufferDiagnostics";
    public static final String BUILDER = "me/jellysquid/mods/sodium/client/render/chunk/vertex/builder/ChunkMeshBufferBuilder";
    public static final String LOGGER_NAME = "Erydon/SodiumChunkBuffers";
    private static final Logger LOGGER = LoggerFactory.getLogger(LOGGER_NAME);
    private static final AtomicBoolean REPORTED = new AtomicBoolean();
    private static final String BUFFER = "Ljava/nio/ByteBuffer;";

    private SodiumChunkBufferDiagnostics() { }

    /** Resource inspection does not load Sodium, Minecraft or optional renderer classes. */
    public static boolean supported(String version) {
        if (!"0.5.13+mc1.20.1".equals(version)) return false;
        try (var input = SodiumChunkBufferDiagnostics.class.getClassLoader().getResourceAsStream(BUILDER + ".class")) {
            if (input == null) return false;
            var type = new ClassNode();
            new ClassReader(input).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return matchesAllocation(type);
        } catch (IOException | RuntimeException incompatible) { return false; }
    }

    static boolean matchesAllocation(ClassNode type) {
        if (!BUILDER.equals(type.name)
                || !hasField(type, "stride", "I", Opcodes.ACC_FINAL)
                || !hasField(type, "vertexCount", "I", 0)
                || !hasField(type, "vertexCapacity", "I", 0)
                || !hasField(type, "buffer", BUFFER, 0)) return false;
        MethodNode method = type.methods.stream().filter(m -> m.name.equals("reallocate") && m.desc.equals("(I)V"))
                .findFirst().orElse(null);
        if (method == null || (method.access & Opcodes.ACC_STATIC) != 0) return false;
        List<AbstractInsnNode> code = new ArrayList<>();
        for (var instruction : method.instructions) if (instruction.getOpcode() >= 0) code.add(instruction);
        return code.size() == 13
                && variable(code.get(0), Opcodes.ALOAD, 0) && variable(code.get(1), Opcodes.ALOAD, 0)
                && field(code.get(2), Opcodes.GETFIELD, "buffer", BUFFER)
                && variable(code.get(3), Opcodes.ILOAD, 1) && variable(code.get(4), Opcodes.ALOAD, 0)
                && field(code.get(5), Opcodes.GETFIELD, "stride", "I") && code.get(6).getOpcode() == Opcodes.IMUL
                && code.get(7) instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                && call.owner.equals("org/lwjgl/system/MemoryUtil") && call.name.equals("memRealloc")
                && call.desc.equals("(" + BUFFER + "I)" + BUFFER)
                && field(code.get(8), Opcodes.PUTFIELD, "buffer", BUFFER)
                && variable(code.get(9), Opcodes.ALOAD, 0) && variable(code.get(10), Opcodes.ILOAD, 1)
                && field(code.get(11), Opcodes.PUTFIELD, "vertexCapacity", "I")
                && code.get(12).getOpcode() == Opcodes.RETURN;
    }

    /** Only the failure path reads fields, formats values or attempts a log. The original OOME always wins. */
    public static void failed(ByteBuffer previous, int requestedBytes, int requestedCapacity,
                              int stride, int vertexCount, int previousCapacity) {
        try {
            if (!REPORTED.compareAndSet(false, true)) return;
            FailureFields data = fields(previous == null ? 0 : previous.capacity(), requestedBytes,
                    requestedCapacity, stride, vertexCount, previousCapacity);
            LOGGER.error("ERYDON_SODIUM_CHUNK_ALLOCATION_FAILED currentVertices={} previousVertexCapacity={} "
                            + "requestedVertexCapacity={} stride={} requestedBytes={} mathematicalBytes={} "
                            + "previousBufferBytes={} integerOverflow={}",
                    data.currentVertices(), data.previousVertexCapacity(), data.requestedVertexCapacity(), data.stride(),
                    data.requestedBytes(), data.mathematicalBytes(), data.previousBufferBytes(), data.integerOverflow());
        } catch (Throwable diagnosticFailure) {
            // Memory pressure may also prevent logging. Do not obscure or replace the allocation failure.
        }
    }

    static FailureFields fields(int previousBufferBytes, int requestedBytes, int requestedCapacity,
                                int stride, int vertexCount, int previousCapacity) {
        long mathematicalBytes = (long) requestedCapacity * stride;
        return new FailureFields(vertexCount, previousCapacity, requestedCapacity, stride, requestedBytes,
                mathematicalBytes, previousBufferBytes, mathematicalBytes != requestedBytes);
    }

    record FailureFields(int currentVertices, int previousVertexCapacity, int requestedVertexCapacity,
                         int stride, int requestedBytes, long mathematicalBytes, int previousBufferBytes,
                         boolean integerOverflow) { }

    private static boolean hasField(ClassNode type, String name, String descriptor, int flags) {
        return type.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(descriptor)
                && (f.access & flags) == flags);
    }
    private static boolean variable(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }
    private static boolean field(AbstractInsnNode instruction, int opcode, String name, String descriptor) {
        return instruction instanceof FieldInsnNode field && field.getOpcode() == opcode
                && field.owner.equals(BUILDER) && field.name.equals(name) && field.desc.equals(descriptor);
    }
}
