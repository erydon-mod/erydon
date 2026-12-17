package com.oliver.erydon.mixin;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Pair;
import com.oliver.erydon.state.ArchPropertyMaps;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.stream.Collector;
import java.util.stream.Stream;

/** Reuse property metadata before vanilla constructs each owner-specific state. */
@Mixin(StateManager.class)
public abstract class ArchPropertyMapMixin {
    @WrapOperation(method = "method_28484", at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Stream;collect(Ljava/util/stream/Collector;)Ljava/lang/Object;",
            remap = false), require = 0)
    private static Object erydon$shareArchProperties(Stream<?> stream, Collector<?, ?, ?> collector,
            Operation<Object> original, @Local(argsOnly = true) Object owner,
            @Local(argsOnly = true, ordinal = 1) List<Pair<Property<?>, Comparable<?>>> tuple) {
        var pool = ArchPropertyMaps.pool(owner, tuple);
        int key = pool == null ? -1 : pool.key(tuple);
        if (key < 0) return original.call(stream, collector);
        var existing = pool.get(key);
        if (existing != null) return existing;
        Object collected = original.call(stream, collector);
        return pool.remember(key, (ImmutableMap<?, ?>) collected);
    }
}
