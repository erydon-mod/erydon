package com.oliver.erydon.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.DiagonalWallBlock;
import com.oliver.erydon.block.GothicWallLayout;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.EmptyBlockView;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class GothicWallModel extends ForwardingBakedModel {
    private static final Identifier MESH = new Identifier(Erydon.MOD_ID, "meshes/gothic_wall.json");
    private static final Identifier PHASE = new Identifier(Erydon.MOD_ID, "gothic_wall");
    private final GothicWallMesh mesh;
    private final Previews previews;

    GothicWallModel(BakedModel wrapped, Previews previews) {
        this.wrapped = wrapped;
        this.previews = previews;
        this.mesh = previews.mesh;
    }

    public static void register() {
        PreparableModelLoadingPlugin.<GothicWallMesh>register((manager, executor) ->
                CompletableFuture.supplyAsync(() -> {
                    try (var source = manager.getResourceOrThrow(MESH).getReader()) {
                        return new GothicWallMesh(source);
                    } catch (IOException ex) {
                        throw new UncheckedIOException("Could not load " + MESH, ex);
                    }
                }, executor), (mesh, context) -> {
            var previews = new Previews(mesh);
            var wrappers = new ConcurrentHashMap<BakedModel, GothicWallModel>();
            var bake = context.modifyModelAfterBake();
            bake.addPhaseOrdering(ModelModifier.WRAP_LAST_PHASE, PHASE);
            bake.addPhaseOrdering(PHASE, SynapheiaModelLoadingPlugin.CTM_PHASE);
            bake.register(PHASE, (model, modification) -> {
                if (!(modification.id() instanceof ModelIdentifier id)
                        || !id.getNamespace().equals(Erydon.MOD_ID) || !id.getPath().endsWith("_wall_gothic")) return model;
                return wrappers.computeIfAbsent(model, key -> new GothicWallModel(key, previews));
            });
        });
    }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (face != null) return List.of();
        // Axiom and other positionless callers can supply the wall's connections
        // but have no world from which to infer a slope or a neighbouring pier.
        GothicWallLayout layout = state != null && state.getBlock() instanceof DiagonalWallBlock
                ? GothicWallLayout.resolve(EmptyBlockView.INSTANCE, state, BlockPos.ORIGIN) : null;
        return previews.get(getParticleSprite(), layout);
    }

    // One lazy, quad-count-bounded cache across all stone finishes per reload.
    // A key owns no world, renderer, wrapped model or prepared mesh section.
    static final class Previews {
        private record Key(Sprite sprite, GothicWallLayout layout) {}
        private final GothicWallMesh mesh;
        private final LoadingCache<Key, List<BakedQuad>> quads;

        Previews(GothicWallMesh mesh) {
            this.mesh = mesh;
            quads = CacheBuilder.newBuilder().concurrencyLevel(1).maximumWeight(32_768)
                    .weigher((Key key, List<BakedQuad> value) -> value.size())
                    .build(CacheLoader.from(this::bake));
        }

        List<BakedQuad> get(Sprite sprite, GothicWallLayout layout) {
            return quads.getUnchecked(new Key(sprite, layout));
        }

        private List<BakedQuad> bake(Key key) {
            var section = key.layout == null ? mesh.icon() : mesh.section(key.layout);
            var result = new ArrayList<BakedQuad>(section.faces.length);
            for (int i = 0; i < section.faces.length; ++i) {
                Direction face = section.faces[i];
                int[] data = new int[32];
                for (int j = 0; j < 4; ++j) {
                    var p = section.vertices[3*i + Math.min(j, 2)];
                    int offset = j*8;
                    data[offset] = Float.floatToRawIntBits(p.x());
                    data[offset+1] = Float.floatToRawIntBits(p.y());
                    data[offset+2] = Float.floatToRawIntBits(p.z());
                    data[offset+3] = -1;
                    // Same projection and repeated third vertex as Section.emit.
                    float u = face.getAxis() == Direction.Axis.X ? p.z() : p.x();
                    float v = face.getAxis() == Direction.Axis.Y ? p.z() : 1-p.y();
                    data[offset+4] = Float.floatToRawIntBits(key.sprite.getFrameU(16*(.33f+.34f*u)));
                    data[offset+5] = Float.floatToRawIntBits(key.sprite.getFrameV(16*(.46f+.34f*v)));
                    data[offset+7] = (Math.round(127*p.nx()) & 255)
                            | ((Math.round(127*p.ny()) & 255) << 8)
                            | ((Math.round(127*p.nz()) & 255) << 16);
                }
                result.add(new BakedQuad(data, -1, face, key.sprite, true));
            }
            return List.copyOf(result);
        }
    }

    @Override public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                                         Supplier<Random> random, RenderContext context) {
        mesh.section(GothicWallLayout.resolve(view,state,pos)).emit(context.getEmitter(),getParticleSprite());
    }

    @Override public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        mesh.icon().emit(context.getEmitter(), getParticleSprite());
    }
}
