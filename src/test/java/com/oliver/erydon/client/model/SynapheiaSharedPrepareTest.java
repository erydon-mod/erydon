package com.oliver.erydon.client.model;

import com.oliver.erydon.client.pom.ErydonCuPomFamilyDiscovery;
import com.oliver.erydon.mixin.client.ActiveResourceManagerAccessor;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManager;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ReloadableResourceManagerImpl;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class SynapheiaSharedPrepareTest {
    @TempDir Path packs;

    @Test
    void sameReloadUsesWinningRulesWithoutOpeningThemAgain() throws IOException {
        var base = pack("native", "0-35");
        var overlay = pack("overrides", "36-71");
        try (var first = new CountingManager(List.of(base, overlay));
             var second = new CountingManager(List.of(base));
             var wrapper = new AtlasManager(first)) {
            var reference = ErydonCuPomFamilyDiscovery.discover(first);
            assertEquals(1, first.opens.get());
            var terrain = SynapheiaManifest.load(first, true);
            assertEquals("overrides", terrain.rules().get(0).sourcePack());
            assertTrue(terrain.rules().get(0).tiles().get(0).getPath().endsWith("/36"));
            assertEquals(reference, ErydonCuPomFamilyDiscovery.discover(wrapper));
            assertEquals(2, first.opens.get(), "Only the reference and terrain preparation should read a rule");

            wrapper.active = second;
            var changed = ErydonCuPomFamilyDiscovery.discover(second);
            assertNotEquals(reference, changed);
            SynapheiaManifest.load(second, true);
            assertEquals(changed, ErydonCuPomFamilyDiscovery.discover(wrapper));
            assertEquals(2, second.opens.get(), "A new generation gets its own family ordering");
        }
    }

    @Test
    void shaderOnlyFailureDoesNotPreventTerrainPreparation() throws IOException {
        String duplicates = String.join(" ", java.util.Collections.nCopies(36, "0"));
        try (var manager = new CountingManager(List.of(pack("invalid-shader-family", duplicates)))) {
            var original = assertThrows(IllegalArgumentException.class,
                    () -> ErydonCuPomFamilyDiscovery.discover(manager));
            assertEquals(1, SynapheiaManifest.load(manager, true).repeatRuleCount());
            var shared = assertThrows(IllegalArgumentException.class,
                    () -> ErydonCuPomFamilyDiscovery.discover(manager));
            assertEquals(original.getMessage(), shared.getMessage());
            assertEquals(2, manager.opens.get());
        }
    }

    private ResourcePack pack(String name, String tiles) throws IOException {
        Path root = packs.resolve(name);
        Path rule = root.resolve("assets/minecraft/optifine/ctm/stone/stone.properties");
        Files.createDirectories(rule.getParent());
        Files.writeString(rule, "matchBlocks=erydon:aganite_block\nmethod=repeat\nwidth=6\nheight=6\ntiles=" + tiles + "\n");
        return new DirectoryResourcePack(name, root, true);
    }

    private static final class CountingManager extends LifecycledResourceManagerImpl {
        final AtomicInteger opens = new AtomicInteger();

        CountingManager(List<ResourcePack> packs) {
            super(ResourceType.CLIENT_RESOURCES, packs);
        }

        @Override public Map<Identifier, Resource> findResources(String prefix, Predicate<Identifier> filter) {
            Map<Identifier, Resource> counted = new LinkedHashMap<>();
            super.findResources(prefix, filter).forEach((id, resource) ->
                    counted.put(id, new Resource(resource.getPack(), () -> {
                        opens.incrementAndGet();
                        return resource.getInputStream();
                    })));
            return counted;
        }
    }

    private static final class AtlasManager extends ReloadableResourceManagerImpl implements ActiveResourceManagerAccessor {
        LifecycledResourceManager active;

        AtlasManager(LifecycledResourceManager active) {
            super(ResourceType.CLIENT_RESOURCES);
            this.active = active;
        }

        @Override public LifecycledResourceManager erydon$activeManager() {
            return active;
        }
    }
}
