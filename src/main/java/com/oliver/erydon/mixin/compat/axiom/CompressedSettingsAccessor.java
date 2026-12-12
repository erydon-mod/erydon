package com.oliver.erydon.mixin.compat.axiom;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.world_modification.CompressedBlockEntity", remap = false)
public interface CompressedSettingsAccessor {
    @Accessor("originalSize")
    int erydon$originalSize();

}
