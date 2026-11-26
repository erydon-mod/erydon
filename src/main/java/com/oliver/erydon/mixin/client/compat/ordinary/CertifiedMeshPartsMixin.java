package com.oliver.erydon.mixin.client.compat.ordinary;

import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainCertificate.MeshFormat;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = BuiltSectionMeshParts.class, remap = false)
abstract class CertifiedMeshPartsMixin implements MeshFormat {
    @Unique private boolean erydon$nativeXhfp;

    @Override
    public void erydon$setXhfp(boolean matches) {
        erydon$nativeXhfp = matches;
    }

    @Override
    public boolean erydon$isXhfp() {
        return erydon$nativeXhfp;
    }
}
