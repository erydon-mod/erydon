package com.oliver.erydon.mixin.compat.rei;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Pseudo
@Mixin(targets = "me.shedaniel.rei.plugin.common.displays.tag.TagNodes", remap = false)
abstract class ReiTagNodesMixin {
    @Shadow @Final @Mutable public static Map<?, ?> TAG_DIR_MAP;
    @Shadow @Final @Mutable public static Map<?, ?> TAG_DATA_MAP;

    @Inject(method = "<clinit>", at = @At("RETURN"), require = 1)
    private static void erydon$protectTagMaps(CallbackInfo ci) {
        // REI publishes directories while workers read them and store results for
        // different registries. Keep per-registry data and other mods' maps intact.
        if (TAG_DIR_MAP.getClass() == HashMap.class) TAG_DIR_MAP = new ConcurrentHashMap<>(TAG_DIR_MAP);
        if (TAG_DATA_MAP.getClass() == HashMap.class) TAG_DATA_MAP = new ConcurrentHashMap<>(TAG_DATA_MAP);
    }
}
