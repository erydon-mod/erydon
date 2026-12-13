package com.oliver.erydon.client.model;

import com.oliver.erydon.block.DoubleCircularColumnBlock;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;

import static com.oliver.erydon.block.DoubleCircularColumnBlock.*;

/** Shared by all materials for one reload. Only the shipped, paired shaft ends have been verified. */
final class DoubleColumnShaft {
    static final String MESH_SHA256 = "06c3d56a612e83f57ee34a1284c440d2ea6b91105d80558eb47c76c8aa6b0476";
    static final int BELOW = 1;
    static final int ABOVE = 2;
    private static final float RIDGE_RADIUS = 5.0f / 8.0f;
    private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");
    private final Mesh[][] variants = new Mesh[4][4];

    static boolean supported(Renderer renderer) {
        // Indium and Sodium are optional. Keep this class loadable without either.
        return renderer != null && renderer.getClass().getName().equals("link.infra.indium.renderer.IndiumRenderer")
                && versionMatches("indium", "1.0.36+mc1.20.1") && versionMatches("sodium", "0.5.13+mc1.20.1")
                && (!IRIS_LOADED || versionMatches("iris", "1.7.6+mc1.20.1"));
    }

    private static boolean versionMatches(String id, String version) {
        return FabricLoader.getInstance().getModContainer(id)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals(version)).orElse(false);
    }

    DoubleColumnShaft(Renderer renderer, DoubleColumnMeshGeometry.Template pillar) {
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
            Mesh[] cell = variants[2 * x + z];
            cell[0] = pillar.cell(renderer, true, 0, x, z).mesh();
            for (int mask = 1; mask < cell.length; mask++) {
                cell[mask] = withoutEnds(renderer, cell[0], x, z, mask);
            }
        }
    }

    private static Mesh withoutEnds(Renderer renderer, Mesh full, int x, int z, int mask) {
        var builder = renderer.meshBuilder();
        var emitter = builder.getEmitter();
        full.forEach(quad -> {
            if ((innerEnd(quad, x, z) & mask) == 0) emitter.copyFrom(quad).emit();
        });
        return builder.build();
    }

    private static int innerEnd(QuadView quad, int x, int z) {
        float y = quad.y(0);
        if (y != 0 && y != 1) return 0;
        // Keep caps on the outer ridges, where the original mesh can win a
        // depth tie with the side. Some recessed cap fragments still meet the
        // flute wall, so check grazing angles whenever the mesh changes.
        for (int i = 0; i < 4; i++) {
            float dx = quad.x(i) + (x - 1), dz = quad.z(i) + (z - 1);
            if (quad.y(i) != y || dx * dx + dz * dz >= RIDGE_RADIUS * RIDGE_RADIUS) return 0;
        }
        return y == 0 ? BELOW : ABOVE;
    }

    Mesh mesh(int x, int z, int mask) {
        return variants[2 * x + z][mask];
    }

    static int terrainMask(BlockRenderView view, BlockState state, BlockPos pos,
                           RenderContext context, SynapheiaRepeatBakedModel owner) {
        // An item, Axiom preview, breaking overlay or external wrapper may
        // render just one cell. Only trusted terrain has both sides of a join.
        if (owner == null || view == null || pos == null
                || !context.getClass().getName().equals("link.infra.indium.renderer.render.TerrainRenderContext")
                || !view.getClass().getName().equals("me.jellysquid.mods.sodium.client.world.WorldSlice")
                || state.hasModelOffset() || RenderLayers.getBlockLayer(state) != RenderLayer.getSolid()
                || !standardTerrainFormat()
                || MinecraftClient.getInstance().getBlockRenderManager().getModel(state) != owner) return 0;
        return hiddenEnds(view, state, pos);
    }

    // Iris 1.7.6 reloads terrain when it changes vertex format. Check at chunk
    // build time because a shader pack can change without rebaking the models.
    static boolean standardTerrainFormat() {
        if (!IRIS_LOADED) return true;
        try {
            return !IrisAccess.extendedTerrain();
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    private static final class IrisAccess {
        static boolean extendedTerrain() {
            return net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings.INSTANCE.shouldUseExtendedVertexFormat();
        }
    }

    static int hiddenEnds(BlockRenderView view, BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof DoubleCircularColumnBlock) || state.get(SECTION) != Section.SHAFT) return 0;
        int x = pos.getX() - state.get(X), z = pos.getZ() - state.get(Z), y = pos.getY();
        BlockPos.Mutable cursor = new BlockPos.Mutable();
        if (!complete(view, state, x, y, z, cursor)) return 0;
        // Sections rebuild independently. Never expose the inside of the shaft
        // while the neighbouring section is absent or has an older mesh.
        int mask = 0;
        if ((y & 15) != 0 && complete(view, state, x, y - 1, z, cursor)) mask |= BELOW;
        if ((y & 15) != 15 && complete(view, state, x, y + 1, z, cursor)) mask |= ABOVE;
        return mask;
    }

    private static boolean complete(BlockRenderView view, BlockState state, int x, int y, int z, BlockPos.Mutable cursor) {
        for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) {
            // Canonical state identity covers the material, finish, section and both styles.
            if (view.getBlockState(cursor.set(x + dx, y, z + dz)) != state.with(X, dx).with(Z, dz)) return false;
        }
        return true;
    }
}
