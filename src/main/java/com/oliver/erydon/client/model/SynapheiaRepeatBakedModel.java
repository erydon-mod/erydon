package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.ShallowSlopeBlock;
import com.oliver.erydon.block.ShallowStairsBlockBase;
import com.oliver.erydon.block.SlopeBlock;
import com.oliver.erydon.block.SlopeSteepBlock;
import com.oliver.erydon.client.pom.ErydonCuPomRuntimeState;
import com.oliver.erydon.client.pom.InlaySubstrateTransport;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.block.BlockState;
import net.minecraft.block.StairsBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.registry.Registries;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import static com.oliver.erydon.client.model.SynapheiaBlockPlan.PREPARE_PROJECTION;

/** Applies all active ERYDON repeat and connected-overlay rules to emitted world quads. */
final class SynapheiaRepeatBakedModel extends ForwardingBakedModel {
    private static final Object MATERIAL_LOCK = new Object();
    private static final float UNIT_EPSILON = 0.0001F;
    private static final Offset[][] FACE_TANGENT_OFFSETS = createFaceTangentOffsets();
    private static final BiFunction<BlockState, ErydonSlopeModelClassifier.Family,
            List<SynapheiaSlopeConnections.Surface>> SLOPE_SURFACES = SynapheiaSlopeConnections::surfaces;
    private static final Set<String> WARNED_CROSS_CELL_SOURCE_OVERLAYS =
            ConcurrentHashMap.newKeySet();

    private static volatile SpriteFinder spriteFinder;
    private static final AtomicReferenceArray<RenderMaterial> OVERLAY_MATERIALS =
            new AtomicReferenceArray<>(SynapheiaManifest.OverlayLayer.values().length * 2);

    private final ModelIdentifier modelId;
    private final Identifier blockId;
    private final SynapheiaBlockPlan plan;
    private final SynapheiaService.Snapshot snapshot;
    private final boolean projectedRepeatGeometry;
    // Only the shipped cutout inlays require the legacy layered fallback.
    // Resolve ownership once at bake time. New rule targets must supply fitted geometry.
    private static final java.util.regex.Pattern LEGACY_INLAY = java.util.regex.Pattern.compile(
            "(?:aganite|aterzon|borealis|brectite|calacattum|chalstrom|chrysonyx|etruscus|gelastrum|glacium|"
            + "hesperion|imperium|kylorion|laurentium|mielonyx|nerium|noxoplis|porphyros|portorium|rosinium|"
            + "sanguenite|selenephos|solistra|striatus)_(?:guilloche|quatrefoil|rosette|trim)_(?:bronze|silver)_"
            + "(?:block|layer_multiface|stairs(?:_shallow_(?:bottom|top))?|slope(?:_(?:shallow|steep)_(?:lower|upper)"
            + "|_vertical(?:_layer|_shallow_(?:broad|narrow))?)?)");

    static boolean legacyInlay(String namespace, String path) {
        return "erydon".equals(namespace) && LEGACY_INLAY.matcher(
                com.oliver.erydon.migration.ErydonIdMigration.canonicalPath(path)).matches();
    }

    private final boolean legacyInlay;
    private final boolean highPolish;
    private final Identifier overlaySourceSpriteOverride;

    SynapheiaRepeatBakedModel(BakedModel wrapped,
                             ModelIdentifier modelId,
                             SynapheiaBlockPlan plan,
                             SynapheiaService.Snapshot snapshot) {
        this.wrapped = wrapped;
        this.modelId = modelId;
        this.blockId = plan.blockId();
        this.legacyInlay = plan.hasOverlay() && legacyInlay(blockId.getNamespace(), blockId.getPath());
        this.highPolish = com.oliver.erydon.client.ErydonHighPolish.usesHighPolish(
                blockId.getNamespace(), blockId.getPath());
        this.plan = plan;
        this.snapshot = snapshot;
        this.projectedRepeatGeometry = usesProjectedRepeatGeometry(this.blockId);
        this.overlaySourceSpriteOverride = ErydonSlopeModelClassifier.isHandledSlopeId(this.blockId)
                ? wrapped.getParticleSprite().getContents().getId()
                : null;
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        List<BakedQuad> quads = wrapped.getQuads(state, face, random);
        SynapheiaManifest.Rule grout = plan.previewGroutRule();
        return grout == null || snapshot.generation() != SynapheiaService.current().generation()
                ? quads : SynapheiaGroutPreviewModel.withGrout(quads, grout);
    }

    @Override
    @SuppressWarnings("removal")
    public void emitBlockQuads(BlockRenderView view,
                               BlockState state,
                               BlockPos pos,
                               Supplier<Random> randomSupplier,
                               RenderContext context) {
        if (snapshot.generation() != SynapheiaService.current().generation()
                || !blockId.equals(Registries.BLOCK.getId(state.getBlock()))) {
            wrapped.emitBlockQuads(view, state, pos, randomSupplier, context);
            return;
        }

        boolean metricsEnabled = SynapheiaMetrics.enabled();
        long startedNanos = metricsEnabled ? System.nanoTime() : 0L;
        boolean geometryPomFallback = projectedRepeatGeometry
                && ErydonCuPomRuntimeState.requiresGeometryFallback();
        boolean transportSubstrate = plan.hasSourceShapedOverlay() && InlaySubstrateTransport.supportsContext(context);
        boolean transportTiled = plan.previewGroutRule() != null && InlaySubstrateTransport.supportsTileLocalContext(context);
        RenderCallState renderCall = new RenderCallState(plan.hasOverlay(), metricsEnabled);
        boolean noExternalTransforms = !context.hasTransform();
        // Keep the source projection of every prepared fragment. Lighting can
        // break a 45-degree tie differently after clipping a face into cells.
        boolean preparedWall = noExternalTransforms && wrapped instanceof GeorgianWallSlopeBakedModel wall
                && wall.usesNativeMesh();
        boolean shareWallSplits = wrapped instanceof GeorgianWallSlopeBakedModel && noExternalTransforms
                && !plan.hasOverlay() && plan.previewGroutRule() == null;
        // Plain projected stairs select a repeat from the face alone. Grout and
        // overlays still inspect the original sprite, including on custom packs.
        boolean needsSource = !PREPARE_PROJECTION || !projectedRepeatGeometry
                || plan.hasOverlay() || plan.previewGroutRule() != null;
        context.pushTransform(quad -> {
            renderCall.recordInputSurface();
            Sprite capturedSprite = needsSource ? spriteFinder().find(quad) : null;
            Identifier sourceSprite = needsSource ? capturedSprite.getContents().getId() : null;
            // The constructor already filters the particle override to handled slopes.
            Identifier overlaySourceSprite = PREPARE_PROJECTION
                    ? (overlaySourceSpriteOverride != null ? overlaySourceSpriteOverride : sourceSprite)
                    : resolveOverlaySourceSprite(blockId, sourceSprite, overlaySourceSpriteOverride);
            Direction face = preparedWall && quad.nominalFace() != null ? quad.nominalFace()
                    : SynapheiaProjection.face(blockId, plan.projection(),
                            quad.lightFace(), quad.nominalFace(), quad.tag());
            SynapheiaManifest.Rule groutRule = plan.groutRule(face, overlaySourceSprite);
            boolean slopeAlreadySelected = groutRule != null && overlaySourceSpriteOverride != null;
            // A regular Tiled model starts on stock tile zero. A slope has already selected its phase.
            SynapheiaManifest.Rule repeatRule;
            if (groutRule != null) {
                repeatRule = slopeAlreadySelected ? null : groutRule;
            } else {
                repeatRule = projectedRepeatGeometry ? plan.repeatRuleForProjectedGeometry(face)
                        : resolveRepeatRule(plan, face, sourceSprite, overlaySourceSpriteOverride);
            }
            if (renderCall.tracksOverlays()) {
                if (plan.hasSourceShapedOverlay()) {
                    observeOverlays(renderCall, state, quad, plan.overlayRules(face, overlaySourceSprite),
                            transportSubstrate, capturedSprite, repeatRule, pos);
                } else if (isUnitSquare(quad)) {
                    renderCall.observeUnitOverlays(face, plan.overlayRules(face, overlaySourceSprite));
                }
            }

            SynapheiaCellGeometry.Cell cell = null;
            if (repeatRule != null && !geometryPomFallback) {
                cell = PREPARE_PROJECTION ? SynapheiaCellGeometry.projectSingleCell(face, quad)
                        : SynapheiaCellGeometry.singleCell(face, quad);
            }
            RepeatDisposition disposition = repeatDisposition(repeatRule, cell);
            if (disposition == RepeatDisposition.CAPTURE_CROSS_CELL) {
                renderCall.captureCrossCell(capture(quad, repeatRule, face, null, shareWallSplits));
                return false;
            }
            Sprite baseSprite = capturedSprite;
            if (disposition == RepeatDisposition.STREAM_SINGLE_CELL) {
                baseSprite = PREPARE_PROJECTION ? bakeSingleCellRepeat(quad, repeatRule, state, pos, cell, face)
                        : applySingleCellRepeat(quad, repeatRule, state, pos, cell, face);
            }
            if (groutRule != null) {
                if (slopeAlreadySelected && !groutRule.tiles().contains(sourceSprite)) {
                    int phase = groutRule.repeatSelection().tileIndex(pos.getX(), pos.getY(), pos.getZ(), face);
                    baseSprite = SynapheiaService.sprites(snapshot, groutRule).get(phase);
                }
                renderCall.captureGrout(new GroutQuad(capture(quad, groutRule, face, baseSprite), baseSprite));
                return false;
            }
            renderCall.recordStreamedSurface();
            return true;
        });
        try {
            if (ArchQuadSources.canCullThroughSynapheia(wrapped, !noExternalTransforms)) {
                ((ArchRepeatCtmRenderer) wrapped).emitBlockQuads(view, state, pos, randomSupplier, context, true);
            } else if (noExternalTransforms && wrapped instanceof DoubleCircularColumnBakedModel column
                    && plan.hasRepeat() && !plan.hasOverlay() && plan.previewGroutRule() == null && !projectedRepeatGeometry) {
                column.emitBlockQuads(view, state, pos, randomSupplier, context, this);
            } else {
                wrapped.emitBlockQuads(view, state, pos, randomSupplier, context);
            }
        } finally {
            context.popTransform();
        }

        if (PREPARE_PROJECTION && !metricsEnabled && !renderCall.hasDeferredQuads()) return;
        QuadEmitter emitter = context.getEmitter();
        int emitted = renderCall.streamedSurfaceCount();
        SynapheiaNeighbourCache neighbourCache = createNeighbourCache(
                renderCall.overlayCount() > 0, view, pos);
        Map<OverlayKey, OverlayTile> selectedOverlays = renderCall.overlayCount() == 0
                ? Map.of() : new LinkedHashMap<>(6);
        // Repeats, grout and overlays replay after the wrapped model releases its lighting scope.
        int lighting = renderCall.hasDeferredQuads() ? pushReplayLighting(view, state, pos) : -1;
        try {
            for (CapturedQuad quad : renderCall.crossCellQuads()) {
                emitted += emitRepeat(emitter, quad, shareWallSplits, state, pos, geometryPomFallback, transportTiled);
            }
            for (GroutQuad grout : renderCall.groutQuads()) {
                CapturedQuad quad = grout.source();
                Direction face = quad.nominalFace() == null ? quad.lightFace() : quad.nominalFace();
                emitted += emitGrout(emitter, quad, quad.cullFace(), face, quad.vertices(), grout.sprite(), transportTiled);
            }
            for (Map.Entry<OverlayKey, SynapheiaManifest.Rule> entry : renderCall.overlayEntries()) {
                emitOverlay(emitter, neighbourCache, selectedOverlays, state, pos,
                        entry.getKey().face(), entry.getValue());
                emitted++;
            }
            for (SourceOverlay overlay : renderCall.sourceOverlays()) {
                emitted += emitSourceOverlay(emitter, neighbourCache, selectedOverlays, state, pos, overlay);
            }
        } finally {
            ColumnMeshLighting.restore(lighting);
        }

        if (metricsEnabled) {
            SynapheiaMetrics.event("chunk_rebuild_phase", SynapheiaMode.SYNAPHEIA,
                    snapshot.generation(), fields(
                            "phase", "synapheia_ctm", "state", "sample",
                            "duration_ns", System.nanoTime() - startedNanos,
                            "input_surface_count", renderCall.inputSurfaceCount(),
                            "emitted_surface_count", emitted,
                            "overlay_surface_count", renderCall.overlayCount(),
                            "model_identifier", modelId.toString(), "block_id", blockId.toString()
                    ));
        }
    }

