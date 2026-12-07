package com.oliver.erydon.block;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;

/** Exercises real common mixins without opening a client window or producing a mod JAR. */
public final class DynamicLightingLaunchProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            DynamicLightingLaunchChecks.run();
            StoneLightOcclusionLaunchChecks.run();
            PendantLightingLaunchChecks.run();
            LightItemInteractionLaunchChecks.run();
            com.oliver.erydon.ErydonConfigPersistenceLaunchChecks.run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
