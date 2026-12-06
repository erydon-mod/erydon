package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.util.ModelIdentifier;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/** Offset placed wall and Modern lights through their existing baked child models. */
public final class WallLightModelLoadingPlugin implements ModelLoadingPlugin {
    @Override public void onInitializeModelLoader(Context pluginContext) {
        Map<BakedModel, BakedModel> wrapped = Collections.synchronizedMap(new IdentityHashMap<>());
        pluginContext.modifyModelAfterBake().register((model, context) -> {
            if (model == null || !(context.id() instanceof ModelIdentifier id)
                    || !Erydon.MOD_ID.equals(id.getNamespace()) || "inventory".equals(id.getVariant())) return model;
            String path = id.getPath();
            if (!path.endsWith("_light_wall") && !path.endsWith("_light_modern")) return model;
            return wrapped.computeIfAbsent(model, WallLightBakedModel::new);
        });
    }
}
