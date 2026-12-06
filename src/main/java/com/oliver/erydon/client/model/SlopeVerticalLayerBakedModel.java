package com.oliver.erydon.client.model;

import com.oliver.erydon.block.SlopeVerticalLayerBlock;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

final class SlopeVerticalLayerBakedModel extends ForwardingBakedModel {
    private static final SlopeVerticalLayerGeometry ITEM_SHAPE = SlopeVerticalLayerGeometry.of(Direction.NORTH, 1, 0);
    private final Sprite particle;
    private final ModelTransformation transformation;
    private final Map<SlopeVerticalLayerGeometry, BakedFaces> fallback = new ConcurrentHashMap<>();

    SlopeVerticalLayerBakedModel(BakedModel wrapped) {
        this.wrapped = wrapped;
        this.particle = wrapped.getParticleSprite();
        this.transformation = ErydonSlopeItemTransforms.forFamily(
                ErydonSlopeModelClassifier.Family.VERTICAL, wrapped.getTransformation());
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public ModelTransformation getTransformation() {
        return transformation;
    }

    @Override
    public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                               Supplier<Random> random, RenderContext context) {
        if (!(state.getBlock() instanceof SlopeVerticalLayerBlock)) {
            wrapped.emitBlockQuads(view, state, pos, random, context);
            return;
        }

        boolean occlusion = SlopeNeighbourOcclusion.push(view, state, pos, context);
        try {
            emit(SlopeVerticalLayerGeometry.of(state), ErydonCtmService.slopeSprites(state, pos, particle), context, true);
        } finally {
            if (occlusion) context.popTransform();
        }
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        emit(ITEM_SHAPE, face -> particle, context, false);
    }

    private static void emit(SlopeVerticalLayerGeometry geometry, ErydonCtmService.FaceSprites sprites,
                             RenderContext context, boolean placed) {
        var emitter = context.getEmitter();
        for (var quad : geometry.quads) {
            emitter.cullFace(placed ? quad.cullFace() : null);
            emitter.nominalFace(quad.face());
            emitter.color(-1, -1, -1, -1);
            for (int index = 0; index < 4; index++) {
                var cell = quad.vertex(index);
                var point = cell.vertex();
                emitter.pos(index, point.x(), point.y(), point.z());
                emitter.uv(index, cell.localS() * 16, cell.localT() * 16);
            }
            emitter.spriteBake(sprites.sprite(quad.face()), MutableQuadView.BAKE_ROTATE_NONE);
            emitter.emit();
        }
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (state != null && !(state.getBlock() instanceof SlopeVerticalLayerBlock)) {
            return wrapped.getQuads(state, face, random);
        }
        // Vanilla/Axiom fetches unculled faces and the six neighbour-culled buckets separately.
        var geometry = state == null ? ITEM_SHAPE : SlopeVerticalLayerGeometry.of(state);
        BakedFaces faces = fallback.computeIfAbsent(geometry, this::bakeFaces);
        return face == null ? faces.unculled : faces.culled.getOrDefault(face, List.of());
    }

    private BakedFaces bakeFaces(SlopeVerticalLayerGeometry geometry) {
        List<BakedQuad> unculled = new ArrayList<>();
        Map<Direction, List<BakedQuad>> culled = new EnumMap<>(Direction.class);
        for (var quad : geometry.quads) {
            int[] data = new int[32];
            for (int index = 0; index < 4; index++) {
                var cell = quad.vertex(index);
                var point = cell.vertex();
                int offset = index * 8;
                data[offset] = Float.floatToRawIntBits(point.x());
                data[offset + 1] = Float.floatToRawIntBits(point.y());
                data[offset + 2] = Float.floatToRawIntBits(point.z());
                data[offset + 3] = -1;
                data[offset + 4] = Float.floatToRawIntBits(particle.getFrameU(cell.localS() * 16));
                data[offset + 5] = Float.floatToRawIntBits(particle.getFrameV(cell.localT() * 16));
            }
            BakedQuad baked = new BakedQuad(data, -1, quad.face(), particle, true);
            if (quad.cullFace() == null) unculled.add(baked);
            else culled.computeIfAbsent(quad.cullFace(), face -> new ArrayList<>()).add(baked);
        }
        culled.replaceAll((face, quads) -> List.copyOf(quads));
        return new BakedFaces(List.copyOf(unculled), Map.copyOf(culled));
    }

    private record BakedFaces(List<BakedQuad> unculled, Map<Direction, List<BakedQuad>> culled) {
    }
}
