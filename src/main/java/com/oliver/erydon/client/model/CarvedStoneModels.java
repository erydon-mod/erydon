package com.oliver.erydon.client.model;

import com.google.common.base.Suppliers;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.AlcoveBlock;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.UnbakedModel;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/** Per-reload geometry for the stepped stone and shell designs. Children bind a
 * stone sprite to an immutable component instead of duplicating its vertices. */
final class CarvedStoneModels {
    static final List<String> ALCOVE_PARTS = alcoveParts();
    static final List<String> FAMILIES = List.of("alcove_romanesque", "alcove_byzantine",
            "surround_romanesque", "cornice_romanesque");
    private final Map<String, Function<Identifier, UnbakedModel>> parts;
    private final Set<String> overrides;

    private CarvedStoneModels(Map<String, Function<Identifier, UnbakedModel>> parts, Set<String> overrides) {
        this.parts = Map.copyOf(parts);
        this.overrides = Set.copyOf(overrides);
    }

    private static List<String> alcoveParts() {
        List<String> suffixes = new ArrayList<>();
        suffixes.add("icon");
        for (var part : AlcoveBlock.AlcovePart.values()) for (var span : AlcoveBlock.AlcoveSpan.values()) {
            suffixes.add(part.asString() + "_" + span.asString());
        }
        return List.copyOf(suffixes);
    }

    static List<String> suffixes(String family) {
        return switch (family) {
            case "alcove_romanesque", "alcove_byzantine" -> ALCOVE_PARTS;
            case "surround_romanesque" -> List.of(SurroundBakedModel.modelSuffixes("aganite_" + family));
            case "cornice_romanesque" -> List.of(CorniceBakedModel.modelSuffixes("aganite_" + family));
            default -> throw new IllegalArgumentException(family);
        };
    }

    interface Factory {
        Function<Identifier, UnbakedModel> prepare(String key, Identifier source, JsonElement json);
    }

    static CarvedStoneModels load(ResourceManager resources, Factory factory) {
        Map<String, Function<Identifier, UnbakedModel>> parts = new HashMap<>();
        Set<String> overrides = new HashSet<>();
        for (String family : FAMILIES) {
            String root = "models/block/" + family.replace('_','/');
            // An explicit resource-pack model always wins over a virtual child.
            for (Identifier resource : resources.findResources(root, id -> Erydon.MOD_ID.equals(id.getNamespace())
                    && id.getPath().endsWith(".json")).keySet()) {
                overrides.add(resource.getPath().substring("models/".length(), resource.getPath().length() - 5));
            }
            for (String suffix : suffixes(family)) {
                String key = family + "/" + suffix;
                Identifier id = source(key);
                var resource = resources.getResource(id);
                if (resource.isEmpty()) continue;
                try (var reader = resource.get().getReader()) {
                    parts.put(key, factory.prepare(key, id, JsonParser.parseReader(reader)));
                } catch (IOException | RuntimeException failure) {
                    Erydon.LOGGER.warn("Cannot load stone component {}", id, failure);
                }
            }
        }
        return new CarvedStoneModels(parts, overrides);
    }

    static Identifier source(String key) {
        return new Identifier(Erydon.MOD_ID, "meshes/carved_stone/" + key + ".json");
    }

    record Binding(String key, Identifier texture) { }

    static Binding binding(Identifier id) {
        String path = id.getPath();
        if (!Erydon.MOD_ID.equals(id.getNamespace()) || !path.startsWith("block/")
                || !(path.contains("/romanesque/") || path.contains("/byzantine/"))) return null;
        int end = path.lastIndexOf('/');
        String family = path.substring(6, end).replace('/', '_');
        if (!FAMILIES.contains(family)) return null;
        String marker = "_" + family + "_";
        int split = path.indexOf(marker, end + 1);
        if (split <= end + 1) return null;
        boolean aged = path.endsWith("_aged");
        int limit = path.length() - (aged ? 5 : 0);
        if (limit <= split + marker.length()) return null;
        String suffix = path.substring(split + marker.length(), limit);
        String texture = "block/" + path.substring(end + 1, split) + "_block" + (aged ? "_aged" : "");
        return new Binding(family + "/" + suffix, new Identifier(Erydon.MOD_ID, texture));
    }

    UnbakedModel resolve(Identifier id) {
        Binding binding = binding(id);
        if (binding == null || overrides.contains(id.getPath())) return null;
        var part = parts.get(binding.key());
        return part == null ? null : part.apply(binding.texture());
    }

    // Clients without a Fabric renderer must not eagerly bake every carved
    // panel for every finish. Only materialise the requested vanilla children.
    record Deferred(Sprite particle, Supplier<BakedModel> model) implements BakedModel {
        Deferred {
            model = Suppliers.memoize(model::get);
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
            return model.get().getQuads(state, face, random);
        }

        @Override public boolean useAmbientOcclusion() { return true; }
        @Override public boolean hasDepth() { return true; }
        @Override public boolean isSideLit() { return true; }
        @Override public boolean isBuiltin() { return false; }
        @Override public Sprite getParticleSprite() { return particle; }
        @Override public ModelTransformation getTransformation() { return ModelTransformation.NONE; }
        @Override public ModelOverrideList getOverrides() { return ModelOverrideList.EMPTY; }
    }

    static boolean emitIcon(ItemStack stack, RenderContext context, String suffix) {
        Identifier id = Registries.ITEM.getId(stack.getItem());
        if (!Erydon.MOD_ID.equals(id.getNamespace()) || !id.getPath().endsWith(suffix)) return false;
        Identifier icon = suffix.equals("_cornice_romanesque")
                ? CorniceBakedModel.modelId(id.getPath(), "icon") : SurroundBakedModel.modelId(id.getPath(), "icon");
        SharedGeometryChildModel.emit(context, MinecraftClient.getInstance().getBakedModelManager().getModel(icon));
        return true;
    }
}
