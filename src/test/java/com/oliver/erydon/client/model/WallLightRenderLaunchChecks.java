package com.oliver.erydon.client.model;

import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.LayerVerticalBlock;
import com.oliver.erydon.block.LightBlock;
import com.oliver.erydon.block.WallLightBlock;
import com.oliver.erydon.block.WallLightMount;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Real Fabric quad transport through the delegated child chain, without an atlas or game window. */
public final class WallLightRenderLaunchChecks {
    private WallLightRenderLaunchChecks() { }

    public static void run() {
        LightBlock[] lights = {new WallLightBlock(Block.Settings.copy(Blocks.STONE)),
                new LightBlock(Block.Settings.copy(Blocks.STONE))};
        LayerVerticalBlock layer = new LayerVerticalBlock(Block.Settings.copy(Blocks.STONE));
        BlockState multiface = new LayerMultifaceBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState()
                .with(LayerMultifaceBlock.DOWN, false);
        List<RenderContext.QuadTransform> transforms = new ArrayList<>();
        RenderContext context = (RenderContext) Proxy.newProxyInstance(RenderContext.class.getClassLoader(),
                new Class[]{RenderContext.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "pushTransform" -> { transforms.add((RenderContext.QuadTransform) args[0]); yield null; }
                    case "popTransform" -> { transforms.remove(transforms.size() - 1); yield null; }
                    case "hasTransform" -> !transforms.isEmpty();
                    default -> throw new AssertionError("Unexpected renderer fallback: " + method);
                });
        var observedByPose = new RenderContext.QuadTransform[WallLightMount.POSE_COUNT];
        int totalCases = 0;
        for (LightBlock light : lights) for (LightBlock.Frame frame : LightBlock.Frame.values()) {
            Source child = new Source(transforms, observedByPose);
            WallLightBakedModel model = new WallLightBakedModel(child);
            int cases = 0;
            for (Direction facing : Direction.Type.HORIZONTAL) {
                BlockState lightState = light.getDefaultState().with(LightBlock.FACING, facing).with(LightBlock.FRAME, frame);
                for (Direction layerFacing : Direction.Type.HORIZONTAL) for (int depth = 1; depth <= 8; depth++) {
                    WallLightMount expected = WallLightMount.forLayer(facing, layerFacing, depth);
                    BlockState vertical = layer.getDefaultState().with(LayerVerticalBlock.FACING, layerFacing)
                            .with(LayerVerticalBlock.LAYERS, depth);
                    BlockState singleFace = multiface.with(verticalFace(layerFacing), true)
                            .with(LayerMultifaceBlock.LAYERS, depth);
                    checkEmission(lightState, vertical, expected, model, child, context);
                    checkEmission(lightState, singleFace, expected, model, child, context);
                    cases += 2;
                }
                for (BlockState ordinary : List.of(Blocks.STONE.getDefaultState(),
                        multiface.with(LayerMultifaceBlock.DOWN, true),
                        multiface.with(LayerMultifaceBlock.EAST, true).with(LayerMultifaceBlock.DOWN, true),
                        multiface.with(LayerMultifaceBlock.EAST, true).with(LayerMultifaceBlock.NORTH, true))) {
                    checkEmission(lightState, ordinary, WallLightMount.NONE, model, child, context);
                    cases++;
                }
            }
            model.emitItemQuads(ItemStack.EMPTY, () -> Random.create(0), context);
            require(child.calls == cases && child.itemCalls == 1, "World/item emission bypassed the existing Fabric child model");
            totalCases += cases;
        }
        System.out.println("ERYDON_WALL_LIGHT_RENDER_OK cases=" + totalCases
                + " uv+normal+color+light+material+tag=unchanged childFabricChain=preserved inventory=ordinary"
                + " supportReadsPerEmission=1 sharedTransforms=true");
    }

    private static BooleanProperty verticalFace(Direction facing) {
        return switch (facing) {
            case NORTH -> LayerMultifaceBlock.NORTH;
            case SOUTH -> LayerMultifaceBlock.SOUTH;
            case EAST -> LayerMultifaceBlock.EAST;
            case WEST -> LayerMultifaceBlock.WEST;
            default -> throw new IllegalArgumentException("Expected a vertical face");
        };
    }

