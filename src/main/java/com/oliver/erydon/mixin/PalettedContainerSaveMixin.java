package com.oliver.erydon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

// The injector must outrank Lithium 0.11.4's priority-1000 serialize overwrite.
@Mixin(value = PalettedContainer.class, priority = 1100)
public abstract class PalettedContainerSaveMixin {
    private static final boolean CAP_SAVE_PALETTE =
            Boolean.parseBoolean(System.getProperty("erydon.perf.save_palette_cap", "true"));

    // Both serializers size their temporary palette before querying the section size.
    // Lithium's later width check must see the actual bits before reusing packed data.
    @ModifyExpressionValue(method = "serialize", require = 1, allow = 1,
            slice = @Slice(to = @At(value = "INVOKE", ordinal = 0, target =
                    "Lnet/minecraft/world/chunk/PalettedContainer$PaletteProvider;getContainerSize()I")),
            at = @At(value = "INVOKE", ordinal = 0, target =
                    "Lnet/minecraft/util/collection/PaletteStorage;getElementBits()I"))
    private int erydon$capTemporaryPaletteBits(int storageBits, IndexedIterable<?> ids,
                                               PalettedContainer.PaletteProvider provider) {
        return CAP_SAVE_PALETTE
                ? Math.min(storageBits, MathHelper.ceilLog2(provider.getContainerSize()))
                : storageBits;
    }
}
