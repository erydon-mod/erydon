package com.oliver.erydon.client.model;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.MultipartUnbakedModel;
import net.minecraft.client.render.model.json.AndMultipartModelSelector;
import net.minecraft.client.render.model.json.ModelVariant;
import net.minecraft.client.render.model.json.MultipartModelComponent;
import net.minecraft.client.render.model.json.MultipartModelSelector;
import net.minecraft.client.render.model.json.OrMultipartModelSelector;
import net.minecraft.client.render.model.json.SimpleMultipartModelSelector;
import net.minecraft.client.render.model.json.WeightedUnbakedModel;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.AffineTransformation;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Run in a separate named Minecraft JVM so bootstrapping cannot affect ordinary unit tests. */
public final class MultipartLoadCacheLaunchProbe {
    public static void main(String[] args) {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var manager = Blocks.COBBLESTONE_WALL.getStateManager();
        var other = Blocks.BRICK_WALL.getStateManager();
        var id = new ModelIdentifier("erydon", "test_wall", "");
        var inventory = new ModelIdentifier("erydon", "test_wall", "inventory");
        var foreign = new ModelIdentifier("other", "test_wall", "");
        var resource = new Identifier("erydon", "block/test_wall");
        var model = new WeightedUnbakedModel(List.of(new ModelVariant(resource, AffineTransformation.identity(), false, 1)));
        var selector = new AndMultipartModelSelector(List.of(new SimpleMultipartModelSelector("waterlogged", "false"),
                new OrMultipartModelSelector(List.of(new SimpleMultipartModelSelector("east", "low|tall"),
                        new SimpleMultipartModelSelector("west", "low")))));
        var part = new MultipartModelComponent(selector, model);
        var equalPart = new MultipartModelComponent(selector, model);
        var multipart = new MultipartUnbakedModel(manager, List.of(part, equalPart));
        var equalModel = new MultipartUnbakedModel(manager, List.of(part, equalPart));
        var predicates = new AtomicInteger();
        var lookups = new AtomicInteger();
        Operation<Predicate<BlockState>> predicate = ignored -> {
            predicates.incrementAndGet();
            return part.getPredicate(manager);
        };
        Operation<Collection<Identifier>> dependencies = ignored -> {
            lookups.incrementAndGet();
            return multipart.getModelDependencies();
        };
        Operation<Void> exercise = ignored -> {
            for (BlockState state : manager.getStates()) {
                var cached = MultipartLoadCache.predicate(part, selector, manager, predicate);
                assertEquals(part.getPredicate(manager).test(state), cached.test(state));
                assertEquals(model.getModelDependencies(),
                        new HashSet<>(MultipartLoadCache.dependencies(multipart, dependencies)));
            }
            return null;
        };
        MultipartLoadCache.during(manager, id, ignored -> {
            exercise.call(id);
            assertEquals(1, predicates.get());
            assertEquals(1, lookups.get());

            MultipartLoadCache.predicate(equalPart, selector, manager, predicate);
            MultipartLoadCache.dependencies(equalModel, dependencies);
            assertEquals(2, predicates.get(), "Equal components must remain independent");
            assertEquals(2, lookups.get(), "Equal models must remain independent");

            for (int i = 0; i < 2; i++) {
                MultipartLoadCache.predicate(part, selector, other, predicate);
                MultipartLoadCache.dependencies(model, dependencies);
            }
            assertEquals(4, predicates.get());
            assertEquals(4, lookups.get());

            for (Identifier nested : List.of(foreign, inventory, resource)) {
                MultipartLoadCache.load(nested, inner -> {
                    MultipartLoadCache.predicate(part, selector, manager, predicate);
                    MultipartLoadCache.dependencies(multipart, dependencies);
                    return null;
                });
            }
            CompletableFuture.runAsync(() -> {
                MultipartLoadCache.predicate(part, selector, manager, predicate);
                MultipartLoadCache.dependencies(multipart, dependencies);
            }).join();
            assertEquals(8, predicates.get());
            assertEquals(8, lookups.get());

            assertThrows(IllegalArgumentException.class, () -> MultipartLoadCache.during(manager, id, inner -> {
                throw new IllegalArgumentException("Nested load failure");
            }));
            exercise.call(id);
            assertEquals(8, predicates.get(), "Restore the outer load after an exception");
            assertEquals(8, lookups.get());
            return null;
        });
        MultipartLoadCache.during(manager, id, exercise);
        assertEquals(9, predicates.get(), "Reload must recompute predicates");
        assertEquals(9, lookups.get(), "Reload must rebuild dependencies");

        MultipartModelSelector custom = factory -> state -> true;
        var customPart = new MultipartModelComponent(custom, model);
        var foreignModel = new MultipartUnbakedModel(manager, List.of(part)) {};
        assertThrows(IllegalStateException.class, () -> MultipartLoadCache.during(manager, id, ignored -> {
            for (int i = 0; i < 2; i++) {
                MultipartLoadCache.predicate(customPart, custom, manager, predicate);
                MultipartLoadCache.dependencies(foreignModel, dependencies);
            }
            throw new IllegalStateException("Top-level load failure");
        }));
        assertEquals(11, predicates.get());
        assertEquals(11, lookups.get());
        for (int i = 0; i < 2; i++) {
            MultipartLoadCache.predicate(part, selector, manager, predicate);
            MultipartLoadCache.dependencies(multipart, dependencies);
        }
        assertEquals(13, predicates.get());
        assertEquals(13, lookups.get());
        System.out.println("Passed all " + manager.getStates().size() + " states, nested loads, identity, reload and failure checks.");
    }
}
