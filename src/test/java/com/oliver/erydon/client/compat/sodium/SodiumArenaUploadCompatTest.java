package com.oliver.erydon.client.compat.sodium;

import com.oliver.erydon.mixin.ErydonMixinPlugin;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SodiumArenaUploadCompatTest {
    @Test void actualPinnedSodiumHasTheUnfixedContractAndOtherVersionsAreExcluded() {
        assertTrue(SodiumArenaUploadCompat.supported("0.5.13+mc1.20.1"));
        for (String version : new String[]{"0.5.12+mc1.20.1", "0.5.13", "0.5.13+mc1.20.4", "0.6.0", "0.7.0", ""}) {
            assertFalse(SodiumArenaUploadCompat.supported(version), version);
        }
    }

    @Test void compactAndIrisStridesCountWholeVerticesWithoutByteSumOverflow() {
        for (int stride : new int[]{20, 40}) {
            assertEquals(0, SodiumArenaUploadCompat.elements(0, stride));
            assertEquals(4, SodiumArenaUploadCompat.elements(4 * stride, stride));
            // These stand-in lengths allocate no buffers. The original 2.4GB byte sum wraps negative.
            assertTrue(IntStream.of(1_200_000_000, 1_200_000_000).sum() < 0);
            assertEquals(2_400_000_000L / stride, IntStream.of(1_200_000_000, 1_200_000_000)
                    .map(bytes -> SodiumArenaUploadCompat.elements(bytes, stride)).sum());
        }
        assertThrows(IllegalArgumentException.class, () -> SodiumArenaUploadCompat.elements(80, 0));
        assertThrows(IllegalArgumentException.class, () -> SodiumArenaUploadCompat.elements(80, -40));
        assertThrows(IllegalArgumentException.class, () -> SodiumArenaUploadCompat.elements(-40, 40));
        assertThrows(IllegalArgumentException.class, () -> SodiumArenaUploadCompat.elements(81, 40));
    }

    @Test void alreadyFixedOrChangedBytecodeDoesNotGetConvertedTwice() throws Exception {
        for (int mutation = 0; mutation < 4; mutation++) {
            ClassNode type = read();
            if (mutation == 0) {
                MethodNode mapper = type.methods.stream().filter(m -> m.name.equals("lambda$upload$0")).findFirst().orElseThrow();
                mapper.instructions.insertBefore(mapper.instructions.getLast(), new InsnNode(Opcodes.IDIV));
            } else for (MethodNode method : type.methods) for (AbstractInsnNode instruction : method.instructions) {
                if (mutation == 1 && method.name.equals("upload") && instruction instanceof MethodInsnNode call && call.name.equals("mapToInt")) call.name = "mapToLong";
                if (mutation == 2 && method.name.equals("upload") && instruction.getOpcode() == Opcodes.I2L) method.instructions.insertBefore(instruction, new InsnNode(Opcodes.IDIV));
                if (mutation == 3 && method.name.equals("tryUpload") && instruction instanceof FieldInsnNode field && field.name.equals("stride")) field.name = "differentStride";
            }
            assertFalse(SodiumArenaUploadCompat.matches(type), "Mutation " + mutation);
        }
    }

    @Test void debugBypassExcludesTheMixinBeforeOptionalModLookup() {
        String property = SodiumArenaUploadCompat.DISABLE_PROPERTY, previous = System.getProperty(property);
        try {
            System.setProperty(property, "true");
            assertFalse(new ErydonMixinPlugin().shouldApplyMixin(SodiumArenaUploadCompat.ARENA.replace('/', '.'),
                    "com.oliver.erydon.mixin.client.compat.sodium.SodiumArenaUploadMixin"));
        } finally {
            if (previous == null) System.clearProperty(property); else System.setProperty(property, previous);
        }
    }

    @Test void resourceGuardDoesNotLoadMinecraftOrSodiumClasses() throws Exception {
        String helper = SodiumArenaUploadCompat.class.getName();
        ClassLoader isolated = new ClassLoader(getClass().getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(helper)) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) try (var input = getResourceAsStream(name.replace('.', '/') + ".class")) {
                            if (input == null) throw new ClassNotFoundException(name);
                            byte[] bytes = input.readAllBytes(); loaded = defineClass(name, bytes, 0, bytes.length);
                        } catch (java.io.IOException failure) { throw new ClassNotFoundException(name, failure); }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                }
                if (name.startsWith("net.minecraft.") || name.startsWith("net.fabricmc.")
                        || name.startsWith("me.jellysquid.") || name.startsWith("net.irisshaders.")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        assertEquals(Boolean.TRUE, Class.forName(helper, true, isolated).getMethod("supported", String.class)
                .invoke(null, "0.5.13+mc1.20.1"));
    }

    private static ClassNode read() throws Exception {
        try (var input = SodiumArenaUploadCompat.class.getClassLoader().getResourceAsStream(SodiumArenaUploadCompat.ARENA + ".class")) {
            assertNotNull(input);
            ClassNode type = new ClassNode(); new ClassReader(input).accept(type, 0); return type;
        }
    }
}
