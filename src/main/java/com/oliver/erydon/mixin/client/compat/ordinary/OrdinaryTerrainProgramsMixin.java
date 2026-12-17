package com.oliver.erydon.mixin.client.compat.ordinary;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainRoute;
import com.oliver.erydon.client.pom.ordinary.OrdinaryTerrainShaders;
import me.jellysquid.mods.sodium.client.gl.shader.GlProgram;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.irisshaders.iris.compat.sodium.impl.shader_overrides.IrisChunkProgramOverrides;
import net.irisshaders.iris.compat.sodium.impl.shader_overrides.IrisChunkShaderInterface;
import net.irisshaders.iris.compat.sodium.impl.shader_overrides.IrisTerrainPass;
import net.irisshaders.iris.pipeline.SodiumTerrainPipeline;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.EnumMap;
import java.util.Optional;

@Mixin(value = IrisChunkProgramOverrides.class, remap = false)
abstract class OrdinaryTerrainProgramsMixin {
    @Shadow @Final private EnumMap<IrisTerrainPass, GlProgram<IrisChunkShaderInterface>> programs;
    @Unique private GlProgram<IrisChunkShaderInterface> erydon$ordinary;
    @Unique private OrdinaryTerrainShaders.Candidate erydon$compiling;

    @Invoker("createShader")
    abstract GlProgram<IrisChunkShaderInterface> erydon$createProgram(IrisTerrainPass pass,
            SodiumTerrainPipeline pipeline, ChunkVertexType type);

    @WrapOperation(method = "createFragmentShader", at = @At(value = "INVOKE",
            target = "Lnet/irisshaders/iris/pipeline/SodiumTerrainPipeline;getTerrainSolidFragmentShaderSource()Ljava/util/Optional;"))
    private Optional<String> erydon$materialFragment(SodiumTerrainPipeline pipeline, Operation<Optional<String>> original) {
        Optional<String> source = original.call(pipeline);
        if (erydon$compiling != null && source.filter(erydon$compiling.original()::equals).isPresent()) {
            return Optional.of(erydon$compiling.alternative());
        }
        return source;
    }

    @Inject(method = "createShaders", at = @At("TAIL"))
    private void erydon$tryMaterialProgram(SodiumTerrainPipeline pipeline, ChunkVertexType type, CallbackInfo ci) {
        try {
            erydon$compiling = OrdinaryTerrainShaders.prepare(pipeline);
            if (erydon$compiling == null) return;
            erydon$ordinary = erydon$createProgram(IrisTerrainPass.GBUFFER_SOLID, pipeline, type);
            if (!OrdinaryTerrainRoute.install(pipeline, programs.get(IrisTerrainPass.GBUFFER_SOLID),
                    erydon$ordinary, erydon$compiling)) {
                OrdinaryTerrainRoute.delete(erydon$ordinary);
                erydon$ordinary = null;
            }
        } catch (RuntimeException refused) {
            OrdinaryTerrainRoute.delete(erydon$ordinary);
            erydon$ordinary = null;
            OrdinaryTerrainRoute.fallback(refused.toString());
        } finally {
            erydon$compiling = null;
        }
    }

    @Inject(method = "deleteShaders", at = @At("HEAD"))
    private void erydon$deleteMaterialProgram(CallbackInfo ci) {
        OrdinaryTerrainRoute.delete(erydon$ordinary);
        erydon$ordinary = null;
    }
}
