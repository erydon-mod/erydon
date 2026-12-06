package com.oliver.erydon.client.model;

import com.oliver.erydon.block.WallLightMount;
import com.oliver.erydon.block.WallLightSupport;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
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

/** Translate existing JSON/Continuity geometry; retain every material, UV, normal and child model. */
public final class WallLightBakedModel implements BakedModel, FabricBakedModel {
    private static final AtomicReferenceArray<RenderContext.QuadTransform> TRANSLATIONS =
            new AtomicReferenceArray<>(WallLightMount.POSE_COUNT);
    private final BakedModel wrapped;

    public WallLightBakedModel(BakedModel wrapped) { this.wrapped = wrapped; }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override
    public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                               Supplier<Random> randomSupplier, RenderContext context) {
        WallLightMount mount = WallLightSupport.offset(view, pos, state);
        if (mount != WallLightMount.NONE) context.pushTransform(translation(mount));
        try {
            wrapped.emitBlockQuads(view, state, pos, randomSupplier, context);
        } finally {
            if (mount != WallLightMount.NONE) context.popTransform();
        }
    }

    private static RenderContext.QuadTransform translation(WallLightMount mount) {
        int index = mount.cacheIndex();
        RenderContext.QuadTransform cached = TRANSLATIONS.get(index);
        if (cached != null) return cached;
        RenderContext.QuadTransform transform = quad -> {
            Direction nominal = quad.nominalFace();
            for (int v = 0; v < 4; v++) quad.pos(v, quad.x(v) + mount.x(), quad.y(v), quad.z(v) + mount.z());
            // The translated face may extend past the owner boundary.
            quad.cullFace(null);
            quad.nominalFace(nominal);
            return true;
        };
        return TRANSLATIONS.compareAndSet(index, null, transform) ? transform : TRANSLATIONS.get(index);
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
        wrapped.emitItemQuads(stack, randomSupplier, context);
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) { return wrapped.getQuads(state, face, random); }
    @Override public boolean useAmbientOcclusion() { return wrapped.useAmbientOcclusion(); }
    @Override public boolean hasDepth() { return wrapped.hasDepth(); }
    @Override public boolean isSideLit() { return wrapped.isSideLit(); }
    @Override public boolean isBuiltin() { return wrapped.isBuiltin(); }
    @Override public Sprite getParticleSprite() { return wrapped.getParticleSprite(); }
    @Override public ModelTransformation getTransformation() { return wrapped.getTransformation(); }
    @Override public ModelOverrideList getOverrides() { return wrapped.getOverrides(); }
}
