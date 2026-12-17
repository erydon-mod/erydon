package com.oliver.erydon.compat.lithium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.oliver.erydon.mixin.PalettedContainerSaveMixin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.util.Annotations;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class LithiumSavePaletteTest {
    @Test
    void injectorOutranksTheOverwriteAndTargetsOnlyTemporaryPaletteSizing() throws Exception {
        try (var input = PalettedContainerSaveMixin.class.getResourceAsStream("PalettedContainerSaveMixin.class")) {
            var mixin = Annotations.getInvisible(read(input), Mixin.class);
            assertTrue(Annotations.getValue(mixin, "priority", 1000) > 1000);
        }
        var hook = Arrays.stream(PalettedContainerSaveMixin.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(ModifyExpressionValue.class)).findFirst().orElseThrow()
                .getAnnotation(ModifyExpressionValue.class);
        assertArrayEquals(new String[]{"serialize"}, hook.method());
        assertEquals(1, hook.require());
        assertEquals(1, hook.allow());
        assertEquals(0, hook.at()[0].ordinal());
        assertTrue(hook.at()[0].target().endsWith("PaletteStorage;getElementBits()I"));
        assertTrue(hook.slice()[0].to().target().endsWith("PalettedContainer$PaletteProvider;getContainerSize()I"));
        try (var input = getClass().getResourceAsStream("/net/minecraft/world/chunk/PalettedContainer.class")) {
            assertEquals(List.of("bits", "palette", "size"), sites(read(input), "serialize", "BiMapPalette"));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ERYDON_LITHIUM_TEST_JAR", matches = ".+")
    void lithiumPackedDataReuseReadsTheUnmodifiedWidthOutsideTheSlice() throws Exception {
        try (var jar = new ZipFile(System.getenv("ERYDON_LITHIUM_TEST_JAR"));
             var input = jar.getInputStream(jar.getEntry(
                     "me/jellysquid/mods/lithium/mixin/chunk/serialization/PalettedContainerMixin.class"))) {
            assertEquals(List.of("bits", "palette", "size", "bits"),
                    sites(read(input), "method_44345", "LithiumHashPalette"));
        }
    }

    private static List<String> sites(ClassNode owner, String method, String palette) {
        var sites = new ArrayList<String>();
        var serializer = owner.methods.stream().filter(m -> m.name.equals(method)).findFirst().orElseThrow();
        for (var instruction : serializer.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            switch (call.name) {
                case "getElementBits", "method_34896" -> sites.add("bits");
                case "getContainerSize", "method_38312" -> sites.add("size");
                case "<init>" -> { if (call.owner.endsWith("/" + palette)) sites.add("palette"); }
            }
        }
        return sites;
    }

    private static ClassNode read(InputStream input) throws Exception {
        var type = new ClassNode();
        new ClassReader(input).accept(type, 0);
        return type;
    }
}
