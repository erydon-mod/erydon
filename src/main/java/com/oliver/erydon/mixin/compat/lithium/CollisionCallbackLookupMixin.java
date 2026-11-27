package com.oliver.erydon.mixin.compat.lithium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.compat.lithium.CollisionCallbackCache;
import com.oliver.erydon.compat.lithium.LithiumCollisionLookupCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = LithiumCollisionLookupCompat.PREDICATE, remap = false)
abstract class CollisionCallbackLookupMixin {
    @WrapOperation(method = "test", require = 0, allow = 1, at = @At(value = "INVOKE",
            target = "Lme/jellysquid/mods/lithium/common/reflection/ReflectionUtil;hasMethodOverride(Ljava/lang/Class;Ljava/lang/Class;ZLjava/lang/String;[Ljava/lang/Class;)Z"))
    private boolean erydon$reuseAbsentCallback(Class<?> type, Class<?> stop, boolean fallback, String method,
                                               Class<?>[] parameters, Operation<Boolean> original) {
        return CollisionCallbackCache.lookup(type, stop, fallback, method, parameters, original);
    }
}
