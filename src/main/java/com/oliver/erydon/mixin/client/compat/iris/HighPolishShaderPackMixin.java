package com.oliver.erydon.mixin.client.compat.iris;

import com.google.common.collect.ImmutableList;
import com.oliver.erydon.client.pom.ComplementaryStoneLightVoxels;
import com.oliver.erydon.client.pom.ErydonIrisShaderPropertiesExtension;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter;
import net.irisshaders.iris.helpers.StringPair;
import net.irisshaders.iris.shaderpack.IdMap;
import net.irisshaders.iris.shaderpack.include.AbsolutePackPath;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.irisshaders.iris.shaderpack.option.ShaderPackOptions;
import net.irisshaders.iris.shaderpack.properties.ShaderProperties;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Parse the existing ID map once, before Iris eagerly reads its base shaders. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.ShaderPack", remap = false)
abstract class HighPolishShaderPackMixin {
    @Shadow @Final private ShaderPackOptions shaderPackOptions;
    @Shadow @Final private ShaderProperties shaderProperties;
    @Shadow @Final private Function<AbsolutePackPath, String> sourceProvider;
    @Shadow @Final private List<String> dimensionIds;
    @Shadow private Map<NamespacedId, String> dimensionMap;
    @Unique private IdMap erydon$earlyIdMap;

    @Inject(method = "<init>(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;)V",
            at = @At("RETURN"), remap = false, require = 1)
    private void erydon$captureActiveResourcePackMode(Path root, Map<String, String> changedOptions,
                                                     ImmutableList<StringPair> environment, CallbackInfo ci) {
        HighPolishShaderAdapter.captureResourcePackMode(
                com.oliver.erydon.client.pom.HighPolishShaderOptions.resourcePackMode(shaderPackOptions));
    }

    @Inject(method = "<init>(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;)V",
            at = @At(value = "NEW", target = "net/irisshaders/iris/shaderpack/programs/ProgramSet"),
            remap = false, require = 1)
    private void erydon$checkIdsBeforePrograms(Path root, Map<String, String> changedOptions,
                                              ImmutableList<StringPair> environment, CallbackInfo ci) {
        ComplementaryStoneLightVoxels.reset();
        boolean complementary = ((ErydonIrisShaderPropertiesExtension) (Object) shaderProperties).erydon$isComplementary();
        if (!HighPolishShaderAdapter.requested() && !complementary) return;
        IdMap ids = HighPolishIdMapAccessor.erydon$create(root, shaderPackOptions, environment);
        erydon$earlyIdMap = ids;
        HighPolishShaderAdapter.acceptMaterialIds(id -> ids.getBlockProperties().containsKey(id)
                || ids.getTagEntries().containsKey(id));
        var roots = new HashSet<String>();
        for (String folder : dimensionIds) roots.add("/" + folder);
        String baseFolder = dimensionMap.getOrDefault(new NamespacedId("*", "*"), "");
        roots.add(baseFolder.isEmpty() ? "" : "/" + baseFolder);
        ComplementaryStoneLightVoxels.preflight(complementary,
                id -> ids.getBlockProperties().containsKey(id) || ids.getTagEntries().containsKey(id), roots,
                path -> sourceProvider.apply(AbsolutePackPath.fromAbsolutePath(path)));
        com.oliver.erydon.Erydon.LOGGER.info("[erydon] High polish/glazing material preflight: {}", HighPolishShaderAdapter.status());
    }

    @Redirect(method = "<init>(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;)V",
            at = @At(value = "NEW", target = "net/irisshaders/iris/shaderpack/IdMap"),
            remap = false, require = 1)
    private IdMap erydon$reuseCheckedIds(Path root, ShaderPackOptions options, Iterable<StringPair> environment) {
        IdMap checked = erydon$earlyIdMap;
        erydon$earlyIdMap = null;
        return checked != null ? checked : HighPolishIdMapAccessor.erydon$create(root, options, environment);
    }
}
