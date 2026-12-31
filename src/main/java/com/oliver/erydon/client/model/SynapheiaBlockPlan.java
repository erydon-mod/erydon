package com.oliver.erydon.client.model;

import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Immutable render-time rule plan compiled once for one covered block. */
final class SynapheiaBlockPlan {
    static final boolean PREPARE_PROJECTION = Boolean.getBoolean("erydon.perf.synapheia_projection");
    private final Identifier blockId;
    private final CompiledRules rules;
    private final SynapheiaProjection projection;

    private SynapheiaBlockPlan(Identifier blockId,
                               CompiledRules rules) {
        this.blockId = blockId;
        this.rules = rules;
        // CompiledRules is shared by unrelated shapes. Projection belongs to the block.
        this.projection = PREPARE_PROJECTION ? SynapheiaProjection.forBlock(blockId) : null;
    }

    static SynapheiaBlockPlan compile(Identifier blockId,
                                      List<SynapheiaManifest.Rule> orderedRules) {
        return create(blockId, compileRules(orderedRules));
    }

    static SynapheiaBlockPlan create(Identifier blockId, CompiledRules rules) {
        return new SynapheiaBlockPlan(blockId, rules);
    }

    static CompiledRules compileRules(List<SynapheiaManifest.Rule> orderedRules) {
        List<SynapheiaManifest.Rule> repeats = new ArrayList<>();
        List<SynapheiaManifest.Rule> overlays = new ArrayList<>();
        Set<Identifier> repeatOutputs = new LinkedHashSet<>();
        for (SynapheiaManifest.Rule rule : orderedRules) {
            if (rule.method() == SynapheiaManifest.Method.REPEAT) {
                repeats.add(rule);
                repeatOutputs.addAll(rule.tiles());
            } else if (rule.method() == SynapheiaManifest.Method.OVERLAY_CTM) {
                overlays.add(rule);
            }
        }
        return new CompiledRules(repeats, overlays, repeatOutputs);
    }

    Identifier blockId() {
        return blockId;
    }

    SynapheiaProjection projection() {
        return projection;
    }

    boolean hasRepeat() {
        return !rules.repeatRules.isEmpty();
    }

    SynapheiaManifest.Rule previewGroutRule() {
        return rules.previewGroutRule;
    }

    SynapheiaManifest.Rule groutRule(Direction face, Identifier sourceSprite) {
        if (rules.previewGroutRule == null) return null;
        for (SynapheiaManifest.Rule rule : rules.repeatRules) {
            if (rule.matches(face, sourceSprite)) return rule.grout() == null ? null : rule;
        }
        return null;
    }

    SynapheiaManifest.Rule staggeredRepeatRule(Direction face, Identifier sourceSprite) {
        if (!rules.hasStaggeredRepeat) {
            return null;
        }
        for (SynapheiaManifest.Rule rule : rules.repeatRules) {
            if (rule.matches(face, sourceSprite)) {
                return rule.repeatSelection() == SynapheiaRepeatSelection.STAGGERED_RANDOM ? rule : null;
            }
        }
        return null;
    }

    boolean isRepeatOutput(Identifier sprite) {
        return sprite != null && rules.repeatOutputTiles.contains(sprite);
    }

    boolean hasOverlay() {
        return !rules.overlayRules.isEmpty();
    }

    boolean hasSourceShapedOverlay() {
        return rules.sourceShapedOverlays;
    }

    boolean sharesRuleDataWith(SynapheiaBlockPlan other) {
        return other != null && rules == other.rules;
    }

    SynapheiaManifest.Rule repeatRule(Direction face, Identifier sourceSprite) {
        if (sourceSprite != null && rules.repeatOutputTiles.contains(sourceSprite)) {
            return null;
        }
        return authoredRepeatRule(face, sourceSprite);
    }

    SynapheiaManifest.Rule authoredRepeatRule(Direction face, Identifier sourceSprite) {
        if (rules.singleRepeatRule != null) {
            return rules.singleRepeatRule.matches(face, sourceSprite)
                    ? rules.singleRepeatRule : null;
        }
        for (SynapheiaManifest.Rule rule : rules.repeatRules) {
            if (rule.matches(face, sourceSprite)) {
                return rule;
            }
        }
        return null;
    }

    SynapheiaManifest.Rule repeatRuleForProjectedGeometry(Direction face) {
        for (SynapheiaManifest.Rule rule : rules.repeatRules) {
            if (rule.matchTiles().isEmpty() && rule.matches(face, null)) {
                return rule;
            }
        }
        return null;
    }

    List<SynapheiaManifest.Rule> overlayRules(Direction face, Identifier sourceSprite) {
        if (rules.overlayRules.isEmpty()) {
            return List.of();
        }
        if (rules.overlayRules.size() == 1) {
            SynapheiaManifest.Rule rule = rules.overlayRules.get(0);
            return rule.matches(face, sourceSprite) ? rules.overlayRules : List.of();
        }
        List<SynapheiaManifest.Rule> matches = null;
        for (SynapheiaManifest.Rule rule : rules.overlayRules) {
            if (rule.matches(face, sourceSprite)) {
                if (matches == null) {
                    matches = new ArrayList<>(2);
                }
                matches.add(rule);
            }
        }
        return matches == null ? List.of() : List.copyOf(matches);
    }

    static final class CompiledRules {
        private final List<SynapheiaManifest.Rule> repeatRules;
        private final boolean hasStaggeredRepeat;
        private final List<SynapheiaManifest.Rule> overlayRules;
        private final Set<Identifier> repeatOutputTiles;
        private final SynapheiaManifest.Rule singleRepeatRule;
        private final SynapheiaManifest.Rule previewGroutRule;
        private final boolean sourceShapedOverlays;

        private CompiledRules(List<SynapheiaManifest.Rule> repeatRules,
                              List<SynapheiaManifest.Rule> overlayRules,
                              Set<Identifier> repeatOutputTiles) {
            this.repeatRules = List.copyOf(repeatRules);
            this.hasStaggeredRepeat = repeatRules.stream().anyMatch(
                    rule -> rule.repeatSelection() == SynapheiaRepeatSelection.STAGGERED_RANDOM);
            this.overlayRules = List.copyOf(overlayRules);
            this.repeatOutputTiles = Set.copyOf(repeatOutputTiles);
            this.singleRepeatRule = repeatRules.size() == 1 ? repeatRules.get(0) : null;
            this.previewGroutRule = repeatRules.stream().filter(rule -> rule.grout() != null)
                    .findFirst().orElse(null);
            this.sourceShapedOverlays = overlayRules.stream().anyMatch(
                    rule -> rule.overlayShape() == SynapheiaManifest.OverlayShape.SOURCE);
        }
    }
}
