package com.oliver.erydon.client.model;

import com.oliver.erydon.block.WindowArchBlock.Glass;
import com.oliver.erydon.block.CasementWindowBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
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

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;

import static com.oliver.erydon.block.WindowGothicBlock.*;

/** Exercise both the Indigo and editor routes, including actual classpath meshes. */
public final class CasementWindowRenderingChecks {
    private CasementWindowRenderingChecks() {}

    public static void run(CasementWindowBlock block) throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null) RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        try (var contents = new SpriteContents(new Identifier("erydon", "block/aganite_block"),
                new SpriteDimensions(64, 64), new NativeImage(64, 64, false), AnimationResourceMetadata.EMPTY)) {
            var sprite = new Sprite(new Identifier("erydon", "casement_atlas"), contents, 256, 256, 64, 64) {};
            var base = new BasicBakedModel(List.of(), WindowGothicBakedModel.Parts.emptySides(),
                    true, true, true, sprite, ModelTransformation.NONE, ModelOverrideList.EMPTY);
            var item = new CasementWindowBakedModel(base, block.style(), true, false, id -> sprite);
            var icon = item.getQuads(null, null, Random.create(0));
            require(icon.size() > 50 && icon.stream().anyMatch(q -> q.getColorIndex() == 0),
                    "Inventory lacks a complete glazed casement");
            var renderer = new CasementWindowBakedModel(base, block.style(), false, false, id -> sprite);
            check(block, sprite, renderer);
        }
    }

    private static void check(CasementWindowBlock block, Sprite sprite, CasementWindowBakedModel renderer) {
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
        for (var state : block.getStateManager().getStates()) {
            var corner = secondaryFacing(state) != null;
            var face = state.get(FACING);
            var right = face.rotateYClockwise();
            int headPanes = -1;
            for (int row = 0; row <= 5; row++) {
                if (row >= 4 && corner) continue;
                neighbours.clear();
                if (row == 1 || row == 3 || row == 5) neighbours.put(BlockPos.ORIGIN.up(), state);
                if (row == 2 || row == 3 || row == 4) neighbours.put(BlockPos.ORIGIN.down(), state);
                if (row >= 4) {
                    boolean low = state.get(JOIN) == Join.HINGE_RIGHT;
                    var pos = BlockPos.ORIGIN.offset(right, low ? 1 : -1);
                    var other = state.with(JOIN, low ? Join.HINGE_LEFT : Join.HINGE_RIGHT);
                    neighbours.put(pos, other);
                    neighbours.put(row == 4 ? pos.down() : pos.up(), other);
                }
                renderer.emitBlockQuads(view, state, BlockPos.ORIGIN, () -> random, context);
                require(transforms.isEmpty(), "Unbalanced transforms");
                var fallback = row == 0 ? renderer.getQuads(state, null, random) : null;
                int[] count = {0, 0};
                float[] lowestGlass = {16};
                mesh.build().forEach(quad -> {
                    boolean pane = quad.colorIndex() == 0;
                    if (pane) count[1]++;
                    require(quad.material().blendMode() == (pane ? BlendMode.TRANSLUCENT : BlendMode.SOLID),
                            "A casement material was in the wrong pass");
                    for (int i = 0; i < 4; i++) {
                        if (pane) lowestGlass[0] = Math.min(lowestGlass[0], quad.y(i)*16);
                        require(quad.u(i) >= sprite.getMinU()-1e-6 && quad.u(i) <= sprite.getMaxU()+1e-6
                                && quad.v(i) >= sprite.getMinV()-1e-6 && quad.v(i) <= sprite.getMaxV()+1e-6,
                                "Casement outside its atlas cell");
                        if (fallback != null) {
                            BakedQuad editor = fallback.get(count[0]);
                            int[] data = editor.getVertexData();
                            require(editor.getColorIndex() == quad.colorIndex(), "Editor reversed wrong glass face");
                            require(close(quad.x(i), data[i*8]) && close(quad.y(i), data[i*8+1])
                                    && close(quad.z(i), data[i*8+2]), "Editor moved the casement");
                            if (state.get(GLASS) == Glass.NORMAL)
                                require(close(quad.u(i), data[i*8+4]) && close(quad.v(i), data[i*8+5]),
                                        "Inconsistent editor phase");
                        }
                    }
                    count[0]++;
                });
                boolean hasGlass = !(corner && (row == 1 || row == 3) && state.get(OPEN));
                require(hasGlass == (count[1] > 0), "Missing or unexpected glass " + state + " row " + row);
                if (block.style() == CasementWindowBlock.Style.BYZANTINE && !corner) {
                    if (row == 0 || row == 2 || row == 4) {
                        // A sill needs clearance only if it shares the head block.
                        float foot = row == 0 && state.get(SILL_SIDE) != SillSide.NONE ? 1.64f : .64f;
                        require(Math.abs(lowestGlass[0] - foot) < .00001f, "Wrong fanlight rail " + state);
                    } else {
                        // The lower fragment in a middle section continues the pane below.
                        // Two-way glass replaces one clear face per pane with a mirror.
                        int panes = row == 3 ? 6 : 4;
                        int clearFaces = state.get(GLASS).isTwoWay() ? 1 : 2;
                        require(count[1] == panes*clearFaces, "Incomplete glazed grid " + state + " row " + row);
                    }
                }
                // Old paired builds saved opposite hinges. Both halves must now
                // draw as many glazed panels as a free-standing column.
                if (row == 2) headPanes = count[1];
                if (row == 4) require(count[1] == headPanes, "A neighbour changed the fixed panes " + state);
                if (fallback != null) require(fallback.size() == count[0], "Unexpected editor face count");
                cases++;
            }
            if (!corner && state.get(OPEN)) {
                neighbours.clear();
                for (Direction dir : new Direction[]{Direction.UP, Direction.DOWN, right, right.getOpposite()})
                    neighbours.put(BlockPos.ORIGIN.offset(dir), state);
                renderer.emitBlockQuads(view, state, BlockPos.ORIGIN, () -> random, context);
                mesh.build().forEach(q -> { throw new AssertionError("Casement blocked the open centre"); });
            }
        }
        for (Direction face : Direction.Type.HORIZONTAL) {
            var right = face.rotateYClockwise();
            for (String part : List.of("head", "bottom", "flush", "middle")) {
                var state = block.getDefaultState().with(FACING, face)
                        .with(SILL_SIDE, part.equals("bottom") ? SillSide.OUTWARD : SillSide.NONE);
                for (int joined = 0; joined < 4; joined++) {
                    neighbours.clear();
                    for (int x = -1; x <= 1; x++) {
                        if (x < 0 && (joined & 1) == 0 || x > 0 && (joined & 2) == 0) continue;
                        var pos = BlockPos.ORIGIN.offset(right, x);
                        neighbours.put(pos, state);
                        if (!part.equals("head")) neighbours.put(pos.up(), state);
                        if (part.equals("middle")) neighbours.put(pos.down(), state);
                    }
                    renderer.emitBlockQuads(view, state, BlockPos.ORIGIN, () -> random, context);
                    checkJambs(mesh.build(), block.style(), face, part, joined);
                }
            }
        }
        System.out.println("ERYDON_CASEMENT_RENDER_OK style=" + block.style().name + " cases=" + cases + " jambs=64");
    }

    private record Side(Direction normal, float from, float to) {}

    private static void checkJambs(Mesh mesh, CasementWindowBlock.Style style, Direction face, String part, int joined) {
        float thickness = part.equals("head") ? 4 : switch (style) {
            case MODERN -> 3;
            case ROMANESQUE -> 3.75f;
            case BYZANTINE -> 2.75f;
        };
        Direction right = face.rotateYClockwise();
        var expected = new ArrayList<Side>();
        if ((joined & 1) == 0) expected.add(new Side(right.getOpposite(), 0, thickness));
        if ((joined & 2) == 0) expected.add(new Side(right, 0, thickness));
        if (thickness == 2.75f) expected.add(new Side(right.getOpposite(), 2.75f, 4));
        mesh.forEach(q -> {
            float edge = 0, near = 16, far = 0, bottom = 16, top = 0;
            for (int i = 0; i < 4; i++) {
                float x = q.x(i)*16 - 8, z = q.z(i)*16 - 8;
                float side = x*right.getOffsetX() + z*right.getOffsetZ();
                if (Math.abs(side) != 8 || i != 0 && side != edge) return;
                edge = side;
                float depth = 8 - x*face.getOffsetX() - z*face.getOffsetZ();
                near = Math.min(near, depth);
                far = Math.max(far, depth);
                bottom = Math.min(bottom, q.y(i)*16);
                top = Math.max(top, q.y(i)*16);
            }
            if (top <= 1.5f) return; // separate sill
            require(top == 16 && bottom == (part.equals("bottom") ? 1.5f : 0), "Shortened jamb");
            require(expected.remove(new Side(q.lightFace(), near, far)), "Unexpected jamb " + style + " " + part);
        });
        require(expected.isEmpty(), "Missing jamb " + style + " " + part + " " + expected);
    }

    private static boolean close(float actual, int expected) {
        return Math.abs(actual - Float.intBitsToFloat(expected)) < 0.000002F;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
