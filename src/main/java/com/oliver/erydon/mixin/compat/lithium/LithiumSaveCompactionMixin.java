package com.oliver.erydon.mixin.compat.lithium;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.world.chunk.IdListPalette;
import net.minecraft.world.chunk.Palette;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Lithium 0.11.4 only. Its optional serializer may be disabled in lithium.properties. */
@Mixin(value = PalettedContainer.class, priority = 1100)
abstract class LithiumSaveCompactionMixin {
    private static final boolean CAP_LITHIUM_COMPACTION =
            Boolean.parseBoolean(System.getProperty("erydon.perf.save_palette_cap", "true"));

    // Lithium's short[mask + 1] costs 32 MiB for a 24-bit registry, even though
    // the section contains only 4096 blocks. For wide global IDs the temporary
    // palette is already a bounded identity map. Populate it in storage order.
    @WrapWithCondition(method = "serialize", require = 0, allow = 1, at = @At(value = "INVOKE",
            target = "Lme/jellysquid/mods/lithium/common/world/chunk/CompactingPackedIntegerArray;compact",
            remap = false))
    private <T> boolean erydon$compactWideBlockIds(@Coerce Object storage, Palette<T> source,
                                                  Palette<T> destination, short[] indices) {
        if (!CAP_LITHIUM_COMPACTION || !(storage instanceof PackedIntegerArray packed)
                || !(source instanceof IdListPalette<?>) || packed.getElementBits() < 20
                || indices.length != 4096 || packed.getSize() != indices.length) {
            return true;
        }
        for (int i = 0; i < indices.length; i++) {
            indices[i] = (short) destination.index(source.get(packed.get(i)));
        }
        return false;
    }
}
