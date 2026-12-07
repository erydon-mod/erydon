package com.oliver.erydon.client.model;

import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronLayout;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

/** Replays immutable cell-owned meshes; no geometry calculation on chunk rebuilds. */
public final class EktabronBakedModel implements BakedModel, FabricBakedModel {
    private static final ThreadLocal<BlockPos.Mutable> NEIGHBOUR_CURSOR = ThreadLocal.withInitial(BlockPos.Mutable::new);
    private final BakedModel wrapped;
    private final EktabronMeshGeometry geometry;
    private final EktabronMeshGeometry.Prepared meshes;
    private final RenderContext.QuadTransform texture;
    private final AtomicReferenceArray<List<BakedQuad>> fallback = new AtomicReferenceArray<>(EktabronLayout.PART_COUNT * EktabronMeshGeometry.ROLE_COUNT);

    EktabronBakedModel(BakedModel wrapped, EktabronMeshGeometry geometry) {
        this.wrapped = wrapped;
        this.geometry = geometry;
        Sprite sprite = wrapped.getParticleSprite();
        this.texture = quad -> { quad.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED); return true; };
        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        this.meshes = renderer == null ? null : geometry.prepare(renderer);
    }

    @Override public boolean isVanillaAdapter() { return false; }

    private static EktabronMeshGeometry.Role role(BlockState state) {
        return switch (state.get(EktabronBlock.SECTION)) {
            case SINGLE -> EktabronMeshGeometry.Role.SINGLE;
            case BOTTOM -> EktabronMeshGeometry.Role.BOTTOM;
            case MIDDLE -> EktabronMeshGeometry.Role.MIDDLE;
            case TOP -> EktabronMeshGeometry.Role.TOP;
        };
    }

    @Override public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                                         Supplier<Random> randomSupplier, RenderContext context) {
        if (!(state.getBlock() instanceof EktabronBlock)) return;
        if (meshes == null) { context.fallbackConsumer().accept(this); return; }
        int part = state.get(EktabronBlock.PART);
        EktabronMeshGeometry.Role role = role(state);
        EktabronMeshGeometry.Cell cell = meshes.cell(part, role);
        EktabronMeshGeometry.Faces faces = geometry.faces(part, role);
        BlockPos.Mutable cursor = view == null || pos == null ? null : NEIGHBOUR_CURSOR.get();
        int lighting = ColumnMeshLighting.pushPlinth(view, pos);
        context.pushTransform(texture);
        try {
            cell.shell().outputTo(context.getEmitter());
            for (int side = 0; side < 4; side++) {
                if (faces.cuts().get(side).isEmpty()) continue;
                Direction direction = EktabronMeshGeometry.horizontal(side);
                BlockState neighbour = cursor == null ? null : view.getBlockState(cursor.set(
                        pos.getX() + direction.getOffsetX(), pos.getY(), pos.getZ() + direction.getOffsetZ()));
                // Differently exposed stack ends need the step's closing face.
                if (neighbour != null && EktabronBlock.matchesNeighbour(state, neighbour, direction)
                        && state.get(EktabronBlock.SECTION) == neighbour.get(EktabronBlock.SECTION)) continue;
                cell.cuts()[side].outputTo(context.getEmitter());
            }
        } finally {
            context.popTransform();
            ColumnMeshLighting.restore(lighting);
        }
    }

    @Override public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
        if (meshes == null) { context.fallbackConsumer().accept(this); return; }
        context.pushTransform(texture);
        try {
            EktabronMeshGeometry.Cell cell = meshes.cell(0, EktabronMeshGeometry.Role.SINGLE);
            cell.shell().outputTo(context.getEmitter());
            for (var cut : cell.cuts()) cut.outputTo(context.getEmitter());
        } finally { context.popTransform(); }
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (face != null) return List.of();
        int part = state == null ? 0 : state.getBlock() instanceof EktabronBlock ? state.get(EktabronBlock.PART) : -1;
        if (part < 0) return List.of();
        EktabronMeshGeometry.Role role = state == null ? EktabronMeshGeometry.Role.SINGLE : role(state);
        int key = EktabronMeshGeometry.key(part, role);
        List<BakedQuad> result = fallback.get(key);
        if (result == null) synchronized (fallback) {
            result = fallback.get(key);
            if (result == null) {
                result = EktabronMeshGeometry.baked(geometry.faces(part, role).complete(), wrapped.getParticleSprite());
                fallback.set(key, result);
            }
        }
        return result;
    }

    @Override public boolean useAmbientOcclusion() { return false; }
    @Override public boolean hasDepth() { return wrapped.hasDepth(); }
    @Override public boolean isSideLit() { return wrapped.isSideLit(); }
    @Override public boolean isBuiltin() { return false; }
    @Override public Sprite getParticleSprite() { return wrapped.getParticleSprite(); }
    @Override public ModelTransformation getTransformation() { return wrapped.getTransformation(); }
    @Override public ModelOverrideList getOverrides() { return wrapped.getOverrides(); }
}
