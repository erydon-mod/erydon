package com.oliver.erydon.client.compat.sodium.fixture;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.client.compat.sodium.SodiumChunkBufferDiagnosticsLaunchChecks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** Probe-only inner operation: injects a controlled failure before any native allocation. */
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder", priority = 900, remap = false)
public abstract class SodiumChunkBufferFailureFixtureMixin {
    @WrapOperation(method = "reallocate(I)V", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryUtil;memRealloc(Ljava/nio/ByteBuffer;I)Ljava/nio/ByteBuffer;"),
            require = 1, remap = false)
    private ByteBuffer controlledAllocation(ByteBuffer previous, int bytes, Operation<ByteBuffer> original) {
        SodiumChunkBufferDiagnosticsLaunchChecks.FailureControl.beforeAllocation();
        return original.call(previous, bytes);
    }
}
