package com.oliver.erydon.mixin.client.compat.ordinary;

import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate.MeshFormat;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.irisshaders.iris.compat.sodium.impl.vertex_format.terrain_xhfp.XHFPModelVertexType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ChunkBuildBuffers.class, remap = false)
abstract class PackedMeshFormatMixin {
    @Shadow @Final private ChunkVertexType vertexType;

    @Inject(method = "createMesh", at = @At("RETURN"))
    private void erydon$certifyVertexType(TerrainRenderPass pass, CallbackInfoReturnable<BuiltSectionMeshParts> info) {
        if (pass == DefaultTerrainRenderPasses.SOLID && info.getReturnValue() instanceof MeshFormat mesh) {
            mesh.erydon$setXhfp(vertexType.getClass() == XHFPModelVertexType.class
                    && vertexType.getVertexFormat() == XHFPModelVertexType.VERTEX_FORMAT);
        }
    }
}
