package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.Sprite;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class SynapheiaService {
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final boolean SPRITE_HANDLES_ENABLED =
            Boolean.parseBoolean(System.getProperty("erydon.perf.sprite_handles", "true"));
    private static final Map<SpriteKey, List<Sprite>> SPRITES = new ConcurrentHashMap<>();
    private static volatile Snapshot current = Snapshot.empty();

    private SynapheiaService() {
    }

    static Snapshot publish(SynapheiaManifest.Prepared prepared) {
        long generation = NEXT_GENERATION.incrementAndGet();
        Map<Identifier, LinkedHashSet<SynapheiaManifest.Rule>> mutable = new LinkedHashMap<>();
        for (SynapheiaManifest.Rule rule : prepared.rules()) {
            for (Identifier block : rule.blocks()) {
                // Older Collection packs include Modern lights in the unfiltered stone repeat.
                // Let the sprite-specific shade rule handle them without recolouring the bracket.
                if (block.getPath().endsWith("_diaphanes_light_modern") && rule.matchTiles().isEmpty()
                        && rule.method() == SynapheiaManifest.Method.REPEAT
                        && rule.resourceId().getPath().endsWith("_diaphanes_base.properties")) continue;
                mutable.computeIfAbsent(block, ignored -> new LinkedHashSet<>()).add(rule);
                Identifier canonical = new Identifier(block.getNamespace(),
                        ErydonIdMigration.canonicalPath(block.getPath()));
                if (!canonical.equals(block)) {
                    mutable.computeIfAbsent(canonical, ignored -> new LinkedHashSet<>()).add(rule);
                }
            }
        }
        Map<Identifier, List<SynapheiaManifest.Rule>> byBlock = new LinkedHashMap<>();
        mutable.forEach((block, rules) -> byBlock.put(block, List.copyOf(rules)));
        Map<Identifier, SynapheiaBlockPlan> plansByBlock = new LinkedHashMap<>();
        Map<IdentityRuleList, SynapheiaBlockPlan.CompiledRules> compiledRuleSets =
                new LinkedHashMap<>();
        byBlock.forEach((block, rules) -> {
            IdentityRuleList key = new IdentityRuleList(rules);
            SynapheiaBlockPlan.CompiledRules compiled = compiledRuleSets.computeIfAbsent(
                    key, ignored -> SynapheiaBlockPlan.compileRules(rules));
            plansByBlock.put(block, SynapheiaBlockPlan.create(block, compiled));
        });

        ReloadSpriteHandles<SynapheiaManifest.Rule, List<Sprite>> spriteHandles = null;
        if (SPRITE_HANDLES_ENABLED) {
            var builder = new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule, List<Sprite>>();
            for (SynapheiaManifest.Rule rule : prepared.rules()) {
                List<Identifier> tiles = rule.tiles();
                builder.bind(rule, tiles, () -> resolveSprites(tiles, rule.resourceId()));
            }
            spriteHandles = builder.build();
        }
        Snapshot published = new Snapshot(generation, Map.copyOf(byBlock), Map.copyOf(plansByBlock),
                prepared.repeatRuleCount(), prepared.overlayRuleCount(), prepared.sourcePacks(), spriteHandles,
                verticalLayerOverlayConnections(byBlock));
        SPRITES.clear();
        SynapheiaRepeatBakedModel.clearCaches();
        current = published;

        if (SynapheiaMetrics.enabled()) {
            SynapheiaMetrics.event("resource_reload_phase", SynapheiaMode.SYNAPHEIA, generation, fields(
                    "phase", "ctm_rule_publish", "state", "end", "status", "PASS",
                    "duration_ns", prepared.durationNanos(), "rule_count", prepared.rules().size(),
                    "repeat_rule_count", prepared.repeatRuleCount(),
                    "overlay_rule_count", prepared.overlayRuleCount(),
                    "block_count", byBlock.size(),
                    "compiled_plan_layout_count", compiledRuleSets.size(),
                    "source_packs", prepared.sourcePacks()
            ));
        }
        Erydon.LOGGER.info("[{}] Synapheia loaded {} repeat and {} connected-overlay rules for {} blocks using {} shared plan layouts (generation {}).",
                Erydon.MOD_ID, prepared.repeatRuleCount(), prepared.overlayRuleCount(),
                byBlock.size(), compiledRuleSets.size(), generation);
        return published;
    }

    static Snapshot current() {
        return current;
    }

    static Map<SynapheiaManifest.Rule, Set<Identifier>> verticalLayerOverlayConnections(
            Map<Identifier, List<SynapheiaManifest.Rule>> rulesByBlock) {
        // Matching and connection membership are separate. Old packs can replace old rules,
        // so look up the current matching original and keep each layer rule scoped to its own blocks.
        Map<SynapheiaManifest.Rule, Set<Identifier>> peers = new IdentityHashMap<>();
        rulesByBlock.forEach((block, layerRules) -> {
            String path = block.getPath();
            if (!Erydon.MOD_ID.equals(block.getNamespace()) || !ErydonSlopeModelClassifier.isVerticalLayerPath(path)) return;
            Identifier original = new Identifier(block.getNamespace(), path.replace("_slope_vertical_layer", "_slope_vertical"));
            List<SynapheiaManifest.Rule> originalRules = rulesByBlock.getOrDefault(original, List.of());
            for (SynapheiaManifest.Rule layer : layerRules) {
                if (layer.method() != SynapheiaManifest.Method.OVERLAY_CTM
                        || layer.overlayConnection() != SynapheiaManifest.OverlayConnection.RULE) continue;
                for (SynapheiaManifest.Rule old : originalRules) {
                    if (old == layer || !sameOverlayLayout(old, layer)) continue;
                    peers.computeIfAbsent(layer, ignored -> new LinkedHashSet<>()).addAll(old.blocks());
                    peers.computeIfAbsent(old, ignored -> new LinkedHashSet<>()).add(block);
                }
            }
        });
        peers.replaceAll((rule, blocks) -> Set.copyOf(blocks));
        return Collections.unmodifiableMap(peers);
    }

    private static boolean sameOverlayLayout(SynapheiaManifest.Rule first, SynapheiaManifest.Rule second) {
        return first.method() == second.method() && first.overlayConnection() == second.overlayConnection()
                && first.overlayShape() == second.overlayShape() && first.overlayLayer() == second.overlayLayer()
                && first.innerSeams() == second.innerSeams() && first.priority() == second.priority()
                && first.faces().equals(second.faces()) && first.matchTiles().equals(second.matchTiles())
                && first.tiles().equals(second.tiles());
    }

    static List<Sprite> sprites(Snapshot snapshot, SynapheiaManifest.Rule rule) {
        if (snapshot.generation() != current.generation() || !snapshot.active()) {
            return null;
        }
        if (SPRITE_HANDLES_ENABLED) {
            return snapshot.spriteHandles().get(rule);
        }
        SpriteKey key = new SpriteKey(snapshot.generation(), rule.tiles());
        return SPRITES.computeIfAbsent(key, ignored -> resolveSprites(key.tiles(), rule.resourceId()));
    }

    private static List<Sprite> resolveSprites(List<Identifier> tiles, Identifier ruleId) {
        var atlas = MinecraftClient.getInstance().getSpriteAtlas(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE);
        List<Sprite> result = tiles.stream().map(atlas).toList();
        for (int index = 0; index < result.size(); index++) {
            Identifier actual = result.get(index).getContents().getId();
            if (!tiles.get(index).equals(actual)) {
                throw new IllegalStateException("Synapheia sprite " + tiles.get(index)
                        + " is missing from the block atlas for rule " + ruleId + ".");
            }
        }
        return result;
    }

    private static Map<String, Object> fields(Object... entries) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            fields.put((String) entries[index], entries[index + 1]);
        }
        return fields;
    }

    private static final class IdentityRuleList {
        private final List<SynapheiaManifest.Rule> rules;
        private final int hash;

        private IdentityRuleList(List<SynapheiaManifest.Rule> rules) {
            this.rules = rules;
            int computed = 1;
            for (SynapheiaManifest.Rule rule : rules) {
                computed = 31 * computed + System.identityHashCode(rule);
            }
            this.hash = computed;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof IdentityRuleList that)
                    || rules.size() != that.rules.size()) {
                return false;
            }
            for (int index = 0; index < rules.size(); index++) {
                if (rules.get(index) != that.rules.get(index)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    record Snapshot(long generation,
                    Map<Identifier, List<SynapheiaManifest.Rule>> rulesByBlock,
                    Map<Identifier, SynapheiaBlockPlan> plansByBlock,
                    int repeatRuleCount,
                    int overlayRuleCount,
                    String sourcePacks,
                    ReloadSpriteHandles<SynapheiaManifest.Rule, List<Sprite>> spriteHandles,
                    Map<SynapheiaManifest.Rule, Set<Identifier>> overlayConnections) {
        Snapshot(long generation, Map<Identifier, List<SynapheiaManifest.Rule>> rulesByBlock,
                 Map<Identifier, SynapheiaBlockPlan> plansByBlock, int repeatRuleCount, int overlayRuleCount,
                 String sourcePacks, ReloadSpriteHandles<SynapheiaManifest.Rule, List<Sprite>> spriteHandles) {
            this(generation, rulesByBlock, plansByBlock, repeatRuleCount, overlayRuleCount, sourcePacks, spriteHandles, Map.of());
        }

        static Snapshot empty() {
            return new Snapshot(0L, Map.of(), Map.of(), 0, 0, "<initial>", null);
        }

        boolean alsoConnectsOverlay(SynapheiaManifest.Rule rule, Identifier block) {
            return overlayConnections.getOrDefault(rule, Set.of()).contains(block);
        }

        boolean active() {
            return !plansByBlock.isEmpty();
        }

        List<SynapheiaManifest.Rule> rulesFor(Identifier blockId) {
            return rulesByBlock.getOrDefault(blockId, List.of());
        }

        SynapheiaBlockPlan planFor(Identifier blockId) {
            return plansByBlock.get(blockId);
        }

        SynapheiaManifest.Rule repeatRuleFor(Identifier blockId,
                                               Direction face,
                                               Identifier sourceSprite) {
            List<SynapheiaManifest.Rule> rules = rulesFor(blockId);
            for (SynapheiaManifest.Rule rule : rules) {
                if (rule.method() == SynapheiaManifest.Method.REPEAT
                        && rule.tiles().contains(sourceSprite)) {
                    return null;
                }
            }
            for (SynapheiaManifest.Rule rule : rules) {
                if (rule.method() == SynapheiaManifest.Method.REPEAT
                        && rule.matches(face, sourceSprite)) {
                    return rule;
                }
            }
            return null;
        }

        /**
         * Selects a repeat rule for geometry whose authored UVs can leave the source
         * sprite before Synapheia captures the baked quad. Such geometry is projected
         * from its positions, so an apparent CTM-tile source sprite may be atlas bleed
         * rather than evidence that another renderer already transformed the face.
         */
        SynapheiaManifest.Rule repeatRuleForProjectedGeometry(Identifier blockId,
                                                               Direction face) {
            for (SynapheiaManifest.Rule rule : rulesFor(blockId)) {
                if (rule.method() == SynapheiaManifest.Method.REPEAT
                        && rule.matchTiles().isEmpty()
                        && rule.matches(face, null)) {
                    return rule;
                }
            }
            return null;
        }

        List<SynapheiaManifest.Rule> overlayRulesFor(Identifier blockId,
                                                      Direction face,
                                                      Identifier sourceSprite) {
            List<SynapheiaManifest.Rule> result = new ArrayList<>();
            for (SynapheiaManifest.Rule rule : rulesFor(blockId)) {
                if (rule.method() == SynapheiaManifest.Method.OVERLAY_CTM
                        && rule.matches(face, sourceSprite)) {
                    result.add(rule);
                }
            }
            return List.copyOf(result);
        }
    }

    record SpriteKey(long generation, List<Identifier> tiles) {
        SpriteKey {
            tiles = SynapheiaTileSequencePool.stableCacheKey(tiles);
        }
    }
}
