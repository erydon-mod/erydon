package com.oliver.erydon.client.compat.sodium;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Narrow backport of Sodium PR #3139; inspect resources without loading renderer classes. */
public final class SodiumArenaUploadCompat {
    public static final String DISABLE_PROPERTY = "erydon.debug.disableSodiumArenaUploadFix";
    public static final String ARENA = "me/jellysquid/mods/sodium/client/gl/arena/GlBufferArena";
    private static final String PENDING = "me/jellysquid/mods/sodium/client/gl/arena/PendingUpload";
    private static final String NATIVE = "me/jellysquid/mods/sodium/client/util/NativeBuffer";
    private static final String COMMAND = "Lme/jellysquid/mods/sodium/client/gl/device/CommandList;";

    private SodiumArenaUploadCompat() { }

    public static boolean supported(String version) {
        if (!"0.5.13+mc1.20.1".equals(version)) return false;
        try (var input = SodiumArenaUploadCompat.class.getClassLoader().getResourceAsStream(ARENA + ".class")) {
            if (input == null) return false;
            var type = new ClassNode();
            new ClassReader(input).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return matches(type);
        } catch (IOException | RuntimeException incompatible) { return false; }
    }

    /** Buffers already consist of whole vertices, so conversion before summing is exact. */
    public static int elements(int bytes, int stride) {
        if (stride <= 0 || bytes < 0 || bytes % stride != 0) {
            throw new IllegalArgumentException("Sodium upload must contain whole vertices with a positive stride");
        }
        return bytes / stride;
    }

    static boolean matches(ClassNode type) {
        if (!ARENA.equals(type.name) || type.fields.stream().noneMatch(field -> field.name.equals("stride")
                && field.desc.equals("I") && (field.access & Opcodes.ACC_FINAL) != 0)) return false;
        MethodNode upload = method(type, "upload", "(" + COMMAND + "Ljava/util/stream/Stream;)Z");
        MethodNode length = method(type, "lambda$upload$0", "(L" + PENDING + ";)I");
        MethodNode attempt = method(type, "tryUpload", "(" + COMMAND + "L" + PENDING + ";)Z");
        if (upload == null || length == null || attempt == null) return false;
        List<AbstractInsnNode> code = code(upload), mapper = code(length), tryCode = code(attempt);
        if (mapper.size() != 4 || !variable(mapper.get(0), Opcodes.ALOAD, 0)
                || !call(mapper.get(1), PENDING, "getDataBuffer", "()L" + NATIVE + ";")
                || !call(mapper.get(2), NATIVE, "getLength", "()I")
                || mapper.get(3).getOpcode() != Opcodes.IRETURN) return false;
        int maps = 0, sums = 0, grows = 0, divisions = 0;
        for (int i = 0; i < code.size(); i++) {
            var instruction = code.get(i);
            if (instruction.getOpcode() == Opcodes.IDIV || instruction.getOpcode() == Opcodes.LDIV) return false;
            if (call(instruction, "java/util/stream/Stream", "mapToInt",
                    "(Ljava/util/function/ToIntFunction;)Ljava/util/stream/IntStream;")) {
                maps++;
                if (i == 0 || !(code.get(i - 1) instanceof InvokeDynamicInsnNode lambda)
                        || java.util.Arrays.stream(lambda.bsmArgs).noneMatch(argument -> argument instanceof org.objectweb.asm.Handle handle
                        && handle.getOwner().equals(ARENA) && handle.getName().equals("lambda$upload$0"))) return false;
            }
            if (call(instruction, "java/util/stream/IntStream", "sum", "()I")) {
                sums++;
                if (i + 6 >= code.size() || !variable(code.get(i + 1), Opcodes.ISTORE, 5)
                        || !variable(code.get(i + 2), Opcodes.ALOAD, 0) || !variable(code.get(i + 3), Opcodes.ALOAD, 1)
                        || !variable(code.get(i + 4), Opcodes.ILOAD, 5) || code.get(i + 5).getOpcode() != Opcodes.I2L
                        || !call(code.get(i + 6), ARENA, "ensureCapacity", "(" + COMMAND + "J)V")) return false;
            }
            if (call(instruction, ARENA, "ensureCapacity", "(" + COMMAND + "J)V")) grows++;
        }
        for (int i = 0; i < tryCode.size(); i++) if (tryCode.get(i).getOpcode() == Opcodes.IDIV) {
            if (i < 3 || !call(tryCode.get(i - 3), "java/nio/ByteBuffer", "remaining", "()I")
                    || !variable(tryCode.get(i - 2), Opcodes.ALOAD, 0)
                    || !(tryCode.get(i - 1) instanceof FieldInsnNode field) || !field.owner.equals(ARENA)
                    || !field.name.equals("stride") || !field.desc.equals("I")) return false;
            divisions++;
        }
        return maps == 1 && sums == 1 && grows == 1 && divisions == 1;
    }

    private static MethodNode method(ClassNode type, String name, String descriptor) {
        return type.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor)).findFirst().orElse(null);
    }
    private static List<AbstractInsnNode> code(MethodNode method) {
        var result = new ArrayList<AbstractInsnNode>();
        for (var instruction : method.instructions) if (instruction.getOpcode() >= 0) result.add(instruction);
        return result;
    }
    private static boolean variable(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }
    private static boolean call(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(descriptor);
    }
}