    static int pushReplayLighting(BlockRenderView view, BlockState state, BlockPos pos) {
        var block = state.getBlock();
        if (block instanceof EktabronBlock) return ColumnMeshLighting.pushPlinth(view, pos);
        if (block instanceof SlopeBlock || block instanceof ShallowSlopeBlock || block instanceof SlopeSteepBlock) {
            return ColumnMeshLighting.pushRoof(view, pos, state.get(Properties.BLOCK_HALF));
        }
        return -1;
    }

    static RepeatDisposition repeatDisposition(SynapheiaManifest.Rule repeatRule,
                                                SynapheiaCellGeometry.Cell cell) {
        if (repeatRule == null) {
            return RepeatDisposition.STREAM_UNCHANGED;
        }
        return cell == null
                ? RepeatDisposition.CAPTURE_CROSS_CELL
                : RepeatDisposition.STREAM_SINGLE_CELL;
    }

    static boolean usesProjectedRepeatGeometry(Identifier blockId) {
        if (blockId == null || !Erydon.MOD_ID.equals(blockId.getNamespace())) {
            return false;
        }
        String path = blockId.getPath();
        return path.endsWith("_stairs_spiral_large")
                || path.endsWith("_stairs_spiral_large_aged");
    }

    static Direction repeatProjectionFace(Identifier id, Direction lightingFace, Direction authoredFace) {
        return repeatProjectionFace(id,lightingFace,authoredFace,0);
    }

    static Direction repeatProjectionFace(Identifier id, Direction lightingFace, Direction authoredFace, int tag) {
        return SynapheiaProjection.face(id, null, lightingFace, authoredFace, tag);
    }

    static Identifier resolveOverlaySourceSprite(Identifier blockId,
                                                 Identifier emittedSprite,
                                                 Identifier authoredParticleSprite) {
        return ErydonSlopeModelClassifier.isHandledSlopeId(blockId)
                && authoredParticleSprite != null
                ? authoredParticleSprite
                : emittedSprite;
    }

    static SynapheiaManifest.Rule resolveRepeatRule(SynapheiaBlockPlan plan, Direction face,
                                                    Identifier emittedSprite, Identifier authoredParticleSprite) {
        SynapheiaManifest.Rule rule = plan.repeatRule(face, emittedSprite);
        if (rule != null || authoredParticleSprite == null || !plan.hasSourceShapedOverlay()
                || plan.isRepeatOutput(emittedSprite)) return rule;
        // Inlay slopes can request a motif CTM set that intentionally only exists as a
        // shared overlay. Match the existing exact base rule through their authored particle.
        return plan.repeatRule(face, authoredParticleSprite);
    }

    static void clearCaches() {
        spriteFinder = null;
        GeorgianWallCtmSplits.clear();
        SynapheiaSlopeConnections.clear();
        SynapheiaDiagonalTrim.clear();
        for (int index = 0; index < OVERLAY_MATERIALS.length(); index++) {
            OVERLAY_MATERIALS.set(index, null);
        }
        WARNED_CROSS_CELL_SOURCE_OVERLAYS.clear();
    }

    private void observeOverlays(RenderCallState renderCall,
                                 BlockState state,
                                 MutableQuadView quad,
                                 List<SynapheiaManifest.Rule> matchingRules,
                                 boolean transportSubstrate,
                                 Sprite sourceSprite,
                                 SynapheiaManifest.Rule repeatRule,
                                 BlockPos pos) {
        if (matchingRules.isEmpty()) {
            return;
        }
        boolean unitSquareChecked = false;
        boolean unitSquare = false;
        boolean cellChecked = false;
        boolean bareRiser = SynapheiaMultifaceConnections.isInternalInlayRiser(state, quad.lightFace(), quad);
        SynapheiaCellGeometry.Cell cell = null;
        CapturedQuad source = null;
        for (SynapheiaManifest.Rule rule : matchingRules) {
            if (rule.overlayShape() == SynapheiaManifest.OverlayShape.UNIT_FACE) {
                if (!unitSquareChecked) {
                    unitSquare = isUnitSquare(quad);
                    unitSquareChecked = true;
                }
                if (unitSquare) {
                    renderCall.observeUnitOverlay(quad.lightFace(), rule);
                }
                continue;
            }

            if (bareRiser) continue;

            if (!cellChecked) {
                cell = SynapheiaCellGeometry.singleCell(quad.lightFace(), quad);
                cellChecked = true;
            }
            if (cell == null) {
                warnCrossCellSourceOverlay(rule, quad.lightFace());
                continue;
            }
            if (source == null) {
                source = capture(quad, null);
            }
            int substrateRecord = transportSubstrate
                    ? substrateRecord(quad, sourceSprite, repeatRule, cell, pos) : -1;
            renderCall.captureSourceOverlay(new SourceOverlay(source, cell, rule, substrateRecord));
        }
    }

    private static int substrateRecord(QuadView quad, Sprite sprite, SynapheiaManifest.Rule repeatRule,
                                       SynapheiaCellGeometry.Cell cell, BlockPos pos) {
        Direction face = quad.lightFace();
        if (repeatRule != null) {
            // The base's pending repeat operation and overlay both use this exact cell projection.
            int phase = repeatRule.repeatSelection().tileIndex(pos.getX() + cell.offsetX(face),
                    pos.getY() + cell.offsetY(face), pos.getZ() + cell.offsetZ(face), face);
            return InlaySubstrateTransport.recordForSprite(repeatRule.tiles().get(phase));
        }
        // Generated slopes can already carry their selected repeat sprite. Keep that actual
        // phase, and only transport it when its UV mapping agrees with the overlay projection.
        int record = InlaySubstrateTransport.recordForSprite(sprite.getContents().getId());
        return record >= 0 && substrateProjectionMatches(quad, face, cell,
                sprite.getMinU(), sprite.getMinV(), sprite.getMaxU() - sprite.getMinU(),
                sprite.getMaxV() - sprite.getMinV()) ? record : -1;
    }

    static boolean substrateProjectionMatches(QuadView quad, Direction face, SynapheiaCellGeometry.Cell cell,
                                               float minU, float minV, float spanU, float spanV) {
        if (!(spanU > 0) || !(spanV > 0)) return false;
        for (int vertex = 0; vertex < 4; vertex++) {
            boolean duplicate = false;
            for (int earlier = 0; earlier < vertex; earlier++) {
                duplicate |= quad.x(vertex) == quad.x(earlier) && quad.y(vertex) == quad.y(earlier)
                        && quad.z(vertex) == quad.z(earlier);
            }
            if (duplicate) continue; // Iris's invisible triangle corner can have a synthetic UV.
            float u = (quad.u(vertex) - minU) / spanU, v = (quad.v(vertex) - minV) / spanV;
            if (!Float.isFinite(u) || !Float.isFinite(v)
                    || Math.abs(u - SynapheiaCellGeometry.u(face, quad, vertex, cell)) > 0.0025F
                    || Math.abs(v - SynapheiaCellGeometry.v(face, quad, vertex, cell)) > 0.0025F) return false;
        }
        return true;
    }

    private void warnCrossCellSourceOverlay(SynapheiaManifest.Rule rule, Direction face) {
        String key = modelId + "|" + rule.id() + "|" + face;
        if (WARNED_CROSS_CELL_SOURCE_OVERLAYS.add(key)) {
            Erydon.LOGGER.warn("[{}] Synapheia skipped source-shaped overlay {} on {} face {} "
                            + "because the source quad crosses world texture cells.",
                    Erydon.MOD_ID, rule.resourceId(), modelId, face);
        }
    }

    static Direction cullFaceForOffset(Direction sourceCullFace,
                                       int offsetX,
                                       int offsetY,
                                       int offsetZ) {
        return offsetX == 0 && offsetY == 0 && offsetZ == 0 ? sourceCullFace : null;
    }

