package com.oliver.erydon.client;

import com.oliver.erydon.HighPolishSettings;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter;
import net.fabricmc.loader.api.FabricLoader;

/** On-demand UI diagnostics, plus a cheap shader-state guard for window mesh emission. */
public final class ErydonHighPolishStatus {
    public enum State { IRIS_ABSENT, SHADERS_OFF, IRIS_UNAVAILABLE, UNSUPPORTED_SHADER,
        LABPBR_DISABLED, LABPBR_UNAVAILABLE, MATERIAL_CONFLICT, SOURCE_REJECTED, SOURCE_PENDING, SOURCE_READY }
    public enum Preferences { UNSAVED, RESTART_PENDING, MATCHED }

    public record Snapshot(State state, String detail) { }

    public static Snapshot capture() {
        if (!IrisPresence.LOADED) return new Snapshot(State.IRIS_ABSENT, "");
        try {
            boolean shadersInUse = IrisAccess.shadersInUse();
            var diagnostics = HighPolishShaderAdapter.diagnostics();
            String mode = shadersInUse && diagnostics.profile() == HighPolishShaderAdapter.Profile.COMPLEMENTARY
                    ? IrisAccess.labPbrMode() : null;
            return classify(true, shadersInUse, diagnostics, mode);
        } catch (LinkageError | RuntimeException unavailableIrisApi) {
            return new Snapshot(State.IRIS_UNAVAILABLE, "");
        }
    }

    public static Snapshot classify(boolean irisLoaded, boolean shadersInUse,
                                    HighPolishShaderAdapter.Diagnostics diagnostics, String resourcePackMode) {
        if (!irisLoaded) return new Snapshot(State.IRIS_ABSENT, "");
        if (!shadersInUse) return new Snapshot(State.SHADERS_OFF, "");
        if (diagnostics.profile() != HighPolishShaderAdapter.Profile.COMPLEMENTARY)
            return new Snapshot(State.UNSUPPORTED_SHADER, "");
        if (resourcePackMode == null) return new Snapshot(State.LABPBR_UNAVAILABLE, "");
        if (!"3".equals(resourcePackMode.trim()))
            return new Snapshot(State.LABPBR_DISABLED, "RP_MODE=" + resourcePackMode.trim());
        if ("RESERVED_MATERIAL_ID_COLLISION".equals(diagnostics.failureReason()))
            return new Snapshot(State.MATERIAL_CONFLICT, "");
        if (diagnostics.failed()) return new Snapshot(State.SOURCE_REJECTED, diagnostics.failureReason());
        boolean ready = diagnostics.materialIdsAccepted() && diagnostics.terrainReady()
                && diagnostics.deferredReady() && diagnostics.waterReady();
        return new Snapshot(ready ? State.SOURCE_READY : State.SOURCE_PENDING, "");
    }

    public static Preferences preferences(HighPolishSettings draft, HighPolishSettings saved,
                                          HighPolishSettings startup) {
        if (!draft.equals(saved)) return Preferences.UNSAVED;
        return saved.equals(startup) ? Preferences.MATCHED : Preferences.RESTART_PENDING;
    }

    public static boolean supportedGlassShaderInUse() {
        if (!HighPolishShaderAdapter.ready() || !HighPolishShaderAdapter.labPbrEnabled() || !IrisPresence.LOADED) return false;
        try {
            return usesEnhancedTwoWay(true, IrisAccess.shadersInUse(), HighPolishShaderAdapter.ready());
        } catch (LinkageError | RuntimeException unavailableIrisApi) {
            return false;
        }
    }

    /** Model preferences are baked before the first shader load; do not bake its readiness into them. */
    public static boolean usesEnhancedTwoWay(boolean startupPreference, boolean shadersInUse, boolean sourceReady) {
        return startupPreference && shadersInUse && sourceReady;
    }

    private static final class IrisPresence {
        private static final boolean LOADED = FabricLoader.getInstance().isModLoaded("iris");
    }

    private static final class IrisAccess {
        private static boolean shadersInUse() {
            return net.irisshaders.iris.api.v0.IrisApi.getInstance().isShaderPackInUse();
        }

        /** Read the active in-memory option including its shader default, never queued/unsaved options. */
        private static String labPbrMode() {
            try {
                var pack = net.irisshaders.iris.Iris.getCurrentPack();
                if (pack.isEmpty()) return null;
                return com.oliver.erydon.client.pom.HighPolishShaderOptions.resourcePackMode(pack.get().getShaderPackOptions());
            } catch (LinkageError | RuntimeException unavailableOptionsApi) {
                return null;
            }
        }
    }

    private ErydonHighPolishStatus() { }
}
