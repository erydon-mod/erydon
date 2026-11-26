package com.oliver.erydon.mixin.client.compat.ordinary;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegionManager;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;

@Mixin(value = RenderRegionManager.class, remap = false)
abstract class PackedUploadMixin {
    @WrapMethod(method = "uploadMeshes(Lme/jellysquid/mods/sodium/client/gl/device/CommandList;Lme/jellysquid/mods/sodium/client/render/chunk/region/RenderRegion;Ljava/util/Collection;)V")
    private void erydon$observeActualUpload(CommandList commands, RenderRegion region,
                                            Collection<ChunkBuildOutput> builds, Operation<Void> original) {
        try (var ignored = OrdinaryTerrainCertificate.prepareUpload(region, builds)) {
            original.call(commands, region, builds);
        }
    }
}