    static int connectedTileIndex(int mask) {
        return switch (mask) {
            case 0 -> 0;
            case 1 -> 3;
            case 4 -> 12;
            case 5 -> 5;
            case 7 -> 15;
            case 16 -> 1;
            case 17 -> 2;
            case 20 -> 4;
            case 21 -> 7;
            case 23 -> 29;
            case 28 -> 13;
            case 29 -> 31;
            case 31 -> 14;
            case 64 -> 36;
            case 65 -> 17;
            case 68 -> 24;
            case 69 -> 19;
            case 71 -> 43;
            case 80 -> 16;
            case 81 -> 18;
            case 84 -> 6;
            case 85 -> 46;
            case 87 -> 21;
            case 92 -> 28;
            case 93 -> 9;
            case 95 -> 22;
            case 112 -> 37;
            case 113 -> 40;
            case 116 -> 30;
            case 117 -> 8;
            case 119 -> 34;
            case 124 -> 25;
            case 125 -> 23;
            case 127 -> 45;
            case 193 -> 39;
            case 197 -> 41;
            case 199 -> 27;
            case 209 -> 42;
            case 213 -> 20;
            case 215 -> 10;
            case 221 -> 35;
            case 223 -> 44;
            case 241 -> 38;
            case 245 -> 11;
            case 247 -> 32;
            case 253 -> 33;
            case 255 -> 26;
            default -> throw new IllegalArgumentException("Invalid connected-texture mask " + mask + ".");
        };
    }

    private static CapturedQuad capture(MutableQuadView quad,
                                        SynapheiaManifest.Rule repeatRule) {
        return capture(quad, repeatRule, quad.lightFace(), null);
    }

    private static CapturedQuad capture(MutableQuadView quad,
                                        SynapheiaManifest.Rule repeatRule, Direction projectionFace,
                                        Sprite normalizeTo) {
        return capture(quad, repeatRule, projectionFace, normalizeTo, false);
    }

    private static CapturedQuad capture(MutableQuadView quad,
                                        SynapheiaManifest.Rule repeatRule, Direction projectionFace,
                                        Sprite normalizeTo, boolean shareWallSplits) {
        List<SpiralStairCtmGeometry.Vertex> vertices = new ArrayList<>(4);
        for (int vertexIndex = 0; vertexIndex < 4; vertexIndex++) {
            boolean hasNormal = quad.hasNormal(vertexIndex);
            // Plain repeat projects UVs from the final position. Leave atlas coordinates
            // out of the wall geometry key so different stone finishes share the split.
            float u = shareWallSplits ? Float.NaN : quad.u(vertexIndex);
            float v = shareWallSplits ? Float.NaN : quad.v(vertexIndex);
            vertices.add(new SpiralStairCtmGeometry.Vertex(
                    quad.x(vertexIndex), quad.y(vertexIndex), quad.z(vertexIndex),
                    quad.color(vertexIndex), quad.lightmap(vertexIndex), hasNormal,
                    hasNormal ? quad.normalX(vertexIndex) : 0.0F,
                    hasNormal ? quad.normalY(vertexIndex) : 0.0F,
                    hasNormal ? quad.normalZ(vertexIndex) : 0.0F,
                    normalizeTo == null ? u : normalizeU(normalizeTo, u),
                    normalizeTo == null ? v : normalizeV(normalizeTo, v)
            ));
        }
        return new CapturedQuad(projectionFace, quad.nominalFace(), quad.cullFace(),
                quad.material(), quad.colorIndex(), quad.tag(), List.copyOf(vertices), repeatRule);
    }

    private static float normalizeU(Sprite sprite, float u) {
        return (u - sprite.getMinU()) / (sprite.getMaxU() - sprite.getMinU());
    }

    private static float normalizeV(Sprite sprite, float v) {
        return (v - sprite.getMinV()) / (sprite.getMaxV() - sprite.getMinV());
    }

    private Sprite applySingleCellRepeat(MutableQuadView quad,
                                       SynapheiaManifest.Rule rule,
                                       BlockState state,
                                       BlockPos pos,
                                       SynapheiaCellGeometry.Cell cell, Direction face) {
        for (int vertex = 0; vertex < 4; vertex++) {
            quad.uv(vertex, SynapheiaCellGeometry.u(face, quad, vertex, cell),
                    SynapheiaCellGeometry.v(face, quad, vertex, cell));
        }
        return bakeSingleCellRepeat(quad, rule, state, pos, cell, face);
    }

    private Sprite bakeSingleCellRepeat(MutableQuadView quad, SynapheiaManifest.Rule rule, BlockState state,
                                        BlockPos pos, SynapheiaCellGeometry.Cell cell, Direction face) {
        List<Sprite> sprites = SynapheiaService.sprites(snapshot, rule);
        if (sprites == null || sprites.size() != 36) {
            throw new IllegalStateException("Synapheia repeat sprites are unavailable for "
                    + rule.resourceId() + ".");
        }
        int offsetX = cell.offsetX(face);
        int offsetY = cell.offsetY(face);
        int offsetZ = cell.offsetZ(face);
        int tileIndex = rule.repeatSelection().tileIndex(
                pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ, face);
        Direction nominal=quad.nominalFace();
        quad.cullFace(cullFaceForOffset(quad.cullFace(), offsetX, offsetY, offsetZ));
        quad.nominalFace(nominal);
        Sprite sprite = sprites.get(tileIndex);
        quad.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);

