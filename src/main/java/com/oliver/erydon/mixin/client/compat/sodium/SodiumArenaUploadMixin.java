package com.oliver.erydon.mixin.client.compat.sodium;

import com.oliver.erydon.client.compat.sodium.SodiumArenaUploadCompat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.ToIntFunction;

/** Sodium 0.5.13 counts pending bytes as vertices when growing an arena (upstream PR #3139). */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.gl.arena.GlBufferArena", remap = false)
public abstract class SodiumArenaUploadMixin {
    @Shadow @Final private int stride;

    @ModifyArg(method = "upload(Lme/jellysquid/mods/sodium/client/gl/device/CommandList;Ljava/util/stream/Stream;)Z",
            at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;mapToInt(Ljava/util/function/ToIntFunction;)Ljava/util/stream/IntStream;"),
            index = 0, require = 1, remap = false)
    private ToIntFunction<Object> erydon$countUploadVertices(ToIntFunction<Object> byteLengths) {
        // Divide each aligned buffer before the int sum, avoiding overflow of the byte total.
        return upload -> SodiumArenaUploadCompat.elements(byteLengths.applyAsInt(upload), stride);
    }
}
