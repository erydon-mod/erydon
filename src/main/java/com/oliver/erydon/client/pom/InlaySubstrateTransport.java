package com.oliver.erydon.client.pom;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Identifier;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Carries CTM material pairs through Iris's unused block render-type short. */
public final class InlaySubstrateTransport {
    public static final int MAX_RECORD = ErydonCuPomLookupLayout.MAX_RECORDS - 1;
    /** Upper half of the signed payload marks UV-rotated perimeter ribbons. */
    public static final int RIBBON_FLAG = 1 << 14;
    static final short TILE_LOCAL_RENDER_TYPE = Short.MAX_VALUE;
    static final int TILED_FIRST_RENDER_TYPE = 512;
    static final int TILED_STOCK_CAPACITY = 2048;
    private static final int TILED_ORIENTATIONS = 3;
    private static final int TILED_GROUT_TYPES = 4;
    private static final ThreadLocal<RenderPayload> CURRENT = ThreadLocal.withInitial(RenderPayload::new);
    private static volatile Map<Identifier, Integer> records = Map.of();
    private static volatile boolean sourceSupported;

    private InlaySubstrateTransport() { }

    /** The shader loader resets this before preflight and enables it only for the matching shader path. */
    public static void setSourceSupported(boolean supported) { sourceSupported = supported; }

    static void clearRecords() { records = Map.of(); }

    static void installRecords(List<ErydonCuPomFamilyDiscovery.Family> families) {
        Map<Identifier, Integer> next = new LinkedHashMap<>();
        int index = 0;
        for (var family : families) {
            for (Identifier sprite : family.phases()) {
                if (index > MAX_RECORD || next.putIfAbsent(sprite, index) != null) {
                    throw new IllegalArgumentException("Invalid inlay substrate CTM record ordering");
                }
                index++;
            }
        }
        records = Map.copyOf(next);
    }

    public static int recordForSprite(Identifier sprite) { return records.getOrDefault(sprite, -1); }

    /** Ribbons use owner-relative UVs. For the part below Y=0 the shader will
     * advance one row at V=1, so undo the cell's advance within its 6x6 family. */
    public static int ribbonRecord(int cellRecord, int offsetY) {
        if (cellRecord < 0 || offsetY != -1) return cellRecord;
        final int phases = ErydonCuPomLookupLayout.PHASES_PER_FAMILY;
        return cellRecord - 6 + (cellRecord % phases < 6 ? phases : 0);
    }

    public static short tiledRenderType(Identifier stockSprite, int groutOrdinal, int orientation) {
        int record = recordForSprite(stockSprite);
        if (record < 0 || record >= TILED_STOCK_CAPACITY
                || groutOrdinal < 0 || groutOrdinal >= TILED_GROUT_TYPES
                || orientation < 0 || orientation >= TILED_ORIENTATIONS) {
            return TILE_LOCAL_RENDER_TYPE;
        }
        return (short) (TILED_FIRST_RENDER_TYPE
                + (record * TILED_GROUT_TYPES + groutOrdinal) * TILED_ORIENTATIONS + orientation);
    }

    public static boolean supportsContext(RenderContext context) {
        return enabled() && isSynchronousTerrain(context);
    }

    public static boolean supportsTileLocalContext(RenderContext context) {
        return ErydonCuPomRuntimeState.state() == ErydonCuPomRuntimeState.State.EXACT_BOUNDS
                && RendererSupport.SUPPORTED && isSynchronousTerrain(context);
    }

    private static boolean isSynchronousTerrain(RenderContext context) {
        // This emitter calls renderQuad -> bufferQuad -> the vertex encoder synchronously.
        // A mesh-building/caching context must never capture this transient payload.
        context = CornicePartMaterialTransport.unwrap(context);
        return context != null && context.getClass().getName().equals(
                "link.infra.indium.renderer.render.TerrainRenderContext");
    }

    public static boolean enabled() {
        return sourceSupported && ErydonCuPomRuntimeState.state() == ErydonCuPomRuntimeState.State.EXACT_BOUNDS
                && RendererSupport.SUPPORTED;
    }

    public static void emit(QuadEmitter emitter, int record) {
        int previous = pushRecord(enabled() ? record : -1);
        try {
            emitter.emit();
        } finally {
            restoreRecord(previous);
        }
    }

    /** Ribbon albedo UVs differ from the substrate's world-cell projection. */
    public static void emitRibbon(QuadEmitter emitter, int record) {
        int payload = enabled() && record >= 0 && record < MAX_RECORD ? record | RIBBON_FLAG : -1;
        int previous = pushPayload(payload);
        try {
            emitter.emit();
        } finally {
            restoreRecord(previous);
        }
    }

    /** Marks a Tiled face without altering its block material, light or vertex colour. */
    public static void emitTileLocal(QuadEmitter emitter, short renderType) {
        // Inlay payloads use nonnegative record indices. Tiled carries its
        // encoded render type negated so the same scope can nest both paths.
        int previous = pushPayload(-renderType);
        try {
            emitter.emit();
        } finally {
            restoreRecord(previous);
        }
    }

    static int pushRecord(int record) {
        return pushPayload(record >= 0 && record <= MAX_RECORD ? record : -1);
    }

    private static int pushPayload(int record) {
        RenderPayload payload = CURRENT.get();
        int previous = payload.value;
        payload.value = record;
        return previous;
    }

    static void restoreRecord(int record) {
        CURRENT.get().value = record;
    }

    /** Zero leaves the encoder's ordinary render type in place. */
    public static short currentEncodedRenderType() {
        int payload = CURRENT.get().value;
        if (payload < -1) return (short) -payload;
        return payload >= 0 && enabled() ? (short) (-2 - payload) : 0;
    }

    /** Called only by the supported Iris encoder after its ordinary 40-byte vertex writes. */
    public static int currentRecord() {
        if (!enabled()) return -1;
        int record = CURRENT.get().value;
        return record < 0 ? -1 : record & (RIBBON_FLAG - 1);
    }

    public static boolean currentRibbon() {
        int record = CURRENT.get().value;
        return record >= 0 && (record & RIBBON_FLAG) != 0 && enabled();
    }

    public static short encodedRenderType(int record) {
        if (record < 0 || record > MAX_RECORD) throw new IllegalArgumentException("Invalid substrate record");
        return (short) (-2 - record);
    }

    public static short encodedRenderType(int record, boolean ribbon) {
        if (!ribbon) return encodedRenderType(record);
        // -32768 is valid; the final possible base record has no ribbon encoding.
        if (record < 0 || record >= MAX_RECORD) throw new IllegalArgumentException("Invalid ribbon substrate record");
        return (short) (-2 - (record | RIBBON_FLAG));
    }

    private static final class RenderPayload {
        private int value = -1;
    }

    static boolean supportedVersions(String iris, String sodium, String indium) {
        return "1.7.6+mc1.20.1".equals(iris) && "0.5.13+mc1.20.1".equals(sodium)
                && "1.0.36+mc1.20.1".equals(indium);
    }

    public static boolean rendererSupported() { return RendererSupport.SUPPORTED; }

    private static final class RendererSupport {
        private static final boolean SUPPORTED = check();
        private static boolean check() {
            try {
                var loader = FabricLoader.getInstance();
                return supportedVersions(version(loader, "iris"), version(loader, "sodium"), version(loader, "indium"))
                        && InlaySubstrateVertexFormat.supported();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
        private static String version(FabricLoader loader, String id) {
            return loader.getModContainer(id).map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
        }
    }
}
