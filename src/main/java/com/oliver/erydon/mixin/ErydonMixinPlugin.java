package com.oliver.erydon.mixin;

import com.oliver.erydon.compat.ReiTagCompatibility;
import com.oliver.erydon.client.pom.InlaySubstrateVertexFormat;
import com.oliver.erydon.client.compat.sodium.SodiumArenaUploadCompat;
import com.oliver.erydon.client.compat.sodium.SodiumChunkBufferDiagnostics;
import com.oliver.erydon.compat.lithium.LithiumCollisionLookupCompat;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class ErydonMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".ReiTagNodesMixin")) {
            return ReiTagCompatibility.isOwner();
        }
        if (mixinClassName.equals("com.oliver.erydon.mixin.ArchPropertyMapMixin")) {
            return Boolean.parseBoolean(System.getProperty("erydon.arch.sharePropertyMaps", "true"))
                    && !FabricLoader.getInstance().isModLoaded("ferritecore");
        }
        if (mixinClassName.equals("com.oliver.erydon.mixin.client.compat.sodium.SodiumChunkBufferAllocationMixin")) {
            return !Boolean.getBoolean(SodiumChunkBufferDiagnostics.DISABLE_PROPERTY) && SodiumChunkBufferHooks.SUPPORTED;
        }
        if (mixinClassName.contains(".compat.sodium.")) {
            return !Boolean.getBoolean(SodiumArenaUploadCompat.DISABLE_PROPERTY) && SodiumArenaHooks.SUPPORTED;
        }
        if (mixinClassName.contains(".compat.conquest.")) {
            return FabricLoader.getInstance().isModLoaded("conquest");
        }
        if (mixinClassName.contains(".compat.axiom.")) {
            return FabricLoader.getInstance().isModLoaded("axiom") && switch (mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1)) {
                case "ApplyAuthoredSettingsMixin", "RequestAuthoredSettingsMixin", "AuthoredRegionMixin" -> !AxiomChunkHandlers.PRESENT;
                case "ApplyAuthoredSettingsChunkMixin", "RequestAuthoredSettingsChunkMixin" -> AxiomChunkHandlers.PRESENT;
                default -> true;
            };
        }
        if (mixinClassName.contains(".compat.iris.")) {
            if (!FabricLoader.getInstance().isModLoaded("iris")) return false;
            if (mixinClassName.equals("com.oliver.erydon.mixin.client.compat.iris.InlaySubstrateVertexMixin")
                    || mixinClassName.equals("com.oliver.erydon.mixin.client.compat.iris.CornicePartBlockContextAccessor")) {
                return IrisTerrainHooks.SUPPORTED;
            }
            return true;
        }
        if (mixinClassName.contains(".compat.continuity.")) {
            return FabricLoader.getInstance().isModLoaded("continuity");
        }
        if (mixinClassName.contains(".compat.starlight.")) {
            return FabricLoader.getInstance().getModContainer("starlight")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()
                            .equals("1.1.3-1.20.1+fabric.981937a"))
                    .orElse(false);
        }
        if (mixinClassName.equals("com.oliver.erydon.mixin.compat.lithium.CollisionCallbackLookupMixin")) {
            return FabricLoader.getInstance().isModLoaded("lithium")
                    && !Boolean.getBoolean("erydon.debug.disableLithiumCollisionLookupCache")
                    && LithiumCollisionLookupCompat.supported();
        }
        if (mixinClassName.contains(".compat.lithium.")) {
            return FabricLoader.getInstance().getModContainer("lithium")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals("0.11.4"))
                    .orElse(false);
        }
        if (mixinClassName.contains(".compat.rei.")) {
            return FabricLoader.getInstance().isModLoaded("roughlyenoughitems");
        }
        if (mixinClassName.contains(".compat.worldedit.")) {
            return FabricLoader.getInstance().isModLoaded("worldedit");
        }
        if (mixinClassName.contains(".client.indium.")) {
            return FabricLoader.getInstance().isModLoaded("indium")
                    && FabricLoader.getInstance().isModLoaded("sodium");
        }
        if (mixinClassName.contains(".client.indigo.")) {
            return FabricLoader.getInstance().isModLoaded("fabric-renderer-indigo");
        }
        return true;
    }

    private static final class IrisTerrainHooks {
        private static final boolean SUPPORTED = InlaySubstrateVertexFormat.supported();
    }

    private static final class AxiomChunkHandlers {
        private static final boolean PRESENT = FabricLoader.getInstance().getModContainer("axiom")
                .flatMap(axiom -> axiom.findPath("com/moulberry/axiom/packets/AxiomServerboundSetBuffer$SetBlockBufferChunkProcessHandler.class"))
                .isPresent();
    }

    private static final class SodiumArenaHooks {
        private static final boolean SUPPORTED = FabricLoader.getInstance().getModContainer("sodium")
                .map(mod -> SodiumArenaUploadCompat.supported(mod.getMetadata().getVersion().getFriendlyString()))
                .orElse(false);
    }

    private static final class SodiumChunkBufferHooks {
        private static final boolean SUPPORTED = FabricLoader.getInstance().getModContainer("sodium")
                .map(mod -> SodiumChunkBufferDiagnostics.supported(mod.getMetadata().getVersion().getFriendlyString()))
                .orElse(false);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
