package com.oliver.erydon.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.CustomValue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Each standalone mod advertises the exact REI builds its tag hook supports. */
public final class ReiTagCompatibility {
    private static final String CAPABILITY = "erydon:rei_tag_loading";
    private static final List<String> PRIORITY = List.of("erydon", "themelios", "daedalon");

    private ReiTagCompatibility() {}

    public static boolean isOwner() {
        FabricLoader loader = FabricLoader.getInstance();
        String version = loader.getModContainer("roughlyenoughitems")
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null);
        return "erydon".equals(owner(version, id -> loader.getModContainer(id)
                .map(mod -> supportedVersions(mod.getMetadata().getCustomValue(CAPABILITY)))
                .orElse(List.of())));
    }

    static String owner(String version, Function<String, List<String>> versions) {
        if (version == null) return null;
        for (String id : PRIORITY) {
            if (versions.apply(id).contains(version)) return id;
        }
        return null;
    }

    private static List<String> supportedVersions(CustomValue value) {
        if (value == null || value.getType() != CustomValue.CvType.ARRAY) return List.of();
        List<String> versions = new ArrayList<>();
        for (CustomValue entry : value.getAsArray()) {
            if (entry.getType() == CustomValue.CvType.STRING) versions.add(entry.getAsString());
        }
        return versions;
    }
}
