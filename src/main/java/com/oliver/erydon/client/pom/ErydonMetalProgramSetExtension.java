package com.oliver.erydon.client.pom;

/** Per-dimension atomic source compatibility decision, before any programs are constructed. */
public interface ErydonMetalProgramSetExtension {
    ComplementaryCutout erydon$cutout();
    boolean erydon$isMetalEligible();
    boolean erydon$hasGlazingHistory();
    boolean erydon$preserveTerrainSource();
    boolean erydon$isHighPolishEligible();
    boolean erydon$isStoneLightEligible();
}
