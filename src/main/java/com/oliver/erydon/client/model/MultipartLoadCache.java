package com.oliver.erydon.client.model;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.oliver.erydon.Erydon;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.MultipartUnbakedModel;
import net.minecraft.client.render.model.UnbakedModel;
import net.minecraft.client.render.model.json.AndMultipartModelSelector;
import net.minecraft.client.render.model.json.MultipartModelComponent;
import net.minecraft.client.render.model.json.MultipartModelSelector;
import net.minecraft.client.render.model.json.OrMultipartModelSelector;
import net.minecraft.client.render.model.json.SimpleMultipartModelSelector;
import net.minecraft.client.render.model.json.WeightedUnbakedModel;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.registry.Registries;
import net.minecraft.state.StateManager;
import net.minecraft.util.Identifier;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Predicate;

/** Reuse only while vanilla expands a single ERYDON block's multipart state definitions. */
public final class MultipartLoadCache {
    private static final ThreadLocal<MultipartLoadCache> CURRENT = new ThreadLocal<>();

    private final StateManager<Block, BlockState> manager;
    private final IdentityHashMap<MultipartModelComponent, Predicate<BlockState>> predicates = new IdentityHashMap<>();
    private final IdentityHashMap<UnbakedModel, Collection<Identifier>> dependencies = new IdentityHashMap<>();

    private MultipartLoadCache(StateManager<Block, BlockState> manager) {
        this.manager = manager;
    }

    public static void load(Identifier id, Operation<Void> original) {
        StateManager<Block, BlockState> manager = null;
        if (id instanceof ModelIdentifier model && Erydon.MOD_ID.equals(id.getNamespace())
                && !"inventory".equals(model.getVariant())) {
            Identifier blockId = new Identifier(id.getNamespace(), id.getPath());
            Block block = Registries.BLOCK.getOrEmpty(blockId).orElse(null);
            if (block != null) manager = block.getStateManager();
        }
        during(manager, id, original);
    }

    static void during(StateManager<Block, BlockState> manager, Identifier id, Operation<Void> original) {
        MultipartLoadCache outer = CURRENT.get();
        if (manager == null && outer == null) {
            original.call(id);
            return;
        }
        // Nested loads, including other mods' callbacks, must not inherit our cache.
        if (manager == null) CURRENT.remove();
        else CURRENT.set(new MultipartLoadCache(manager));
        try {
            original.call(id);
        } finally {
            if (outer == null) CURRENT.remove();
            else CURRENT.set(outer);
        }
    }

    public static Predicate<BlockState> predicate(MultipartModelComponent component, MultipartModelSelector selector,
                                                  StateManager<Block, BlockState> manager,
                                                  Operation<Predicate<BlockState>> original) {
        MultipartLoadCache cache = CURRENT.get();
        if (cache == null || cache.manager != manager || component.getClass() != MultipartModelComponent.class) {
            return original.call(manager);
        }
        Predicate<BlockState> known = cache.predicates.get(component);
        if (known != null) return known;
        Predicate<BlockState> predicate = original.call(manager);
        if (selector.getClass() == SimpleMultipartModelSelector.class
                || selector.getClass() == AndMultipartModelSelector.class
                || selector.getClass() == OrMultipartModelSelector.class) {
            cache.predicates.put(component, predicate);
        }
        return predicate;
    }

    /** Only called for ModelLoader.putModel's internal addAll. Other callers still get vanilla collections. */
    public static Collection<Identifier> dependencies(UnbakedModel model, Operation<Collection<Identifier>> original) {
        MultipartLoadCache cache = CURRENT.get();
        if (cache == null || model.getClass() != MultipartUnbakedModel.class) return original.call(model);
        Collection<Identifier> known = cache.dependencies.get(model);
        if (known != null) return known;
        for (MultipartModelComponent part : ((MultipartUnbakedModel) model).getComponents()) {
            if (part.getClass() != MultipartModelComponent.class || part.getModel().getClass() != WeightedUnbakedModel.class) {
                return original.call(model);
            }
        }
        Collection<Identifier> snapshot = List.copyOf(original.call(model));
        cache.dependencies.put(model, snapshot);
        return snapshot;
    }
}
