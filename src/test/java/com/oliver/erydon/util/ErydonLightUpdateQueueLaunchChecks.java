package com.oliver.erydon.util;

import com.oliver.erydon.ErydonConfig;
import net.minecraft.block.BlockState;

import java.util.List;

/** Queue membership must use saved On/Low/Bright states, even when their current maximum is zero. */
public final class ErydonLightUpdateQueueLaunchChecks {
    private ErydonLightUpdateQueueLaunchChecks() { }

    public static void run(ErydonConfig.ServerSnapshot snapshot, List<List<BlockState>> enabled, List<BlockState> disabled) {
        var changes = List.of(snapshot.withModernLightLevel(different(snapshot.modernLightLevel())),
                snapshot.withWallLightLevel(different(snapshot.wallLightLevel())),
                snapshot.withPendantLightLevel(different(snapshot.pendantLightLevel())),
                snapshot.withBrazierLightLevel(different(snapshot.brazierLightLevel())),
                snapshot.withOilBurnerLightLevel(different(snapshot.oilBurnerLightLevel())),
                snapshot.withCofferedCeilingLightLevel(different(snapshot.cofferedCeilingLightLevel())));
        require(ErydonLightUpdateQueue.changedFamilyMask(snapshot, snapshot) == 0, "Unchanged config queued a refresh");
        int all = 0;
        for (int changed = 0; changed < changes.size(); changed++) {
            int mask = ErydonLightUpdateQueue.changedFamilyMask(snapshot, changes.get(changed));
            require(Integer.bitCount(mask) == 1 && (all & mask) == 0, "Changed light category did not have its own mask");
            all |= mask;
            for (int family = 0; family < enabled.size(); family++) {
                for (BlockState state : enabled.get(family)) {
                    require(ErydonLightUpdateQueue.isConfiguredLight(state, mask) == (family == changed),
                            "Staged refresh selected the wrong family: " + state);
                }
            }
        }
        for (var family : enabled) for (BlockState state : family) {
            require(ErydonLightUpdateQueue.isConfiguredLight(state, all), "Newly loaded chunk missed a configured source");
            require(ErydonLightUpdateQueue.isConfiguredLight(state), "Zero brightness lost the saved emitting mode");
        }
        for (BlockState state : disabled) {
            require(!ErydonLightUpdateQueue.isConfiguredLight(state, all), "Off/non-emitting component queued as a source");
            require(!ErydonLightUpdateQueue.isConfiguredLight(state), "Off/non-emitting component claimed an emitting mode");
        }
    }

    private static int different(int level) { return level == 0 ? 15 : 0; }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
