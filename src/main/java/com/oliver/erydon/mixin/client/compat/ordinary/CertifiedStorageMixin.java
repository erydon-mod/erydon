package com.oliver.erydon.mixin.client.compat.ordinary;

import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate;
import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate.Evidence;
import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate.Storage;
import me.jellysquid.mods.sodium.client.gl.arena.GlBufferSegment;
import me.jellysquid.mods.sodium.client.gl.util.VertexRange;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SectionRenderDataStorage.class, remap = false)
abstract class CertifiedStorageMixin implements Storage {
    @Unique private Evidence[] erydon$metalProof;

    @Inject(method = "setMeshes", at = @At("RETURN"))
    private void erydon$acceptActuallyStoredMesh(int section, GlBufferSegment segment, VertexRange[] ranges,
                                                  CallbackInfo ci) {
        Evidence found = OrdinaryTerrainCertificate.adoptUpload(
                (SectionRenderDataStorage) (Object) this, section, segment, ranges);
        if (found != null && erydon$metalProof == null) {
            erydon$metalProof = new Evidence[RenderRegion.REGION_SIZE];
        }
        if (erydon$metalProof != null) erydon$metalProof[section] = found;
    }

    @Inject(method = "removeMeshes", at = @At("HEAD"))
    private void erydon$invalidateRemovedMesh(int section, CallbackInfo ci) {
        if (erydon$metalProof != null) erydon$metalProof[section] = null;
    }

    @Override
    public Evidence erydon$metalCertificate(int section) {
        return erydon$metalProof == null ? null : erydon$metalProof[section];
    }
}
