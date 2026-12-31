package com.oliver.erydon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.client.model.MultipartLoadCache;
import net.minecraft.client.render.model.ModelLoader;
import net.minecraft.client.render.model.UnbakedModel;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;

@Mixin(ModelLoader.class)
public abstract class MultipartModelLoadMixin {
    @WrapMethod(method = "loadModel", require = 0)
    private void erydon$loadBlockModels(Identifier id, Operation<Void> original) {
        MultipartLoadCache.load(id, original);
    }

    @WrapOperation(method = "putModel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/model/UnbakedModel;getModelDependencies()Ljava/util/Collection;"),
            require = 0)
    private Collection<Identifier> erydon$queueDependencies(UnbakedModel model, Operation<Collection<Identifier>> original) {
        return MultipartLoadCache.dependencies(model, original);
    }
}
