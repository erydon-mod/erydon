package com.oliver.erydon.block;

import com.oliver.erydon.ErydonConfig;

/** Keeps the authored Off/Low/Bright relationship under one configurable maximum. */
public final class CeilingCoverLighting {
    private CeilingCoverLighting() { }

    public static int luminance(int authoredLevel) {
        // At the default maximum of 15, Low remains 13 and Bright remains 15.
        // Rounded 13/15 scaling keeps Low proportional when the maximum changes.
        return authoredLevel == 0 ? 0 : (authoredLevel * ErydonConfig.cofferedCeilingLightLevel() + 7) / 15;
    }
}
