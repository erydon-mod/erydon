package com.oliver.erydon.mixin.client.compat.sodium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.client.compat.sodium.SodiumChunkBufferDiagnostics;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** Failure-only observation at Sodium's CPU staging allocation boundary, never per quad. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder", remap = false)
public abstract class SodiumChunkBufferAllocationMixin {
    @Shadow @Final private int stride;
    @Shadow private int vertexCount;
    @Shadow private int vertexCapacity;

    @WrapOperation(method = "reallocate(I)V", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryUtil;memRealloc(Ljava/nio/ByteBuffer;I)Ljava/nio/ByteBuffer;"),
            require = 1, remap = false)
    private ByteBuffer erydon$reportFailedChunkAllocation(ByteBuffer previous, int bytes, Operation<ByteBuffer> original,
                                                          int requestedCapacity) {
        try {
            return original.call(previous, bytes);
        } catch (OutOfMemoryError failure) {
            try {
                SodiumChunkBufferDiagnostics.failed(previous, bytes, requestedCapacity, stride, vertexCount, vertexCapacity);
            } catch (Throwable diagnosticFailure) {
                // Even a linkage/initialization failure in diagnostics must retain the original OOME.
            }
            throw failure;
        }
    }
}
