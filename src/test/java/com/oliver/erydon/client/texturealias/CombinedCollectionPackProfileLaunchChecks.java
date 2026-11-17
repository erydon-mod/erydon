package com.oliver.erydon.client.texturealias;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourcePackCompatibility;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourcePackSource;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.featuretoggle.FeatureSet;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Real simultaneous mixins, with reflection so ordinary ERYDON compilation needs no companion code. */
public final class CombinedCollectionPackProfileLaunchChecks {
    private static final List<String> PACKAGES = List.of("com.oliver.erydon", "com.oliver.erydonthemelios", "com.oliver.daedalon");
    private static final String VALID = "{\"schema\":1,\"family_asset_generation\":2,"
            + "\"family_compatibility_generation\":2,\"release\":\"1.6.1\",\"resolution\":64}";

    public static void run() throws Exception {
        for (String mod : List.of("erydon", "themelios", "daedalon"))
            require(FabricLoader.getInstance().isModLoaded(mod), "Missing combined source-output mod " + mod);
        List<Method> accessors = new ArrayList<>();
        int leaders = 0;
        for (String name : PACKAGES) {
            Class<?> profileInterface = Class.forName(name + ".client.texturealias.CollectionPackProfile");
            require(profileInterface.isAssignableFrom(ResourcePackProfile.class), "Profile interface was not woven: " + name);
            accessors.add(profileInterface.getMethod("erydon$collectionStatus"));
            Class<?> coordinator = Class.forName(name + ".client.texturealias.FamilyTextureAliasCoordinator");
            boolean leader = (boolean) coordinator.getMethod("isLeader").invoke(null);
            require(leader == name.equals(PACKAGES.get(0)), "Unexpected family resolver leader " + name);
            if (leader) leaders++;
        }
        require(leaders == 1, "Combined source mods must elect exactly one asset gate");
        long descriptors = Arrays.stream(ResourcePackProfile.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("erydon$collectionStatus"))
                .map(Method::getReturnType).distinct().count();
        require(descriptors == 3, "Same-name family methods lost a distinct Report return descriptor");

        AtomicInteger opens = new AtomicInteger();
        AtomicReference<String> marker = new AtomicReference<>(VALID);
        List<TextureAliasTestSupport.FakePack> rawPacks = new ArrayList<>();
        String id = "file/ERYDON-Collection-64x-compat2-v1.6.1.zip";
        var profile = ResourcePackProfile.of(id, Text.literal(id), false, ignored -> {
            opens.incrementAndGet();
            var raw = new TextureAliasTestSupport.FakePack(id);
            raw.put(CollectionResourcePackCompatibility.COLLECTION_MARKER_ID, marker.get());
            raw.put(TextureAliasTestSupport.ALIAS, "diagnostics-must-not-read-textures");
            rawPacks.add(raw);
            return raw;
        }, new ResourcePackProfile.Metadata(Text.literal("Combined source fixture"), 15, FeatureSet.empty()),
                ResourceType.CLIENT_RESOURCES, ResourcePackProfile.InsertionPosition.TOP, false, ResourcePackSource.NONE);
        require(profile != null, "Combined profile fixture was not created");
        List<Object> first = reports(accessors, profile, "COMPATIBLE");
        require(new HashSet<>(first.stream().map(Object::getClass).toList()).size() == 3,
                "Report interface dispatch crossed companion namespaces");
        require(opens.get() == 3, "Each family must lazily inspect exactly one raw marker initially");
        assertCached(accessors, profile, first, opens, 3);

        marker.set(VALID.replace("\"family_compatibility_generation\":2", "\"family_compatibility_generation\":3"));
        reload(profile, true);
        require(opens.get() == 4, "Leader re-opened a second pack while applying its asset gate");
        List<Object> rejected = reports(accessors, profile, "WRONG_FAMILY_GENERATION");
        require(opens.get() == 6, "Nonleader reports were not invalidated and refreshed lazily after reload");
        for (int i = 0; i < 3; i++) require(first.get(i) != rejected.get(i), "Stale family cache survived rejection reload");
        require(profile.getCompatibility() == ResourcePackCompatibility.TOO_OLD, "Combined pack list accepted rejected assets");
        require(reasonCount(profile.getDescription(), "message.erydon_family.pack.reason.wrong_family_generation") == 1,
                "Only the elected leader may append the rejection description");
        assertCached(accessors, profile, rejected, opens, 6);

        marker.set(VALID);
        reload(profile, false);
        require(opens.get() == 7, "Restoring the marker performed an extra leader factory open");
        List<Object> restored = reports(accessors, profile, "COMPATIBLE");
        require(opens.get() == 9, "Restored nonleader caches did not refresh exactly once each");
        for (int i = 0; i < 3; i++) require(restored.get(i) != rejected.get(i), "Stale family rejection survived restored assets");
        require(profile.getCompatibility() == ResourcePackCompatibility.COMPATIBLE, "Restored pack list retained rejection");
        require(reasonCount(profile.getDescription(), "message.erydon_family.pack.reason.wrong_family_generation") == 0,
                "Restored description retained an obsolete rejection");
        assertCached(accessors, profile, restored, opens, 9);
        for (var raw : rawPacks) {
            require(raw.closeCount() == 1, "Combined marker inspection leaked or double-closed a pack");
            require(raw.supplierReads(TextureAliasTestSupport.ALIAS) == 0, "Combined UI diagnostics eagerly read a texture");
        }
        System.out.println("ERYDON_COMBINED_COLLECTION_PROFILES_OK mods=3 descriptors=3 leaders=1 transitions=2 lazyRawOpens=9 texturesRead=0");
    }

    private static List<Object> reports(List<Method> accessors, ResourcePackProfile profile, String expected) throws Exception {
        List<Object> result = new ArrayList<>();
        for (Method accessor : accessors) {
            Object report = accessor.invoke(profile);
            require(report.getClass() == accessor.getReturnType(), "Wrong Report implementation dispatched through " + accessor);
            Object reason = report.getClass().getMethod("reason").invoke(report);
            require(reason.toString().equals(expected), "Combined family report disagreed with active marker: " + reason);
            result.add(report);
        }
        return result;
    }

    private static void assertCached(List<Method> accessors, ResourcePackProfile profile,
                                      List<Object> previous, AtomicInteger opens, int expectedOpens) throws Exception {
        for (int repeat = 0; repeat < 3; repeat++) {
            for (int i = 0; i < accessors.size(); i++)
                require(accessors.get(i).invoke(profile) == previous.get(i), "Repeated queries replaced a family report");
            profile.getCompatibility();
            profile.getDescription();
        }
        require(opens.get() == expectedOpens, "Repeated status queries re-opened a raw pack");
    }

    private static void reload(ResourcePackProfile profile, boolean rejected) {
        try (ResourcePack loaded = profile.createResourcePack()) {
            require(loaded.getNamespaces(ResourceType.CLIENT_RESOURCES).isEmpty() == rejected,
                    "Leader asset gate disagreed with changed marker");
        }
    }

    private static int reasonCount(Text text, String key) {
        int result = text.getContent() instanceof TranslatableTextContent content && content.getKey().equals(key) ? 1 : 0;
        for (Text sibling : text.getSiblings()) result += reasonCount(sibling, key);
        return result;
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private CombinedCollectionPackProfileLaunchChecks() { }
}
