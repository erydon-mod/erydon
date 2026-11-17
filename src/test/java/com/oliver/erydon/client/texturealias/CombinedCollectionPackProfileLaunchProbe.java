package com.oliver.erydon.client.texturealias;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;

/** Opt-in three-mod source-output probe; stops before mod initialization, graphics or worlds. */
public final class CombinedCollectionPackProfileLaunchProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            CombinedCollectionPackProfileLaunchChecks.run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