        if (SynapheiaMetrics.enabled()) {
            SynapheiaMetrics.event("stage_invoked", SynapheiaMode.SYNAPHEIA,
                    snapshot.generation(), fields(
                            "stage", "repeat", "model_identifier", modelId.toString(),
                            "block_id", blockId.toString(), "rule_id", rule.id(),
                            "block_pos", List.of(pos.getX(), pos.getY(), pos.getZ()),
                            "emitted_surface_count", 1, "blockstate", state.toString()
                    ));
        }
        return sprite;
    }

    private int emitRepeat(QuadEmitter emitter,
                           CapturedQuad quad,
                           boolean shareWallSplits,
                           BlockState state,
                           BlockPos pos,
                           boolean geometryPomFallback,
                           boolean transportTiled) {
        var rule = quad.repeatRule();
        List<SpiralStairCtmGeometry.Fragment> fragments = shareWallSplits
                ? GeorgianWallCtmSplits.split(quad.lightFace(), quad.vertices())
                : SpiralStairCtmGeometry.split(quad.lightFace(), quad.vertices());
        if (fragments.isEmpty()) {
            if (!SpiralStairCtmGeometry.hasProjectedArea(quad.lightFace(), quad.vertices())) {
                return 0;
            }
            throw new IllegalStateException("Synapheia could not split " + modelId
                    + " face " + quad.lightFace() + ".");
        }
        List<Sprite> sprites = SynapheiaService.sprites(snapshot, rule);
        if (sprites == null || sprites.size() != 36) {
            throw new IllegalStateException("Synapheia repeat sprites are unavailable for " + rule.resourceId() + ".");
        }

        int emitted = 0;
        for (SpiralStairCtmGeometry.Fragment fragment : fragments) {
            List<SpiralStairCtmGeometry.CellVertex> vertices = fragment.vertices();
            int offsetX = SpiralStairCtmGeometry.offsetX(quad.lightFace(), fragment);
            int offsetY = SpiralStairCtmGeometry.offsetY(quad.lightFace(), fragment);
            int offsetZ = SpiralStairCtmGeometry.offsetZ(quad.lightFace(), fragment);
            int tileIndex = rule.repeatSelection().tileIndex(
                    pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                    quad.lightFace());
            Direction cullFace = cullFaceForOffset(quad.cullFace(), offsetX, offsetY, offsetZ);
            Sprite sprite = sprites.get(tileIndex);

            if (rule.grout() != null) {
                emitted += emitGrout(emitter, quad, cullFace, quad.lightFace(),
                        fragment.spriteVertices(quad.lightFace()), sprite, transportTiled);
                continue;
            }

            for (List<SpiralStairCtmGeometry.CellVertex> primitive
                    : repeatPrimitives(vertices, geometryPomFallback)) {
                List<SpiralStairCtmGeometry.CellVertex> emittedVertices = primitive.size() == 3
                        ? (geometryPomFallback
                        ? padPomSafeTriangle(primitive.get(0), primitive.get(1), primitive.get(2))
                        : padTriangle(primitive.get(0), primitive.get(1), primitive.get(2)))
                        : primitive;
                emitRepeatPrimitive(emitter, quad, cullFace, emittedVertices, sprite);
                emitted++;
            }
        }
        if (SynapheiaMetrics.enabled()) {
            SynapheiaMetrics.event("stage_invoked", SynapheiaMode.SYNAPHEIA, snapshot.generation(), fields(
                    "stage", "repeat", "model_identifier", modelId.toString(),
                    "block_id", blockId.toString(), "rule_id", rule.id(),
                    "block_pos", List.of(pos.getX(), pos.getY(), pos.getZ()),
                    "emitted_surface_count", emitted, "blockstate", state.toString()
            ));
        }
        return emitted;
    }

    private static int emitGrout(QuadEmitter emitter, CapturedQuad source, Direction cullFace, Direction groutFace,
                                 List<SpiralStairCtmGeometry.Vertex> vertices, Sprite stock, boolean transportTiled) {
        int stockWidth = stock.getContents().getWidth();
        SynapheiaGrout grout = source.repeatRule().grout();
        var partition = SynapheiaGrout.partition(vertices, stockWidth, groutFace, transportTiled);
        short renderType = transportTiled
                ? InlaySubstrateTransport.tiledRenderType(stock.getContents().getId(), grout.ordinal(),
                        partition.orientation())
                : 0;
        Sprite mask = null;
        int emitted = 0;
        for (var piece : partition.pieces()) {
            if (piece.grout() && mask == null) mask = grout.sprite(stockWidth);
            Sprite sprite = piece.grout() ? mask : stock;
            var polygon = piece.vertices();
            if (polygon.size() <= 4) {
                emitGroutPrimitive(emitter, source, cullFace, polygon, sprite, renderType);
                emitted++;
                continue;
            }
            for (int index = 1; index < polygon.size() - 1; index++) {
                emitGroutPrimitive(emitter, source, cullFace,
                        List.of(polygon.get(0), polygon.get(index), polygon.get(index + 1)), sprite, renderType);
                emitted++;
            }
        }
        return emitted;
    }

    private static void emitGroutPrimitive(QuadEmitter emitter, CapturedQuad source, Direction cullFace,
                                            List<SpiralStairCtmGeometry.Vertex> vertices, Sprite sprite,
                                            short renderType) {
        emitter.material(source.material());
        emitter.colorIndex(source.colorIndex());
        emitter.tag(source.tag());
        emitter.cullFace(cullFace);
        emitter.nominalFace(source.nominalFace());
        for (int index = 0; index < 4; index++) {
            var vertex = vertices.get(index < vertices.size() ? index : 0);
            emitter.pos(index, vertex.x(), vertex.y(), vertex.z());
            emitter.uv(index, vertex.sourceU(), vertex.sourceV());
            emitter.color(index, vertex.color());
            emitter.lightmap(index, vertex.lightmap());
            if (vertex.hasNormal()) {
                emitter.normal(index, vertex.normalX(), vertex.normalY(), vertex.normalZ());
            }
        }
        emitter.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);
        if (renderType != 0) InlaySubstrateTransport.emitTileLocal(emitter, renderType);
        else emitter.emit();
    }

    static List<List<SpiralStairCtmGeometry.CellVertex>> repeatPrimitives(
            List<SpiralStairCtmGeometry.CellVertex> vertices,
            boolean geometryPomFallback) {
        if (geometryPomFallback) {
            // Unknown POM pipelines retain the proven geometry-only correction.
            // The supported CU path resolves exact sprite bounds in its vertex
            // shader and therefore does not need this per-surface expansion.
            return ArchRepeatCtmRenderer.pomSafePrimitives(vertices);
        }
        // The authored main spiral is 118 bounded surfaces versus 284 with the
        // geometry-only POM decomposition. Keep the normal path to one quad for
        // triangles/quads and an n-2 fan for larger clipped polygons.
        if (vertices.size() <= 4) {
            return List.of(List.copyOf(vertices));
        }
        List<List<SpiralStairCtmGeometry.CellVertex>> result = new ArrayList<>();
        SpiralStairCtmGeometry.CellVertex first = vertices.get(0);
        for (int index = 1; index < vertices.size() - 1; index++) {
            result.add(List.of(first, vertices.get(index), vertices.get(index + 1)));
        }
        return List.copyOf(result);
    }

    static <T> List<T> padTriangle(T first, T second, T third) {
        // Indium may rotate a quad to use the opposite AO diagonal. Repeating the first
        // vertex keeps the first three vertices non-degenerate in either orientation,
        // which Iris requires when deriving the PBR tangent.
        return List.of(first, second, third, first);
    }

    static List<SpiralStairCtmGeometry.CellVertex> padPomSafeTriangle(
            SpiralStairCtmGeometry.CellVertex first,
            SpiralStairCtmGeometry.CellVertex second,
            SpiralStairCtmGeometry.CellVertex third) {
        return List.of(first, second, third,
                ArchRepeatCtmRenderer.pomSafeTriangleGhost(first, second, third));
    }

    private static void emitRepeatPrimitive(QuadEmitter emitter,
                                            CapturedQuad source,
                                            Direction cullFace,
                                            List<SpiralStairCtmGeometry.CellVertex> vertices,
                                            Sprite sprite) {
        emitter.material(source.material());
        emitter.colorIndex(source.colorIndex());
        emitter.tag(source.tag());
        emitter.cullFace(cullFace);
        emitter.nominalFace(source.nominalFace());
        for (int index = 0; index < 4; index++) {
            SpiralStairCtmGeometry.CellVertex cellVertex = vertices.get(index);
            SpiralStairCtmGeometry.Vertex vertex = cellVertex.vertex();
            emitter.pos(index, vertex.x(), vertex.y(), vertex.z());
            emitter.uv(index, SpiralStairCtmGeometry.u(source.lightFace(), cellVertex),
                    SpiralStairCtmGeometry.v(source.lightFace(), cellVertex));
            emitter.color(index, vertex.color());
            emitter.lightmap(index, vertex.lightmap());
            if (vertex.hasNormal()) {
                emitter.normal(index, vertex.normalX(), vertex.normalY(), vertex.normalZ());
            }
        }
        emitter.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);
        emitter.emit();
    }

    private void emitOverlay(QuadEmitter emitter,
                             SynapheiaNeighbourCache neighbourCache,
                             Map<OverlayKey, OverlayTile> selectedOverlays,
                             BlockState state,
                             BlockPos pos,
                             Direction face,
                             SynapheiaManifest.Rule rule) {
        OverlayTile overlay = selectOverlay(neighbourCache, selectedOverlays, state, face, rule);
        emitter.square(face, 0.0F, 0.0F, 1.0F, 1.0F, 0.0F);
        emitter.color(-1, -1, -1, -1);
        emitter.colorIndex(-1);
        assignOverlayUvs(emitter, overlay.sprite());
        emitter.material(overlay.material());
        if (legacyInlay) offsetPolishedOverlay(emitter, face, highPolish);
        emitter.emit();
        recordOverlaySelection(pos, face, rule, overlay);
    }

    private int emitSourceOverlay(QuadEmitter emitter,
                                   SynapheiaNeighbourCache neighbourCache,
                                   Map<OverlayKey, OverlayTile> selectedOverlays,
                                   BlockState state,
                                   BlockPos pos,
                                   SourceOverlay sourceOverlay) {
        CapturedQuad source = sourceOverlay.source();
        Direction face = source.lightFace();
        if (SynapheiaMultifaceConnections.isInternalInlayRiser(state, face, source.vertices())
                || SynapheiaInlayStairConnections.isShallowFlightRiser(neighbourCache, state, face,
                sourceOverlay.rule(), source.vertices())) return 0;
        List<List<SpiralStairCtmGeometry.Vertex>> fragments = SynapheiaMultifaceConnections.fragments(
                neighbourCache, state, face, sourceOverlay.rule(), source.vertices());
        if (fragments != null) {
            for (List<SpiralStairCtmGeometry.Vertex> vertices : fragments) {
                emitSourceOverlay(emitter, neighbourCache, selectedOverlays, state, pos,
                        sourceOverlay, vertices, true);
            }
            return fragments.size();
        }
        emitSourceOverlay(emitter, neighbourCache, selectedOverlays, state, pos,
                sourceOverlay, source.vertices(), overlaySourceSpriteOverride != null
                        || state.getBlock() instanceof ShallowStairsBlockBase);
        return 1;
    }

    private void emitSourceOverlay(QuadEmitter emitter,
                                   SynapheiaNeighbourCache neighbourCache,
                                   Map<OverlayKey, OverlayTile> selectedOverlays,
                                   BlockState state,
                                   BlockPos pos,
                                   SourceOverlay sourceOverlay,
                                   List<SpiralStairCtmGeometry.Vertex> vertices,
                                   boolean physicalConnections) {
        CapturedQuad source = sourceOverlay.source();
        Direction face = source.lightFace();
        List<SpiralStairCtmGeometry.Vertex> connectionVertices = physicalConnections ? vertices : null;
        // A full authored stair back/base is the same physical plane as a cube.
        // Keep that fact when a partial neighbour splits its emission into patches.
        boolean cubePlane = isFullStairBoundaryFace(state, face, source.vertices());
        OverlayTile overlay = selectOverlay(
                neighbourCache, selectedOverlays, state, face, sourceOverlay.rule(), connectionVertices,
                sourceOverlay.cell(), cubePlane);
        emitter.material(overlay.material());
        emitter.colorIndex(-1);
        emitter.tag(source.tag());
        emitter.cullFace(source.cullFace());
        emitter.nominalFace(source.nominalFace());
        for (int vertexIndex = 0; vertexIndex < 4; vertexIndex++) {
            SpiralStairCtmGeometry.Vertex vertex = vertices.get(vertexIndex);
            emitter.pos(vertexIndex, vertex.x(), vertex.y(), vertex.z());
            emitter.uv(vertexIndex,
                    SynapheiaCellGeometry.u(face, vertex, sourceOverlay.cell()),
                    SynapheiaCellGeometry.v(face, vertex, sourceOverlay.cell()));
            emitter.color(vertexIndex, -1);
            emitter.lightmap(vertexIndex, vertex.lightmap());
            if (vertex.hasNormal()) {
                emitter.normal(vertexIndex, vertex.normalX(), vertex.normalY(), vertex.normalZ());
            }
        }
        // Shallow stair corners repeat vertex A with its original UV. Either AO diagonal
        // can expose that copy. Only the slope loader supplies a separate bounds vertex.
        if (overlaySourceSpriteOverride != null) restoreTriangleOverlayBounds(emitter);
        emitter.spriteBake(overlay.sprite(), MutableQuadView.BAKE_NORMALIZED);
        if (legacyInlay) offsetSourceOverlay(emitter, face, highPolish, sourceOverlay.substrateRecord());
        InlaySubstrateTransport.emit(emitter, sourceOverlay.substrateRecord());
        var whole=overlay.trimSurface();
        if(whole!=null) {
            boolean partialSource = SynapheiaMultifaceConnections.supports(state);
            var diagonalKey=new OverlayKey(sourceOverlay.rule().id()+"|diagonal_trim",face,whole);
            if(partialSource || selectedOverlays.putIfAbsent(diagonalKey,overlay)==null) {
                var surfaces = trimNeighbours(neighbourCache, face, sourceOverlay.rule(), whole);
                var folded = trimFolds(neighbourCache, state, face, sourceOverlay.rule(), whole, surfaces);
                var fragments=SynapheiaDiagonalTrim.compose(face,whole,surfaces,folded);
                if(partialSource) fragments=SynapheiaDiagonalTrim.clipToSource(face,fragments,vertices);
                else if (isFullCube(state)) fragments = clipToVisibleCube(face, whole, surfaces, fragments);
                if(!fragments.isEmpty()) SynapheiaDiagonalTrim.emit(emitter,fragments,vertices,face,legacyInlay,
                        source.cullFace(),source.nominalFace(),source.tag(),overlay.material(),
                        SynapheiaService.sprites(snapshot,sourceOverlay.rule()).get(SynapheiaDiagonalTrim.EDGE_TILE),
                        state.getBlock() instanceof ShallowStairsBlockBase && sourceOverlay.cell() != null
                                ? InlaySubstrateTransport.ribbonRecord(sourceOverlay.substrateRecord(),
                                        sourceOverlay.cell().offsetY(face))
                                : sourceOverlay.substrateRecord());
            }
        }
        recordOverlaySelection(pos, face, sourceOverlay.rule(), overlay);
    }

    private static List<List<SynapheiaDiagonalTrim.Vertex>> clipToVisibleCube(Direction face,
            SynapheiaSlopeConnections.Surface whole, List<SynapheiaDiagonalTrim.PlacedSurface> surfaces,
            List<List<SynapheiaDiagonalTrim.Vertex>> fragments) {
        List<List<SynapheiaDiagonalTrim.Vertex>> exposed = null;
        for (var part : surfaces) {
            if (part.x() != 0 || part.y() != 0 || part.z() != 0) continue;
            if (part.surface() == whole) return fragments;
            if (exposed == null) exposed = new ArrayList<>();
            exposed.addAll(SynapheiaDiagonalTrim.clipToVisibleFace(face, fragments, part.surface()));
        }
        return exposed == null ? List.of() : exposed;
    }

    /** Reprojection must retain the invisible fourth corner used by Iris for triangle bounds. */
    static void restoreTriangleOverlayBounds(MutableQuadView quad) {
        for (int duplicate = 3; duplicate > 0; duplicate--) {
            for (int other = 0; other < duplicate; other++) {
                if (quad.x(duplicate) != quad.x(other) || quad.y(duplicate) != quad.y(other)
                        || quad.z(duplicate) != quad.z(other)) continue;
                float minU = Float.POSITIVE_INFINITY, minV = Float.POSITIVE_INFINITY;
                float maxU = Float.NEGATIVE_INFINITY, maxV = Float.NEGATIVE_INFINITY;
                float sumU = 0, sumV = 0;
                for (int i = 0; i < 4; i++) {
                    if (i == duplicate) continue;
                    float u = quad.u(i), v = quad.v(i);
                    minU = Math.min(minU, u); maxU = Math.max(maxU, u);
                    minV = Math.min(minV, v); maxV = Math.max(maxV, v);
                    sumU += u; sumV += v;
                }
                float u = 2 * (minU + maxU) - sumU;
                float v = 2 * (minV + maxV) - sumV;
                // Never manufacture a coordinate outside this atlas tile.
                if (u >= 0 && u <= 1 && v >= 0 && v <= 1) quad.uv(duplicate, u, v);
                return;
            }
        }
    }

    private OverlayTile selectOverlay(SynapheiaNeighbourCache neighbourCache,
                                      Map<OverlayKey, OverlayTile> selectedOverlays,
                                      BlockState state,
                                      Direction face,
                                      SynapheiaManifest.Rule rule) {
        return selectOverlay(neighbourCache, selectedOverlays, state, face, rule, null);
    }

    private OverlayTile selectOverlay(SynapheiaNeighbourCache neighbourCache,
                                      Map<OverlayKey, OverlayTile> selectedOverlays,
                                      BlockState state,
                                      Direction face,
                                      SynapheiaManifest.Rule rule,
                                      List<SpiralStairCtmGeometry.Vertex> slopeSurface) {
        return selectOverlay(neighbourCache, selectedOverlays, state, face, rule, slopeSurface, null);
    }

    private OverlayTile selectOverlay(SynapheiaNeighbourCache neighbourCache,
                                      Map<OverlayKey, OverlayTile> selectedOverlays,
                                      BlockState state,
                                      Direction face,
                                      SynapheiaManifest.Rule rule,
                                      List<SpiralStairCtmGeometry.Vertex> slopeSurface,
                                      SynapheiaCellGeometry.Cell cell) {
        boolean cubePlane = isFullStairBoundaryFace(state, face, slopeSurface);
        return selectOverlay(neighbourCache, selectedOverlays, state, face, rule, slopeSurface, cell, cubePlane);
    }

    private OverlayTile selectOverlay(SynapheiaNeighbourCache neighbourCache,
                                      Map<OverlayKey, OverlayTile> selectedOverlays,
                                      BlockState state,
                                      Direction face,
                                      SynapheiaManifest.Rule rule,
                                      List<SpiralStairCtmGeometry.Vertex> slopeSurface,
                                      SynapheiaCellGeometry.Cell cell,
                                      boolean cubePlane) {
        SynapheiaSlopeConnections.Surface connectionSurface=null;
        SynapheiaSlopeConnections.Surface stairTrimSurface=null;
        boolean stairTrimChecked=false;
        Object cacheSurface=slopeSurface;
        if (slopeSurface!=null) {
            var source=SynapheiaSlopeConnections.surface(slopeSurface);
            var family=ErydonSlopeModelClassifier.familyForId(Registries.BLOCK.getId(state.getBlock()));
            connectionSurface = family == ErydonSlopeModelClassifier.Family.NONE
                    ? SynapheiaMultifaceConnections.completeUnderside(state, face, source)
                    : SynapheiaSlopeConnections.wholeFace(state,family,face,source);
            if (connectionSurface!=source) cacheSurface=connectionSurface;
            if (SynapheiaMultifaceConnections.supportsTrimStair(state)) {
                stairTrimChecked=true;
                if(SynapheiaDiagonalTrim.supportsRule(blockId,rule,face)) {
                    var candidate=SynapheiaMultifaceConnections.trimCellSurface(state,face,source);
                    if(candidate!=null) {
                        var cached=selectedOverlays.get(new OverlayKey(rule.id(),face,candidate));
                        if(cached!=null && cached.trimSurface()!=null) return cached;
                    }
                }
                stairTrimSurface=physicalTrimSurface(neighbourCache,state,face,rule,slopeSurface);
                if (stairTrimSurface!=null) cacheSurface=stairTrimSurface;
            }
        }
        // Equal fragment positions can come from a full authored face or a
        // genuinely partial tread; their connection policies must not alias.
        OverlayKey key = new OverlayKey(rule.id(), face,
                cubePlane ? new CubePlaneSurface(cacheSurface) : cacheSurface);
        OverlayTile selected = selectedOverlays.get(key);
        if (selected != null) {
            return selected;
        }
        List<Sprite> sprites = SynapheiaService.sprites(snapshot, rule);
        if (sprites == null || sprites.size() != 47) {
            throw new IllegalStateException("Synapheia overlay sprites are unavailable for " + rule.resourceId() + ".");
        }
        if (neighbourCache == null) {
            throw new IllegalStateException("Synapheia overlay neighbour cache is unavailable.");
        }
        // A rectangular CTM corner cannot describe a triangular outer boundary. Keep
        // this source's world-phased substrate and draw its physical perimeter separately.
        // The physical perimeter owns these borders, so its ordinary mask would be discarded.
        var trimSurface = stairTrimChecked ? stairTrimSurface
                : physicalTrimSurface(neighbourCache, state, face, rule, slopeSurface);
        int mask = trimSurface != null ? 255
                : connectionSurface == null ? connectionMask(neighbourCache, state, face, rule)
                : cubePlane ? surfaceConnectionMask(neighbourCache, state, face, rule,
                        connectionSurface, SLOPE_SURFACES)
                : surfaceConnectionMask(neighbourCache, state, face, rule, connectionSurface, cell);
        int tileIndex = connectedTileIndex(mask);
        RenderMaterial material = overlayMaterial(
                state.getLuminance() == 0, rule.overlayLayer());
        selected = new OverlayTile(sprites.get(tileIndex), material, tileIndex, mask, trimSurface);
        selectedOverlays.put(key, selected);
        return selected;
    }

    private SynapheiaSlopeConnections.Surface physicalTrimSurface(SynapheiaNeighbourCache cache,
            BlockState state,Direction face,SynapheiaManifest.Rule rule,
            List<SpiralStairCtmGeometry.Vertex> source) {
        if (!SynapheiaDiagonalTrim.supportsPerimeter(blockId, rule)) return null;
        boolean horizontal = face.getAxis() == Direction.Axis.Y;
        boolean stair = SynapheiaMultifaceConnections.supportsTrimStair(state);
        var raw = source == null ? null : SynapheiaSlopeConnections.surface(source);
        if (!horizontal && SynapheiaDiagonalTrim.eligible(blockId, rule, face) && raw != null) {
            if(!raw.onBoundary(face)) return null;
            return SynapheiaSlopeConnections.wholeFace(state,ErydonSlopeModelClassifier.familyForId(blockId),face,raw);
        }
        if (horizontal && stair && raw != null
                && !SynapheiaTrimHinges.edges(cache, state, face, rule, List.of(raw), SLOPE_SURFACES).isEmpty()) return raw;

        if (horizontal && stair && raw != null && SynapheiaTrimHinges.tread(state, face)) {
            var tread = SynapheiaMultifaceConnections.containingFace(face, raw,
                    SynapheiaMultifaceConnections.perimeterSurfaces(state));
            if (tread != null && !SynapheiaMultifaceConnections.hasUnitFaceSpans(tread)
                    && SynapheiaInlayStairConnections.visibleParts(cache, blockId, rule, tread, 0, 0, 0,
                    SLOPE_SURFACES).contains(tread)) return tread;
        }

        var partial = partialCubeFacePerimeter(cache, state, face, rule, raw);
        if (partial != null) return partial;
        if (!stair && isFullCube(state) && hasExposedStepWall(cache, state, face, rule)) {
            return SynapheiaSlopeConnections.cubeFace(face);
        }
        boolean endOfStair = stair && !horizontal
                && (face.getAxis() == state.get(StairsBlock.FACING).getAxis() || (raw != null && !raw.onBoundary(face)));
        boolean planarStair = raw != null && !endOfStair && !horizontal && SynapheiaTrimHinges.standardTrimStair(state)
                && SynapheiaTrimHinges.usesPlanarStepFaces(cache, state, blockId, rule, 0, 0, 0);
        if (raw != null && (endOfStair || planarStair || state.getBlock() instanceof LayerMultifaceBlock)
                && (!raw.onBoundary(face) || SynapheiaMultifaceConnections.fullBoundarySurface(state, face) == null)) {
            var band = SynapheiaMultifaceConnections.containingFace(face, raw,
                    SynapheiaMultifaceConnections.perimeterSurfaces(state));
            if (band != null && !SynapheiaMultifaceConnections.hasUnitFaceSpans(band)
                    && (!band.onBoundary(face) || (!foldsIntoRamp(cache, face, rule)
                    && visibleTrimSides(cache, state, face, rule, 0, 0, 0).contains(band)))) return band;
        }
        if (horizontal) return null;
        SynapheiaSlopeConnections.Surface target;
        if(stair) {
            if(raw==null) return null;
            target=SynapheiaMultifaceConnections.trimCellSurface(state,face,raw);
            if(target==null) return null;
        } else {
            if(!isFullCube(state)) return null;
            target=SynapheiaSlopeConnections.cubeFace(face);
        }
        // A stair side uses all of its convex exterior patches as one perimeter.
        // Only a real exposed join to a supported ramp or shallow flight activates it.
        // Each emission target stays within one texture cell for substrate/POM phase.
        var own=stair ? visibleTrimSides(cache,state,face,rule,0,0,0) : List.<SynapheiaSlopeConnections.Surface>of();
        for(int s=-1;s<=1;s++) for(int y=-1;y<=1;y++) {
            if(s==0 && y==0) continue;
            int dx=face.getAxis()==Direction.Axis.Z?s:0,dz=face.getAxis()==Direction.Axis.X?s:0;
            BlockState neighbour=cache.get(dx,y,dz);
            Identifier id=Registries.BLOCK.getId(neighbour.getBlock());
            Direction offset = dx != 0 ? (dx > 0 ? Direction.EAST : Direction.WEST)
                    : dz != 0 ? (dz > 0 ? Direction.SOUTH : Direction.NORTH) : null;
            boolean flight = stair && offset != null
                    && SynapheiaInlayStairConnections.joinsShallowFlight(state, neighbour, offset, y, rule);
            if((!flight && !SynapheiaDiagonalTrim.eligible(id,rule,face))
                    || !overlayBlocksConnect(rule,blockId,id)) continue;
            for(var side:visibleTrimSides(cache,neighbour,face,rule,dx,y,dz)) {
                var placed=new SynapheiaDiagonalTrim.PlacedSurface(side,dx,y,dz);
                if(!stair && SynapheiaDiagonalTrim.affects(face,target,placed)) return target;
                if(stair) for(var part:own)
                    if(SynapheiaDiagonalTrim.touches(face,part,placed)) return target;
            }
        }
        return null;
    }

    /** A partial contact needs the exposed outline of both coplanar faces, in any cardinal plane. */
    private SynapheiaSlopeConnections.Surface partialCubeFacePerimeter(SynapheiaNeighbourCache cache,
            BlockState state, Direction face, SynapheiaManifest.Rule rule, SynapheiaSlopeConnections.Surface source) {
        boolean cube = isFullCube(state);
        if (!cube && (!hasPartialTrimFaces(state) || source == null || !source.onBoundary(face))) return null;
        var unit = SynapheiaSlopeConnections.cubeFace(face);
        for (int index = 0; index < 4; index++) {
            Offset offset = tangentOffset(face, index);
            int x = offset.x(), y = offset.y(), z = offset.z();
            BlockState other = cache.get(x, y, z);
            if (!(cube ? hasPartialTrimFaces(other) : isFullCube(other))
                    || !overlayBlocksConnect(rule, blockId, Registries.BLOCK.getId(other.getBlock()))) continue;

            var partialFaces = visibleTrimSides(cache, cube ? other : state, face, rule,
                    cube ? x : 0, cube ? y : 0, cube ? z : 0);
            int dx = cube ? x : -x, dy = cube ? y : -y, dz = cube ? z : -z;
            var edge = unit.boundary(new Offset(dx, dy, dz));
            if (partialFaces.stream().noneMatch(part -> SynapheiaMultifaceConnections.hasPerimeterThickness(part)
                    && part.meets(edge, dx, dy, dz)) || SynapheiaMultifaceConnections.coversEdge(
                    face, unit, partialFaces, edge, dx, dy, dz, rule.faces())) continue;
            if (cube) return unit;
            var part = SynapheiaMultifaceConnections.containingFace(face, source, partialFaces);
            if (part != null) return part;
        }
        return null;
    }

    private static boolean hasPartialTrimFaces(BlockState state) {
        return state.getBlock() instanceof LayerMultifaceBlock || SynapheiaMultifaceConnections.supportsTrimStair(state);
    }

    private boolean hasExposedStepWall(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                       SynapheiaManifest.Rule rule) {
        BlockState neighbour = cache.get(face.getOffsetX(), face.getOffsetY(), face.getOffsetZ());
        if (!SynapheiaTrimHinges.standardTrimStair(neighbour)
                || !overlayBlocksConnect(rule, blockId, Registries.BLOCK.getId(neighbour.getBlock()))) return false;
        var whole = SynapheiaSlopeConnections.cubeFace(face);
        for (var part : visibleTrimSides(cache, state, face, rule, 0, 0, 0)) {
            if (part != whole && SynapheiaMultifaceConnections.hasPerimeterThickness(part)) return true;
        }
        return false;
    }

    private boolean foldsIntoRamp(SynapheiaNeighbourCache cache, Direction face, SynapheiaManifest.Rule rule) {
        BlockState across = cache.get(face.getOffsetX(), face.getOffsetY(), face.getOffsetZ());
        Identifier id = Registries.BLOCK.getId(across.getBlock());
        return ErydonSlopeModelClassifier.familyForId(id) != ErydonSlopeModelClassifier.Family.NONE
                && overlayBlocksConnect(rule, blockId, id);
    }

    private List<SynapheiaSlopeConnections.Edge> trimFolds(SynapheiaNeighbourCache cache, BlockState state,
            Direction face, SynapheiaManifest.Rule rule, SynapheiaSlopeConnections.Surface current,
            List<SynapheiaDiagonalTrim.PlacedSurface> surfaces) {
        List<SynapheiaSlopeConnections.Edge> folds = new ArrayList<>(SynapheiaTrimHinges.edges(
                cache, state, face, rule, List.of(current), SLOPE_SURFACES));
        for (var placed : surfaces) {
            if (!SynapheiaDiagonalTrim.samePlane(face, current, placed)) continue;
            BlockState owner = cache.get(placed.x(), placed.y(), placed.z());
            SynapheiaTrimHinges.addStepEdges(folds, cache, owner, rule, placed, SLOPE_SURFACES);
        }
        return folds;
    }

    private List<SynapheiaDiagonalTrim.PlacedSurface> trimNeighbours(SynapheiaNeighbourCache cache,
            Direction face, SynapheiaManifest.Rule rule, SynapheiaSlopeConnections.Surface current) {
        List<SynapheiaDiagonalTrim.PlacedSurface> result=new ArrayList<>();
        if (face.getAxis() == Direction.Axis.Y) {
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                BlockState neighbour = cache.get(x, 0, z);
                if (!overlayBlocksConnect(rule, blockId, Registries.BLOCK.getId(neighbour.getBlock()))) continue;
                var parts = current.onBoundary(face) ? visibleTrimSides(cache, neighbour, face, rule, x, 0, z)
                        : hasPartialTrimFaces(neighbour)
                        ? SynapheiaMultifaceConnections.surfaces(neighbour) : List.<SynapheiaSlopeConnections.Surface>of();
                for (var part : parts) {
                    if (part.face != face || Math.abs(part.points[0].y() - current.points[0].y()) > UNIT_EPSILON) continue;
                    result.add(new SynapheiaDiagonalTrim.PlacedSurface(part, x, 0, z));
                }
            }
            return result;
        }
        for(int s=-1;s<=1;s++) for(int y=-1;y<=1;y++) {
            int dx=face.getAxis()==Direction.Axis.Z?s:0,dz=face.getAxis()==Direction.Axis.X?s:0;
            BlockState neighbour=cache.get(dx,y,dz);
            Identifier id=Registries.BLOCK.getId(neighbour.getBlock());
            if(!overlayBlocksConnect(rule,blockId,id)) continue;
            var parts = current.onBoundary(face) ? visibleTrimSides(cache, neighbour, face, rule, dx, y, dz)
                    : hasPartialTrimFaces(neighbour)
                    ? SynapheiaMultifaceConnections.perimeterSurfaces(neighbour) : List.<SynapheiaSlopeConnections.Surface>of();
            for (var side : parts) if (side.face == face)
                result.add(new SynapheiaDiagonalTrim.PlacedSurface(side, dx, y, dz));
        }
        return result;
    }

    private List<SynapheiaSlopeConnections.Surface> visibleTrimSides(SynapheiaNeighbourCache cache,
            BlockState state,Direction face,SynapheiaManifest.Rule rule,int dx,int dy,int dz) {
        List<SynapheiaSlopeConnections.Surface> sides=new ArrayList<>();
        Identifier id=Registries.BLOCK.getId(state.getBlock());
        if(isFullCube(state)) sides.add(SynapheiaSlopeConnections.cubeFace(face));
        else if(hasPartialTrimFaces(state)) {
            for(var part:SynapheiaMultifaceConnections.surfaces(state))
                if(onTrimSide(part,face)) sides.add(part);
        } else if(SynapheiaDiagonalTrim.eligible(id,rule,face)) {
            var side=trimBoundary(state,ErydonSlopeModelClassifier.familyForId(id),face);
            if(side!=null) sides.add(side);
        }
        if(sides.isEmpty() || !rule.innerSeams()) return sides;
        if(!SynapheiaSlopeConnections.faceVisibilityInCache(dx,dy,dz,face)) return List.of();
        List<SynapheiaSlopeConnections.Surface> visible = new ArrayList<>();
        for (var side : sides) visible.addAll(SynapheiaInlayStairConnections.visibleParts(
                cache, blockId, rule, side, dx, dy, dz, SLOPE_SURFACES));
        return visible;
    }

    private static boolean onTrimSide(SynapheiaSlopeConnections.Surface surface,Direction face) {
        if(surface.face!=face) return false;
        float plane=face.getDirection()==Direction.AxisDirection.POSITIVE?1:0;
        for(var p:surface.points) {
            float coordinate=switch(face.getAxis()) {case X->p.x();case Y->p.y();case Z->p.z();};
            if(Math.abs(coordinate-plane)>.000001F) return false;
        }
        return true;
    }

    private static SynapheiaSlopeConnections.Surface trimBoundary(BlockState state,
            ErydonSlopeModelClassifier.Family family,Direction face) {
        var surfaces=SynapheiaSlopeConnections.surfaces(state,family);
        for(int index=surfaces.size()-1;index>=0;index--)
            if(surfaces.get(index).onBoundary(face)) return surfaces.get(index);
        return null;
    }

    private static int surfaceConnectionMask(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                             SynapheiaManifest.Rule rule,
                                             SynapheiaSlopeConnections.Surface source) {
        return surfaceConnectionMask(cache, state, face, rule, source, SLOPE_SURFACES);
    }

    private static int surfaceConnectionMask(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                             SynapheiaManifest.Rule rule,
                                             SynapheiaSlopeConnections.Surface source,
                                             SynapheiaCellGeometry.Cell cell) {
        return SynapheiaMultifaceConnections.supportsInlayStair(state)
                ? SynapheiaInlayStairConnections.mask(cache, state, face, rule, source, cell, SLOPE_SURFACES)
                : surfaceConnectionMask(cache, state, face, rule, source, SLOPE_SURFACES);
    }

    static int surfaceConnectionMask(SynapheiaNeighbourCache cache, BlockState state, Direction face,
                                     SynapheiaManifest.Rule rule,
                                     SynapheiaSlopeConnections.Surface source,
                                     BiFunction<BlockState, ErydonSlopeModelClassifier.Family,
                                             List<SynapheiaSlopeConnections.Surface>> slopeSurfaces) {
        Identifier sourceId = Registries.BLOCK.getId(state.getBlock());
        return SynapheiaSlopeConnections.mask(face, source, (dx, dy, dz, edge) -> {
            BlockState neighbour = cache.get(dx, dy, dz);
            Identifier neighbourId = Registries.BLOCK.getId(neighbour.getBlock());
            if (!overlayBlocksConnect(rule, sourceId, neighbourId)) return false;
            if (SynapheiaMultifaceConnections.supports(neighbour)) {
                return rule.faces().contains(face)
                        && SynapheiaMultifaceConnections.coversEdge(face, source,
                                SynapheiaMultifaceConnections.surfaces(neighbour), edge, dx, dy, dz, rule.faces())
                        && surfaceEdgeVisible(cache, sourceId, dx, dy, dz, face, rule, edge);
            }
            var family = ErydonSlopeModelClassifier.familyForId(neighbourId);
            if (family == ErydonSlopeModelClassifier.Family.NONE) {
                if (isFullCube(neighbour)) {
                    int joiningFaces = SynapheiaSlopeConnections.cubeJoinFaces(
                            face, source, edge, dx, dy, dz);
                    while (joiningFaces != 0) {
                        int index = Integer.numberOfTrailingZeros(joiningFaces);
                        joiningFaces &= joiningFaces - 1;
                        Direction joiningFace = Direction.byId(index);
                        // A folded ramp meets a differently oriented cube face. Test
                        // that face's visibility, rather than the ramp's UV projection.
                        if (rule.faces().contains(joiningFace)
                                && surfaceEdgeVisible(cache, sourceId, dx, dy, dz, joiningFace, rule, edge)) return true;
                    }
                    return false;
                }
                // Preserve ordinary flat-face connections at the same projected level.
                return dx * face.getOffsetX() + dy * face.getOffsetY() + dz * face.getOffsetZ() == 0
                        && connects(cache, sourceId, dx, dy, dz, face, rule);
            }
            for (var surface : slopeSurfaces.apply(neighbour, family)) {
                if (surface.face == null || !rule.faces().contains(surface.face)) continue;
                if (!SynapheiaSlopeConnections.surfacesJoin(face, source, surface, edge, dx, dy, dz)) continue;
                // The cell above a hypotenuse can touch its endpoint without
                // covering the tilted face. Axis-face occlusion applies only
                // to faces that actually lie on that cell boundary.
                if (!surface.onBoundary(surface.face)
                        || connects(cache, sourceId, dx, dy, dz, surface.face, rule)) return true;
            }
            return false;
        });
    }

    private static boolean surfaceEdgeVisible(SynapheiaNeighbourCache cache, Identifier sourceId,
                                              int dx, int dy, int dz, Direction face,
                                              SynapheiaManifest.Rule rule,
                                              SynapheiaSlopeConnections.Edge edge) {
        if (!rule.innerSeams()) return true;
        float boundary = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        int normalOffset = switch (face.getAxis()) {
            case X -> dx; case Y -> dy; case Z -> dz;
        };
        float first = switch (face.getAxis()) {
            case X -> edge.a().x(); case Y -> edge.a().y(); case Z -> edge.a().z();
        };
        float second = switch (face.getAxis()) {
            case X -> edge.b().x(); case Y -> edge.b().y(); case Z -> edge.b().z();
        };
        // An adjacent cell cannot hide a face inset inside its owner's cell.
        if (Math.abs(first - normalOffset - boundary) > UNIT_EPSILON
                || Math.abs(second - normalOffset - boundary) > UNIT_EPSILON) return true;
        if (!SynapheiaSlopeConnections.faceVisibilityInCache(dx, dy, dz, face)) return false;
        int sx = dx + face.getOffsetX(), sy = dy + face.getOffsetY(), sz = dz + face.getOffsetZ();
        BlockState seam = cache.get(sx, sy, sz);
        if (!overlayBlocksConnect(rule, sourceId, Registries.BLOCK.getId(seam.getBlock()))) return true;
        return SynapheiaMultifaceConnections.supports(seam)
                && !SynapheiaMultifaceConnections.occludesEdge(seam, edge, sx, sy, sz, face);
    }

    private static boolean isFullCube(BlockState state) {
        return state.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
    }

    private void recordOverlaySelection(BlockPos pos,
                                        Direction face,
                                        SynapheiaManifest.Rule rule,
                                        OverlayTile overlay) {
        if (SynapheiaMetrics.enabled()) {
            SynapheiaMetrics.event("tile_selected", SynapheiaMode.SYNAPHEIA, snapshot.generation(), fields(
                    "stage", "overlay_ctm", "rule_id", rule.id(), "tile_index", overlay.tileIndex(),
                    "connection_mask", overlay.connectionMask(), "face_direction", face.getName(),
                    "block_pos", List.of(pos.getX(), pos.getY(), pos.getZ())
            ));
        }
    }

    static int connectionMask(SynapheiaNeighbourCache neighbourCache,
                              BlockState state,
                              Direction face,
                              SynapheiaManifest.Rule rule) {
        // Resolve the other end of a ramp-to-cube join through the same physical edge test.
        if (isFullCube(state)) {
            return surfaceConnectionMask(neighbourCache, state, face, rule,
                    SynapheiaSlopeConnections.cubeFace(face));
        }
        Offset[] directions = FACE_TANGENT_OFFSETS[face.ordinal()];
        Identifier sourceBlockId = Registries.BLOCK.getId(state.getBlock());
        int mask = 0;
        for (int index = 0; index < 4; index++) {
            Offset direction = directions[index];
            if (connects(neighbourCache, sourceBlockId,
                    direction.x(), direction.y(), direction.z(), face, rule)) {
                mask |= 1 << (index * 2);
            }
        }
        for (int index = 0; index < 4; index++) {
            int next = (index + 1) & 3;
            int firstBit = 1 << (index * 2);
            int nextBit = 1 << (next * 2);
            Offset first = directions[index];
            Offset second = directions[next];
            if ((mask & firstBit) != 0 && (mask & nextBit) != 0 && connects(
                    neighbourCache, sourceBlockId,
                    first.x() + second.x(), first.y() + second.y(), first.z() + second.z(),
                    face, rule)) {
                mask |= 1 << (index * 2 + 1);
            }
        }
        return mask;
    }

    private static boolean connects(SynapheiaNeighbourCache neighbourCache,
                                    Identifier sourceBlockId,
                                    int dx,
                                    int dy,
                                    int dz,
                                    Direction face,
                                    SynapheiaManifest.Rule rule) {
        Identifier neighbourBlockId = Registries.BLOCK.getId(
                neighbourCache.get(dx, dy, dz).getBlock());
        if (!overlayBlocksConnect(rule, sourceBlockId, neighbourBlockId)) {
            return false;
        }
        if (!rule.innerSeams()) {
            return true;
        }
        if (!SynapheiaSlopeConnections.faceVisibilityInCache(dx, dy, dz, face)) return false;
        Identifier seamBlockId = Registries.BLOCK.getId(neighbourCache.get(
                dx + face.getOffsetX(), dy + face.getOffsetY(), dz + face.getOffsetZ()
        ).getBlock());
        return overlayNeighbourVisible(rule,sourceBlockId,neighbourBlockId,seamBlockId);
    }

    static boolean overlayNeighbourVisible(SynapheiaManifest.Rule rule,Identifier source,
                                           Identifier neighbour,Identifier seam) {
        return overlayBlocksConnect(rule,source,neighbour)
                && (!rule.innerSeams() || !overlayBlocksConnect(rule,source,seam));
    }

    static boolean overlayBlocksConnect(SynapheiaManifest.Rule rule,
                                        Identifier sourceBlockId,
                                        Identifier neighbourBlockId) {
        if (sourceBlockId == null || neighbourBlockId == null) {
            return false;
        }
        return rule.overlayConnection() == SynapheiaManifest.OverlayConnection.RULE
                ? rule.blocks().contains(neighbourBlockId)
                    || SynapheiaService.current().alsoConnectsOverlay(rule, neighbourBlockId)
                : sourceBlockId.equals(neighbourBlockId);
    }

    static SynapheiaNeighbourCache createNeighbourCache(boolean overlayCapable,
                                                        BlockRenderView view,
                                                        BlockPos pos) {
        return overlayCapable ? new SynapheiaNeighbourCache(view, pos) : null;
    }

    static Offset tangentOffset(Direction face, int index) {
        return FACE_TANGENT_OFFSETS[face.ordinal()][index];
    }

    private static Offset[][] createFaceTangentOffsets() {
        Direction[] faces = Direction.values();
        Offset[][] offsets = new Offset[faces.length][4];
        for (Direction face : faces) {
            Direction vertical = face == Direction.UP ? Direction.NORTH
                    : face == Direction.DOWN ? Direction.SOUTH : Direction.UP;
            Direction horizontal = face.getDirection() == Direction.AxisDirection.NEGATIVE
                    ? vertical.rotateClockwise(face.getAxis())
                    : vertical.rotateCounterclockwise(face.getAxis());
            offsets[face.ordinal()] = new Offset[]{
                    Offset.from(horizontal), Offset.from(vertical.getOpposite()),
                    Offset.from(horizontal.getOpposite()), Offset.from(vertical)
            };
        }
        return offsets;
    }

    /** Native cuboids may split a full back into separate base/tread quads. */
    static boolean isFullStairBoundaryFace(BlockState state, Direction face,
                                            List<SpiralStairCtmGeometry.Vertex> vertices) {
        if (!SynapheiaMultifaceConnections.supportsInlayStair(state) || vertices == null || vertices.size() != 4
                || SynapheiaMultifaceConnections.fullBoundarySurface(state, face) == null) return false;
        float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        for (var p : vertices) {
            float normal = switch (face.getAxis()) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); };
            if (!Float.isFinite(p.x()) || !Float.isFinite(p.y()) || !Float.isFinite(p.z())
                    || Math.abs(normal - plane) > .000001F
                    || p.x() < -.000001F || p.x() > 1.000001F
                    || p.y() < -.000001F || p.y() > 1.000001F
                    || p.z() < -.000001F || p.z() > 1.000001F) return false;
        }
        return true;
    }

    /** Exact authored boundary square; test the source before any neighbour cuts. */
    static boolean isFullBoundaryFace(Direction face, List<SpiralStairCtmGeometry.Vertex> vertices) {
        if (face == null || vertices == null || vertices.size() != 4) return false;
        float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        int corners = 0;
        for (var p : vertices) {
            float normal = switch (face.getAxis()) { case X -> p.x(); case Y -> p.y(); case Z -> p.z(); };
            if (!Float.isFinite(normal) || Math.abs(normal - plane) > .000001F) return false;
            float s = face.getAxis() == Direction.Axis.X ? p.z() : p.x();
            float t = face.getAxis() == Direction.Axis.Y ? p.z() : p.y();
            int first = Math.abs(s) <= .000001F ? 0 : Math.abs(s - 1) <= .000001F ? 1 : -1;
            int second = Math.abs(t) <= .000001F ? 0 : Math.abs(t - 1) <= .000001F ? 1 : -1;
            if (first < 0 || second < 0) return false;
            corners |= 1 << (first | second << 1);
        }
        return corners == 15;
    }

    private static boolean isUnitSquare(QuadView quad) {
        Direction face = quad.lightFace();
        if (face == null) {
            return false;
        }
        for (int vertex = 0; vertex < 4; vertex++) {
            float first;
            float second;
            switch (face.getAxis()) {
                case X -> { first = quad.y(vertex); second = quad.z(vertex); }
                case Y -> { first = quad.x(vertex); second = quad.z(vertex); }
                case Z -> { first = quad.y(vertex); second = quad.x(vertex); }
                default -> throw new IllegalStateException("Unexpected face axis.");
            }
            if (!unitBoundary(first) || !unitBoundary(second)) {
                return false;
            }
        }
        return true;
    }

    private static boolean unitBoundary(float value) {
        return Math.abs(value) < UNIT_EPSILON || Math.abs(value - 1.0F) < UNIT_EPSILON;
    }

    private static SpriteFinder spriteFinder() {
        SpriteFinder current = spriteFinder;
        if (current == null) {
            current = SpriteFinder.get(MinecraftClient.getInstance().getBakedModelManager()
                    .getAtlas(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE));
            spriteFinder = current;
        }
        return current;
    }

    /** Compatibility only for the original alpha-cut inlay and its continuous stone backing. */
    static void offsetPolishedOverlay(MutableQuadView quad, Direction face, boolean highPolish) {
        if (!highPolish) return;
        float offset = 1.0F / 1024.0F;
        for (int i = 0; i < 4; i++) {
            quad.pos(i, quad.x(i) + face.getOffsetX() * offset,
                    quad.y(i) + face.getOffsetY() * offset, quad.z(i) + face.getOffsetZ() * offset);
        }
    }

    static void offsetSourceOverlay(MutableQuadView quad, Direction face, boolean highPolish, int substrateRecord) {
        if (substrateRecord < 0) {
            offsetPolishedOverlay(quad, face, highPolish);
            return;
        }
        float ax = quad.x(1) - quad.x(0), ay = quad.y(1) - quad.y(0), az = quad.z(1) - quad.z(0);
        float nx = 0, ny = 0, nz = 0, lengthSquared = 0;
        for (int third = 2; third < 4 && lengthSquared < 1.0e-12F; third++) {
            float bx = quad.x(third) - quad.x(0), by = quad.y(third) - quad.y(0), bz = quad.z(third) - quad.z(0);
            nx = ay * bz - az * by;
            ny = az * bx - ax * bz;
            nz = ax * by - ay * bx;
            lengthSquared = nx * nx + ny * ny + nz * nz;
        }
        if (!(lengthSquared > 1.0e-12F) || !Float.isFinite(lengthSquared)) {
            offsetPolishedOverlay(quad, face, true);
            return;
        }
        float sign = nx * face.getOffsetX() + ny * face.getOffsetY() + nz * face.getOffsetZ() < 0 ? -1 : 1;
        float scale = sign / (1024.0F * (float) Math.sqrt(lengthSquared));
        for (int i = 0; i < 4; i++) {
            quad.pos(i, quad.x(i) + nx * scale, quad.y(i) + ny * scale, quad.z(i) + nz * scale);
        }
    }

    private static RenderMaterial overlayMaterial(boolean ambientOcclusion,
                                                  SynapheiaManifest.OverlayLayer layer) {
        int materialIndex = layer.ordinal() * 2 + (ambientOcclusion ? 1 : 0);
        RenderMaterial current = OVERLAY_MATERIALS.get(materialIndex);
        if (current != null) {
            return current;
        }
        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) {
            throw new IllegalStateException("Synapheia requires the Fabric renderer API.");
        }
        synchronized (MATERIAL_LOCK) {
            current = OVERLAY_MATERIALS.get(materialIndex);
            if (current == null) {
                current = renderer.materialFinder().clear()
                        .blendMode(overlayBlendMode(layer))
                        .ambientOcclusion(ambientOcclusion ? TriState.TRUE : TriState.FALSE)
                        .find();
                OVERLAY_MATERIALS.set(materialIndex, current);
            }
        }
        return current;
    }

    private static void assignOverlayUvs(MutableQuadView quad, Sprite sprite) {
        float delta = sprite.getAnimationFrameDelta();
        float centerU = (sprite.getMinU() + sprite.getMaxU()) * 0.5F;
        float centerV = (sprite.getMinV() + sprite.getMaxV()) * 0.5F;
        float minU = net.minecraft.util.math.MathHelper.lerp(delta, sprite.getMinU(), centerU);
        float maxU = net.minecraft.util.math.MathHelper.lerp(delta, sprite.getMaxU(), centerU);
        float minV = net.minecraft.util.math.MathHelper.lerp(delta, sprite.getMinV(), centerV);
        float maxV = net.minecraft.util.math.MathHelper.lerp(delta, sprite.getMaxV(), centerV);
        quad.uv(0, minU, minV);
        quad.uv(1, minU, maxV);
        quad.uv(2, maxU, maxV);
        quad.uv(3, maxU, minV);
    }

    static BlendMode overlayBlendMode(SynapheiaManifest.OverlayLayer layer) {
        return switch (layer) {
            case CUTOUT_MIPPED -> BlendMode.CUTOUT_MIPPED;
            case CUTOUT -> BlendMode.CUTOUT;
        };
    }

    private static Map<String, Object> fields(Object... entries) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            fields.put((String) entries[index], entries[index + 1]);
        }
        return fields;
    }

    enum RepeatDisposition {
        STREAM_UNCHANGED(true),
        STREAM_SINGLE_CELL(true),
        CAPTURE_CROSS_CELL(false);

        private final boolean streamsOriginal;

        RepeatDisposition(boolean streamsOriginal) {
            this.streamsOriginal = streamsOriginal;
        }

        boolean streamsOriginal() {
            return streamsOriginal;
        }
    }

    static final class RenderCallState {
        private final boolean overlayCapable;
        private final boolean metricsEnabled;
        private List<CapturedQuad> crossCellQuads;
        private List<GroutQuad> groutQuads;
        private Map<OverlayKey, SynapheiaManifest.Rule> overlays;
        private List<SourceOverlay> sourceOverlays;
        private int inputSurfaceCount;
        private int streamedSurfaceCount;

        RenderCallState(boolean overlayCapable, boolean metricsEnabled) {
            this.overlayCapable = overlayCapable;
            this.metricsEnabled = metricsEnabled;
        }

        boolean tracksOverlays() {
            return overlayCapable;
        }

        void observeUnitOverlay(Direction face, SynapheiaManifest.Rule rule) {
            if (!overlayCapable
                    || rule.overlayShape() != SynapheiaManifest.OverlayShape.UNIT_FACE) {
                return;
            }
            if (overlays == null) {
                overlays = new LinkedHashMap<>();
            }
            overlays.putIfAbsent(new OverlayKey(rule.id(), face), rule);
        }

        void observeUnitOverlays(Direction face, List<SynapheiaManifest.Rule> matchingRules) {
            for (SynapheiaManifest.Rule rule : matchingRules) {
                observeUnitOverlay(face, rule);
            }
        }

        void captureSourceOverlay(SourceOverlay overlay) {
            if (!overlayCapable) {
                return;
            }
            if (sourceOverlays == null) {
                sourceOverlays = new ArrayList<>(1);
            }
            sourceOverlays.add(overlay);
        }

        boolean hasOverlayBookkeeping() {
            return overlays != null || sourceOverlays != null;
        }

        private boolean hasDeferredQuads() {
            return crossCellQuads != null || groutQuads != null || hasOverlayBookkeeping();
        }

        int overlayCount() {
            return (overlays == null ? 0 : overlays.size())
                    + (sourceOverlays == null ? 0 : sourceOverlays.size());
        }

        private Iterable<Map.Entry<OverlayKey, SynapheiaManifest.Rule>> overlayEntries() {
            return overlays == null ? List.of() : overlays.entrySet();
        }

        private Iterable<SourceOverlay> sourceOverlays() {
            return sourceOverlays == null ? List.of() : sourceOverlays;
        }

        private void captureCrossCell(CapturedQuad quad) {
            if (crossCellQuads == null) {
                crossCellQuads = new ArrayList<>(1);
            }
            crossCellQuads.add(quad);
        }

        private Iterable<CapturedQuad> crossCellQuads() {
            return crossCellQuads == null ? List.of() : crossCellQuads;
        }

        private void captureGrout(GroutQuad quad) {
            if (groutQuads == null) groutQuads = new ArrayList<>(6);
            groutQuads.add(quad);
        }

        private Iterable<GroutQuad> groutQuads() {
            return groutQuads == null ? List.of() : groutQuads;
        }

        private void recordInputSurface() {
            if (metricsEnabled) {
                inputSurfaceCount++;
            }
        }

        private void recordStreamedSurface() {
            if (metricsEnabled) {
                streamedSurfaceCount++;
            }
        }

        private int inputSurfaceCount() {
            return inputSurfaceCount;
        }

        private int streamedSurfaceCount() {
            return streamedSurfaceCount;
        }
    }

    private record CapturedQuad(Direction lightFace,
                                Direction nominalFace,
                                Direction cullFace,
                                RenderMaterial material,
                                int colorIndex,
                                int tag,
                                List<SpiralStairCtmGeometry.Vertex> vertices,
                                SynapheiaManifest.Rule repeatRule) {
    }

    private record GroutQuad(CapturedQuad source, Sprite sprite) { }

    private record CubePlaneSurface(Object surface) { }

    private record OverlayKey(String ruleId, Direction face, Object surface) {
        private OverlayKey(String ruleId, Direction face) { this(ruleId, face, null); }
    }

    private record SourceOverlay(CapturedQuad source,
                                 SynapheiaCellGeometry.Cell cell,
                                 SynapheiaManifest.Rule rule,
                                 int substrateRecord) {
    }

    private record OverlayTile(Sprite sprite,
                               RenderMaterial material,
                               int tileIndex,
                               int connectionMask,
                               SynapheiaSlopeConnections.Surface trimSurface) {
    }

    record Offset(int x, int y, int z) {
        private static Offset from(Direction direction) {
            return new Offset(direction.getOffsetX(), direction.getOffsetY(), direction.getOffsetZ());
        }
    }
}
