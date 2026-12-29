package com.oliver.erydon.client.pom;

import com.oliver.erydon.client.model.SynapheiaRepeatSelection;
import com.oliver.erydon.client.model.SynapheiaRuleResources;
import com.oliver.erydon.mixin.client.ActiveResourceManagerAccessor;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;

/** Finds the distinct 6x6 repeat tile sets used by active ERYDON CTM rules. */
public final class ErydonCuPomFamilyDiscovery {
    // A reload creates a fresh inner manager, including when the same pack is reloaded.
    // Keep its compact result only as long as Minecraft owns that manager.
    private static final Map<ResourceManager, Prepared> BY_RELOAD =
            Collections.synchronizedMap(new WeakHashMap<>());

    record Family(String name, List<Identifier> phases, boolean tileLocal) {
        Family {
            phases = List.copyOf(phases);
        }

        Family(String name, List<Identifier> phases) {
            this(name, phases, false);
        }
    }

    public static List<Family> discover(ResourceManager manager) {
        ResourceManager generation = manager instanceof ActiveResourceManagerAccessor wrapper
                ? wrapper.erydon$activeManager() : manager;
        Prepared prepared = BY_RELOAD.get(generation);
        if (prepared != null) return prepared.families();
        return readActiveResources(manager);
    }

    static List<Family> readActiveResources(ResourceManager manager) {
        Accumulator accumulator = new Accumulator();
        for (var entry : SynapheiaRuleResources.find(manager)) {
            Identifier id = entry.getKey();
            byte[] bytes = SynapheiaRuleResources.read(id, entry.getValue());
            accumulator.accept(id, SynapheiaRuleResources.loadProperties(id, bytes));
        }
        return accumulator.finish().families();
    }

    static List<Family> discover(Map<Identifier, byte[]> rules) {
        Accumulator accumulator = new Accumulator();
        rules.forEach((id, bytes) -> {
            if (SynapheiaRuleResources.isRule(id)) accumulator.accept(id, SynapheiaRuleResources.loadProperties(id, bytes));
        });
        return accumulator.finish().families();
    }

    private record Prepared(List<Family> ordered, String error) {
        List<Family> families() {
            if (error != null) throw new IllegalArgumentException(error);
            return ordered;
        }
    }

    /** Consumes the winning properties in resource-ID order on the prepare worker. */
    public static final class Accumulator {
        private final Map<String, Family> uniqueFamilies = new TreeMap<>();
        private final Set<Set<Identifier>> tiledBanks = new LinkedHashSet<>();
        private String error;

        // Used only when shader preparation runs before the terrain manifest is available.
        private void accept(Identifier id, Properties properties) {
            if (error != null || !"repeat".equalsIgnoreCase(properties.getProperty("method", "").trim())
                    || SynapheiaRuleResources.parseBlocks(properties.getProperty("matchBlocks")).isEmpty()) return;
            try {
                if (parseInt(properties.getProperty("width"), "width", id) != 6
                        || parseInt(properties.getProperty("height"), "height", id) != 6) {
                    throw invalid(id, "repeat grid must be 6x6");
                }
                acceptRepeat(id, SynapheiaRuleResources.parseTextureIds(properties.getProperty("tiles"), id),
                        SynapheiaRepeatSelection.fromProperties(properties), properties.containsKey("synapheiaGrout"));
            } catch (RuntimeException e) {
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
        }

        /** Reuse terrain's resolved phases. Shader-specific failures stay local to this lookup. */
        public void acceptRepeat(Identifier id, List<Identifier> phases, SynapheiaRepeatSelection selection,
                                 boolean sharedGrout) {
            if (error != null) return;
            try {
                if (phases.size() != ErydonCuPomLookupLayout.PHASES_PER_FAMILY) {
                    throw invalid(id, "expected 36 repeat phases, found " + phases.size());
                }
                Set<Identifier> distinct = Set.copyOf(phases);
                if (distinct.size() != phases.size()) {
                    throw invalid(id, "repeat phases must use 36 distinct sprite identifiers");
                }
                // A grout variant reorders a stock bank. Its ordinary rule owns the atlas records.
                if (sharedGrout) {
                    tiledBanks.add(distinct);
                    return;
                }
                Family family = new Family(familyName(id, phases), phases,
                        selection == SynapheiaRepeatSelection.STAGGERED_RANDOM);
                String key = family.phases().stream().map(Identifier::toString)
                        .collect(java.util.stream.Collectors.joining("\n"));
                Family previous = uniqueFamilies.putIfAbsent(key, family);
                if (previous != null && previous.tileLocal() != family.tileLocal()) {
                    throw invalid(id, "the same sprites cannot use both grid and staggered POM");
                }
            } catch (RuntimeException e) {
                // A shader-only error disables its lookup; terrain CTM can still load.
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
        }

        public void publish(ResourceManager manager) {
            BY_RELOAD.put(manager, finish());
        }

        private Prepared finish() {
            if (error != null) return new Prepared(List.of(), error);
            if (uniqueFamilies.isEmpty()) {
                return new Prepared(List.of(), "No active 6x6 repeat CTM families target ERYDON blocks");
            }
            // Reserve the low records for shared-grout stock banks without reordering their phases.
            List<Family> ordered = new ArrayList<>(uniqueFamilies.size());
            List<Family> other = new ArrayList<>();
            for (Family family : uniqueFamilies.values()) {
                if (tiledBanks.contains(Set.copyOf(family.phases()))) ordered.add(family);
                else other.add(family);
            }
            ordered.addAll(other);
            return new Prepared(List.copyOf(ordered), null);
        }
    }

    private static int parseInt(String value, String label, Identifier resourceId) {
        if (value == null) {
            throw invalid(resourceId, "missing " + label);
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            throw invalid(resourceId, label + " must be an integer");
        }
    }

    private static String familyName(Identifier resourceId, List<Identifier> phases) {
        Identifier first = phases.get(0);
        String firstParent = parent(first.getPath());
        boolean commonParent = phases.stream().allMatch(id ->
                id.getNamespace().equals(first.getNamespace()) && parent(id.getPath()).equals(firstParent));
        return commonParent ? first.getNamespace() + ":" + firstParent : resourceId.toString();
    }

    private static String parent(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    private static IllegalArgumentException invalid(Identifier resourceId, String reason) {
        return new IllegalArgumentException("Invalid ERYDON CTM rule " + resourceId + ": " + reason);
    }

    private ErydonCuPomFamilyDiscovery() {
    }
}
