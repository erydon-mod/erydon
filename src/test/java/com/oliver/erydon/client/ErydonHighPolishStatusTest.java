package com.oliver.erydon.client;

import com.oliver.erydon.HighPolishSettings;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter.Diagnostics;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter.Profile;
import org.junit.jupiter.api.Test;

import static com.oliver.erydon.client.ErydonHighPolishStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class ErydonHighPolishStatusTest {
    private static final Diagnostics READY = new Diagnostics(Profile.COMPLEMENTARY,
            true, true, true, true, false, "NONE");

    @Test void dependencyAndShaderReasonsTakePrecedenceOverStaleReadyState() {
        assertEquals(State.IRIS_ABSENT, classify(false, true, READY, null).state());
        assertEquals(State.SHADERS_OFF, classify(true, false, READY, null).state());
        assertEquals(State.UNSUPPORTED_SHADER, classify(true, true,
                new Diagnostics(Profile.BLISS, true, true, true, true, false, "NONE"), null).state());
        assertEquals(State.SOURCE_READY, classify(true, true, READY, "3").state());
    }

    @Test void diagnosticsDistinguishFirstLoadCollisionsAndSourceRejection() {
        assertEquals(State.SOURCE_PENDING, classify(true, true,
                new Diagnostics(Profile.COMPLEMENTARY, false, false, false, false, false, "NONE"), "3").state());
        assertEquals(State.MATERIAL_CONFLICT, classify(true, true,
                new Diagnostics(Profile.COMPLEMENTARY, false, false, false, false,
                        false, "RESERVED_MATERIAL_ID_COLLISION"), "3").state());
        var rejected = classify(true, true, new Diagnostics(Profile.COMPLEMENTARY,
                true, false, false, false, true, "/world0 gbuffers_water: UNSUPPORTED_SOURCE"), "3");
        assertEquals(State.SOURCE_REJECTED, rejected.state());
        assertTrue(rejected.detail().contains("gbuffers_water"));
    }

    @Test void rawSourceReadinessCannotHideDisabledOrUnreadableLabPbrOptions() {
        for (String mode : new String[]{"0", "1", "2", " 0 "}) {
            var disabled = classify(true, true, READY, mode);
            assertEquals(State.LABPBR_DISABLED, disabled.state());
            assertEquals("RP_MODE=" + mode.trim(), disabled.detail());
        }
        assertEquals(State.LABPBR_UNAVAILABLE, classify(true, true, READY, null).state());
        assertEquals(State.SOURCE_READY, classify(true, true, READY, " 3 ").state());
    }

    @Test void restartNoticeComparesEveryPreferenceAndUnsavedDraftHasPriority() {
        var startup = HighPolishSettings.defaults().withEnabled(true);
        var changedPattern = startup.withStone("aganite", new HighPolishSettings.Stone(
                HighPolishSettings.Level.MIRROR, HighPolishSettings.Choice.HONED,
                HighPolishSettings.Choice.INHERIT, HighPolishSettings.Choice.INHERIT));
        assertEquals(Preferences.MATCHED, preferences(startup, startup, startup));
        assertEquals(Preferences.RESTART_PENDING, preferences(changedPattern, changedPattern, startup));
        assertEquals(Preferences.UNSAVED, preferences(startup, changedPattern, startup));
    }

    @Test void firstShaderLoadAndShaderSwitchesDoNotFreezeTheBakedWindowPreference() {
        boolean startupPreference = true;
        assertFalse(usesEnhancedTwoWay(startupPreference, false, false));
        assertFalse(usesEnhancedTwoWay(startupPreference, true, false));
        assertTrue(usesEnhancedTwoWay(startupPreference, true, true));
        assertFalse(usesEnhancedTwoWay(startupPreference, false, true), "Shader off ignores stale readiness");
        assertFalse(usesEnhancedTwoWay(startupPreference, true, false), "Unsupported/rejected reload stays native");
        assertFalse(usesEnhancedTwoWay(false, true, true), "A saved-off startup preference stays off");
    }
}