    private static void checkEmission(BlockState light, BlockState support, WallLightMount expected,
                                      WallLightBakedModel model, Source child, RenderContext context) {
        BlockPos sourcePos = BlockPos.ORIGIN.offset(light.get(LightBlock.FACING));
        int[] supportReads = {0};
        BlockRenderView view = (BlockRenderView) Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(),
                new Class[]{BlockRenderView.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getBlockState")) {
                        require(sourcePos.equals(args[0]), "Light renderer read a block other than its support");
                        supportReads[0]++;
                        return support;
                    }
                    throw new AssertionError("Unexpected render world read: " + method);
                });
        child.expected = expected;
        model.emitBlockQuads(view, light, BlockPos.ORIGIN, () -> Random.create(0), context);
        require(supportReads[0] == 1, "Light renderer must read its support once");
        require(!context.hasTransform(), "Wall-mounted fixture leaked a renderer transform");
    }

    private static final class Source implements BakedModel {
        private final List<RenderContext.QuadTransform> transforms;
        private final RenderContext.QuadTransform[] observedByPose;
        private WallLightMount expected;
        private int calls, itemCalls;
        private Source(List<RenderContext.QuadTransform> transforms, RenderContext.QuadTransform[] observedByPose) {
            this.transforms = transforms;
            this.observedByPose = observedByPose;
        }
        @Override public boolean isVanillaAdapter() { return false; }
        @Override public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                                             Supplier<Random> random, RenderContext context) {
            if (expected != WallLightMount.NONE) {
                require(transforms.size() == 1, "A translated fixture must apply exactly one transform");
                int pose = expected.cacheIndex();
                RenderContext.QuadTransform current = transforms.get(0);
                if (observedByPose[pose] == null) observedByPose[pose] = current;
                require(observedByPose[pose] == current, "A matching layer pose recreated its quad transform");
            }
            var q = IndigoRenderer.INSTANCE.meshBuilder().getEmitter();
            q.square(Direction.NORTH, .1F, .2F, .8F, .9F, 0);
            q.cullFace(Direction.NORTH); q.nominalFace(Direction.NORTH); q.tag(319);
            for (int v = 0; v < 4; v++) {
                q.sprite(v, 0, .1F + v * .13F, .2F + v * .11F);
                q.normal(v, .1F, .2F, .97F); q.color(v, 0xff884422); q.lightmap(v, 0x00a000b0);
            }
            float[] x = new float[4], y = new float[4], z = new float[4], u = new float[4], v = new float[4];
            float[] nx = new float[4], ny = new float[4], nz = new float[4];
            int[] colors = new int[4], lights = new int[4];
            for (int i = 0; i < 4; i++) {
                x[i] = q.x(i); y[i] = q.y(i); z[i] = q.z(i); u[i] = q.u(i); v[i] = q.v(i);
                nx[i] = q.normalX(i); ny[i] = q.normalY(i); nz[i] = q.normalZ(i);
                colors[i] = q.color(i); lights[i] = q.lightmap(i);
            }
            var material = q.material();
            for (int i = transforms.size() - 1; i >= 0; i--) require(transforms.get(i).transform(q), "Translation discarded a child quad");
            for (int i = 0; i < 4; i++) {
                require(Math.abs(q.x(i) - x[i] - expected.x()) < 1e-6 && q.y(i) == y[i]
                                && Math.abs(q.z(i) - z[i] - expected.z()) < 1e-6, "Quad and physical mounting planes diverged");
                require(q.u(i) == u[i] && q.v(i) == v[i] && q.normalX(i) == nx[i] && q.normalY(i) == ny[i]
                                && q.normalZ(i) == nz[i] && q.color(i) == colors[i] && q.lightmap(i) == lights[i],
                        "Mounting changed authored texture phase, normals or lighting");
            }
            require(q.material() == material && q.tag() == 319 && q.nominalFace() == Direction.NORTH,
                    "Mounting changed child material/CTM transport metadata");
            require(q.cullFace() == (expected == WallLightMount.NONE ? Direction.NORTH : null), "Translated fixture retained owner-boundary culling");
            calls++;
        }
        @Override public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) { itemCalls++; }
        @Override public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) { throw new AssertionError("Fabric/CTM child became a vanilla fallback"); }
        @Override public boolean useAmbientOcclusion() { return true; }
        @Override public boolean hasDepth() { return true; }
        @Override public boolean isSideLit() { return true; }
        @Override public boolean isBuiltin() { return false; }
        @Override public Sprite getParticleSprite() { return null; }
        @Override public ModelTransformation getTransformation() { return ModelTransformation.NONE; }
        @Override public ModelOverrideList getOverrides() { return ModelOverrideList.EMPTY; }
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
