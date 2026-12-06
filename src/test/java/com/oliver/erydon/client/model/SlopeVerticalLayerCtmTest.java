package com.oliver.erydon.client.model;

import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SlopeVerticalLayerCtmTest {
    @Test
    void equivalentLayerRuleJoinsItsExistingFinishWithoutChangingRuleMatching() {
        var layer = id("aganite_trim_bronze_slope_vertical_layer");
        var slope = id("aganite_trim_bronze_slope_vertical");
        var legacyCube = id("aganite_block_bronzetrim");
        var cube = id("aganite_trim_bronze_block");
        var other = id("aganite_trim_silver_block");
        var overlay = id("bronze_overlay");
        var original = rule("original", Set.of(slope, legacyCube), overlay, legacyCube);
        var dedicated = rule("dedicated", Set.of(layer), overlay, legacyCube);
        var differentLayout = rule("different", Set.of(slope, other), id("different_overlay"), legacyCube);
        var byBlock = Map.of(layer, List.of(dedicated), slope, List.of(original, differentLayout),
                legacyCube, List.of(original), cube, List.of(original), other, List.of(differentLayout));

        var peers = SynapheiaService.verticalLayerOverlayConnections(byBlock);
        assertEquals(Set.of(slope, legacyCube, cube), peers.get(dedicated));
        assertEquals(Set.of(layer), peers.get(original));
        assertFalse(peers.containsKey(differentLayout));
        assertEquals(Set.of(layer), dedicated.blocks());
        assertEquals(Set.of(slope, legacyCube, cube), original.blocks());

        var snapshot = new SynapheiaService.Snapshot(1, byBlock, Map.of(), 0, 3, "fixture", null, peers);
        assertTrue(snapshot.alsoConnectsOverlay(dedicated, cube));
        assertTrue(snapshot.alsoConnectsOverlay(dedicated, legacyCube));
        assertTrue(snapshot.alsoConnectsOverlay(original, layer));
        assertFalse(snapshot.alsoConnectsOverlay(dedicated, other));
    }

    private static SynapheiaManifest.Rule rule(String name, Set<Identifier> blocks, Identifier tile, Identifier sprite) {
        return new SynapheiaManifest.Rule(id(name), "fixture", SynapheiaManifest.Method.OVERLAY_CTM,
                List.of(tile), EnumSet.allOf(Direction.class), blocks, Set.of(sprite),
                SynapheiaManifest.OverlayShape.SOURCE, SynapheiaManifest.OverlayConnection.RULE, true, 20);
    }

    private static Identifier id(String path) {
        return new Identifier("erydon", path);
    }
}
