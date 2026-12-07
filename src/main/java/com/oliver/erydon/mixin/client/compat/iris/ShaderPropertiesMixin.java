package com.oliver.erydon.mixin.client.compat.iris;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.client.pom.ComplementaryUnboundDev5SourceTransformer;
import com.oliver.erydon.client.pom.ErydonCuPomAdapterConfig;
import com.oliver.erydon.client.pom.ErydonCuPomRuntimeState;
import com.oliver.erydon.client.pom.ErydonIrisShaderPropertiesExtension;
import com.oliver.erydon.client.pom.InlaySubstrateTransport;
import net.irisshaders.iris.gl.texture.TextureDefinition;
import net.irisshaders.iris.helpers.StringPair;
import net.irisshaders.iris.shaderpack.option.ShaderPackOptions;
import net.irisshaders.iris.shaderpack.properties.ShaderProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.properties.ShaderProperties", remap = false)
public abstract class ShaderPropertiesMixin implements ErydonIrisShaderPropertiesExtension {
    @Unique
    private boolean erydon$cuPomEligible;
    @Unique
    private boolean erydon$complementary;

    @ModifyVariable(
            method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/shaderpack/option/ShaderPackOptions;Ljava/lang/Iterable;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/irisshaders/iris/shaderpack/preprocessor/PropertiesPreprocessor;preprocessSource(Ljava/lang/String;Lnet/irisshaders/iris/shaderpack/option/ShaderPackOptions;Ljava/lang/Iterable;)Ljava/lang/String;",
                    remap = false
            ),
            argsOnly = true,
            ordinal = 0,
            require = 1,
            remap = false
    )
    private String erydon$adaptRawShaderProperties(String contents) {
        ComplementaryUnboundDev5SourceTransformer.Result result =
                ComplementaryUnboundDev5SourceTransformer.adaptProperties(
                        contents,
                        ErydonCuPomAdapterConfig.configuredMode());
        erydon$cuPomEligible = result.eligible();
        InlaySubstrateTransport.setSourceSupported(false);
        com.oliver.erydon.client.pom.HighPolishShaderAdapter.beginShaderLoad(
                com.oliver.erydon.client.pom.HighPolishShaderAdapter.profileForProperties(contents),
                true, // CU also supplies the common Honed baseline when the master is off.
                com.oliver.erydon.client.ErydonHighPolish.activeSettings().glazingEnabled());
        erydon$complementary = com.oliver.erydon.client.pom.HighPolishShaderAdapter.profile()
                == com.oliver.erydon.client.pom.HighPolishShaderAdapter.Profile.COMPLEMENTARY;
        Erydon.LOGGER.info("[erydon] High polish/glazing shader profile: {}",
                com.oliver.erydon.client.pom.ComplementaryShaderProfiles.diagnostic(contents));
        ErydonCuPomRuntimeState.beginShaderLoad(result.eligible());
        if (result.changed()) {
            Erydon.LOGGER.info("[{}] Enabled the supported Complementary CTM-POM adapter in memory.",
                    Erydon.MOD_ID);
        }
        return result.text();
    }

    @Inject(
            method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/shaderpack/option/ShaderPackOptions;Ljava/lang/Iterable;)V",
            at = @At("RETURN"),
            require = 1,
            remap = false
    )
    private void erydon$registerCuPomSamplerDirectly(
            String contents,
            ShaderPackOptions options,
            Iterable<StringPair> environmentDefines,
            CallbackInfo ci
    ) {
        ShaderProperties properties = (ShaderProperties) (Object) this;
        if (com.oliver.erydon.client.pom.HighPolishShaderAdapter.profile()
                == com.oliver.erydon.client.pom.HighPolishShaderAdapter.Profile.COMPLEMENTARY) {
            properties.getIrisCustomTextures().put("erydonMetalLookup",
                    new TextureDefinition.PNGDefinition("erydon:metal_lookup"));
        }
        if (!erydon$cuPomEligible) {
            return;
        }
        properties.getIrisCustomTextures()
                .put("erydonCtmPomLookup",
                        new TextureDefinition.PNGDefinition("erydon:ctm_pom_lookup"));
    }

    @Override
    public boolean erydon$isCuPomEligible() {
        return erydon$cuPomEligible;
    }

    @Override
    public boolean erydon$isComplementary() {
        return erydon$complementary;
    }
}
