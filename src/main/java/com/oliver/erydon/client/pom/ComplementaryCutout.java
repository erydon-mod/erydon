package com.oliver.erydon.client.pom;

/** Optional terrain pass. Keep Iris's cutout name, alpha test and native discard. */
public record ComplementaryCutout(boolean present, boolean polish, boolean metal, boolean recess) {
    public static final ComplementaryCutout ABSENT = new ComplementaryCutout(false, false, false, false);
    public static final String PROGRAM = "gbuffers_terrain_cutout";
    static final String TERRAIN = "gbuffers_terrain";

    public static String adapterName(String program) {
        return PROGRAM.equals(program) ? TERRAIN : program;
    }

    /** Independent of the eight shared programs. Older packs use terrain for both passes. */
    public static ComplementaryCutout inspect(String vertex, String fragment, boolean pom, boolean preserveTerrain) {
        if (vertex == null && fragment == null) return ABSENT;
        if (vertex == null || fragment == null) return new ComplementaryCutout(true, false, false, false);
        var ctm = ComplementaryUnboundDev5SourceTransformer.transformProgram(TERRAIN, vertex, fragment,
                ErydonCuPomShaderBridge.vertexSource(), ErydonCuPomShaderBridge.fragmentSource(), pom);
        var finish = HighPolishShaderAdapter.adaptFragment(TERRAIN, ctm.fragmentText(), true);
        if (!finish.changed()) return new ComplementaryCutout(true, false, false, false);
        var metal = MetallicShaderAdapter.adapt(TERRAIN, ctm.vertexText(), finish.text(), true, preserveTerrain);
        return new ComplementaryCutout(true, true, metal.changed(), MetallicShaderAdapter.recessSupported(metal));
    }
}
