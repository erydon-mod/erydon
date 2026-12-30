package com.oliver.erydon.client.model;

import com.oliver.erydon.block.WindowArchBlock.Glass;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.block.WindowGothicBlock;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BakedQuadFactory;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.ModelRotation;
import net.minecraft.client.render.model.json.JsonUnbakedModel;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.oliver.erydon.block.WindowGothicBlock.*;

/** Exercise the real JSON pieces with Indigo and the world-free editor path. */
public final class GothicWindowRenderingLaunchChecks {
    private static final String PATH = "aganite_window_gothic";

    private GothicWindowRenderingLaunchChecks() {}

    public static void run(WindowGothicBlock block) throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null) RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        try (SpriteContents contents = new SpriteContents(new Identifier("erydon", "block/aganite_block"),
                new SpriteDimensions(16, 16), new NativeImage(16, 16, false), AnimationResourceMetadata.EMPTY)) {
            Sprite sprite = new Sprite(new Identifier("erydon", "window_atlas"), contents, 128, 128, 32, 48) {};
            Map<Identifier, BakedModel> models = new HashMap<>();
            var parts = new WindowGothicBakedModel.Parts(PATH, models::get);
            var families = new HashMap<>(Map.of(PATH, parts));
            for (String suffix : WindowGothicBakedModel.MODEL_SUFFIXES) {
                Identifier id = WindowGothicBakedModel.modelId(PATH, suffix);
                BakedModel child = suffix.equals("head") ? WindowMeshLaunchChecks.run(sprite) : component(id, suffix, sprite);
                models.put(id, child);
                WindowGothicBakedModel.prepare(families, id, child);
            }
            BakedModel head = models.get(WindowGothicBakedModel.modelId(PATH, "head"));
            require(head != null, "Missing Gothic head");
            var uncut = head.getQuads(null, null, Random.create(0));
            require(uncut.size() == 108, "Expected compact Gothic stone and unchanged glass and leading");
            require(uncut.stream().anyMatch(quad -> quad.getColorIndex() == -1), "Missing Gothic head frame");
            require(uncut.stream().filter(quad -> quad.getColorIndex() == 0).count() == 2,
                    "Expected both glass faces in the Gothic head");
            models.put(WindowArchBakedModel.MIRROR_MATERIAL_MODEL, head);
            var renderer = new WindowGothicBakedModel(head, parts, false);
            render(block, renderer, sprite, uncut.size());
        }
    }

    private static BakedModel component(Identifier id, String suffix, Sprite sprite) throws Exception {
        String path = "/assets/erydon/models/block/window/gothic/window_gothic_" + suffix + ".json";
        var quads = new ArrayList<BakedQuad>();
        var factory = new BakedQuadFactory();
        try (var stream = GothicWindowRenderingLaunchChecks.class.getResourceAsStream(path)) {
            require(stream != null, "Missing " + path);
            var source = JsonUnbakedModel.deserialize(new InputStreamReader(stream, StandardCharsets.UTF_8));
            for (var element : source.getElements()) for (var entry : element.faces.entrySet()) {
                require(entry.getValue().cullFace == null, "Unexpected culled face in " + path);
                quads.add(factory.bake(element.from, element.to, entry.getValue(), sprite, entry.getKey(),
                        ModelRotation.X0_Y0, element.rotation, element.shade, id));
            }
        }
        var sides = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (Direction face : Direction.values()) sides.put(face, List.of());
        return new BasicBakedModel(quads, sides, true, true, true, sprite, ModelTransformation.NONE, ModelOverrideList.EMPTY);
    }

    private static void render(WindowGothicBlock block, WindowGothicBakedModel renderer, Sprite sprite, int headQuads) {
        var neighbours = new HashMap<BlockPos, BlockState>();
        var view = (BlockRenderView) Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(),
                new Class<?>[]{BlockRenderView.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getBlockState"))
                        return neighbours.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                    throw new AssertionError(method.getName());
                });
        var transforms = new ArrayDeque<RenderContext.QuadTransform>();
        var mesh = IndigoRenderer.INSTANCE.meshBuilder();
        var delegate = mesh.getEmitter();
        var emitter = new MutableQuadViewImpl() {
            { data = new int[EncodingFormat.TOTAL_STRIDE]; clear(); }
            @Override public void emitDirectly() {
                for (var transform : transforms) if (!transform.transform(this)) return;
                delegate.copyFrom(this).emit();
            }
        };
        var material = IndigoRenderer.INSTANCE.materialFinder().find();
        var random = Random.create(0);
        var finder = (SpriteFinder) Proxy.newProxyInstance(SpriteFinder.class.getClassLoader(),
                new Class<?>[]{SpriteFinder.class}, (proxy, method, args) -> sprite);
        Consumer<BakedModel> consume = model -> {
            for (var quad : model.getQuads(null, null, random)) emitter.fromVanilla(quad, material, null).emit();
        };
        var context = (RenderContext) Proxy.newProxyInstance(RenderContext.class.getClassLoader(),
                new Class<?>[]{RenderContext.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "pushTransform" -> {
                            var t = (RenderContext.QuadTransform) args[0];
                            if (t instanceof WorldAlignedYRotation || t instanceof WindowSillTransform) {
                                var field = t.getClass().getDeclaredField("spriteFinder");
                                field.setAccessible(true);
                                field.set(t, finder);
                            }
                            transforms.push(t);
                        }
                        case "popTransform" -> transforms.pop();
                        case "fallbackConsumer" -> { return consume; }
                        default -> throw new AssertionError(method.getName());
                    }
                    return null;
                });

        int cases = 0;
        for (BlockState state : block.getStateManager().getStates()) {
            boolean corner = secondaryFacing(state) != null;
            Direction facing = state.get(FACING);
            for (int row = 0; row < 4; row++) {
                neighbours.clear();
                boolean top = (row & 1) == 0, bottom = (row & 2) == 0;
                if (!top) neighbours.put(BlockPos.ORIGIN.up(), state);
                if (!bottom) neighbours.put(BlockPos.ORIGIN.down(), state);
                renderer.emitBlockQuads(view, state, BlockPos.ORIGIN, () -> random, context);
                require(transforms.isEmpty(), "Leaked Gothic transform");
                var fallback = row == 0 ? renderer.getQuads(state, null, random) : null;
                int[] count = {0, 0};
                mesh.build().forEach(quad -> {
                    if (quad.colorIndex() == 0) {
                        count[1]++;
                        require(quad.material().blendMode() == BlendMode.TRANSLUCENT, "Opaque Gothic glass");
                    } else require(quad.material().blendMode() == BlendMode.SOLID, "Translucent stone or lead");
                    if (fallback != null) {
                        BakedQuad editor = fallback.get(count[0]);
                        require(editor.getColorIndex() == quad.colorIndex(), "Mismatched mirror side");
                        for (int i = 0; i < 4; i++) {
                            int[] data = editor.getVertexData();
                            require(close(quad.x(i), data[i*8]) && close(quad.y(i), data[i*8+1])
                                    && close(quad.z(i), data[i*8+2]), "Mismatched preview position");
                            if (state.get(GLASS) == Glass.NORMAL) {
                                require(close(quad.u(i), data[i*8+4]) && close(quad.v(i), data[i*8+5]),
                                        "Mismatched texture phase");
                            }
                        }
                    }
                    count[0]++;
                });
                int panes = !top && corner && state.get(OPEN) ? 0 : corner ? 2 : 1;
                require(count[1] == panes * (state.get(GLASS) == Glass.NORMAL ? 2 : 1), "Incorrect glass count " + state);
                if (fallback != null) require(fallback.size() == count[0], "Mismatched preview count");
                if (!corner && top) {
                    int expected = headQuads + (bottom && state.get(SILL_SIDE) != SillSide.NONE ? 17 : 0)
                            + (!bottom && state.get(OPEN) ? 5 : 0);
                    require(count[0] == expected, "Missing or repeated top rail");
                }
                if (corner && !top && !bottom && state.get(OPEN)) require(count[0] == 6, "Incorrect corner post");
                cases++;
            }
            if (!corner && state.get(OPEN)) {
                neighbours.clear();
                neighbours.put(BlockPos.ORIGIN.up(), state);
                neighbours.put(BlockPos.ORIGIN.down(), state);
                neighbours.put(BlockPos.ORIGIN.offset(facing.rotateYCounterclockwise()), state);
                neighbours.put(BlockPos.ORIGIN.offset(facing.rotateYClockwise()), state);
                renderer.emitBlockQuads(view, state, BlockPos.ORIGIN, () -> random, context);
                mesh.build().forEach(q -> { throw new AssertionError("Geometry in the open centre"); });
            }
        }
        System.out.println("ERYDON_GOTHIC_RENDER_OK cases=" + cases + " editor=288 glass=normal+two_way+reversed");
    }

    private static boolean close(float actual, int expected) {
        return Math.abs(actual - Float.intBitsToFloat(expected)) < 0.000002F;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
