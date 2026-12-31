package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.CasementWindowBlock;
import com.oliver.erydon.block.CasementWindowBlock.Style;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.client.ErydonHighPolishStatus;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.SpriteIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.oliver.erydon.block.WindowGothicBlock.*;

/** One placed wrapper per finish. Only sprite-independent planes survive a resource reload. */
final class CasementWindowBakedModel extends ForwardingBakedModel {
    private static final int LOW = 1, HIGH = 2;
    private static final Map<Style, Map<String, List<Face>>> MESHES = load();
    private final Map<String, List<Face>> mesh;
    private final String sillHead;
    private final Map<String, Sprite> sprites;
    private final Map<Key, BakedModel> pieces = new ConcurrentHashMap<>();
    private final RenderMaterial solid, translucent;
    private final boolean highPolish, item;

    CasementWindowBakedModel(BakedModel base, Style style, boolean item, boolean highPolish,
                             Function<SpriteIdentifier, Sprite> textures) {
        wrapped = base;
        this.item = item;
        this.highPolish = highPolish;
        this.mesh = MESHES.get(style);
        this.sillHead = style == Style.BYZANTINE ? "head_single" : "head";
        sprites = Map.of("stone", base.getParticleSprite(), "pane", sprite(textures, "glazing_crystal"),
                "bronze", sprite(textures, "cover_bronze_gloss"), "lead", sprite(textures, "lead_black"),
                "mirror", sprite(textures, "window_arch_mirror"));
        var renderer = RendererAccess.INSTANCE.getRenderer();
        solid = renderer == null ? null : renderer.materialFinder().clear().blendMode(BlendMode.SOLID).find();
        translucent = renderer == null ? null : renderer.materialFinder().clear().blendMode(BlendMode.TRANSLUCENT).find();
    }

    private static Sprite sprite(Function<SpriteIdentifier, Sprite> textures, String path) {
        return textures.apply(new SpriteIdentifier(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE,
                new Identifier(Erydon.MOD_ID, "block/" + path)));
    }

    private record Face(String slot, PlanarMeshFace panel, int edge, boolean projecting) {
        BakedQuad bake(Map<String, Sprite> sprites) {
            var quad = panel.bake(sprites.get(slot));
            // The authoring compiler cuts at the front plane. Bind any projecting
            // surface in its own texture cell before returning it to model space.
            if (projecting) {
                int[] vertices = quad.getVertexData();
                for (int i = 2; i < 32; i += 8)
                    vertices[i] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[i]) - 1);
            }
            if (!slot.equals("pane")) return quad;
            return new BakedQuad(quad.getVertexData(), 0, quad.getFace(), quad.getSprite(), quad.hasShade());
        }
    }

    private static Map<Style, Map<String, List<Face>>> load() {
        var result = new EnumMap<Style, Map<String, List<Face>>>(Style.class);
        String path = "/assets/erydon/meshes/casement_windows.json";
        try (var stream = CasementWindowBakedModel.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException(path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Style style : Style.values()) {
                var parts = new HashMap<String, List<Face>>();
                for (var entry : root.getAsJsonObject(style.name).entrySet()) {
                    boolean steppedJamb = style == Style.BYZANTINE && switch (entry.getKey()) {
                        case "bottom", "middle", "flush" -> true;
                        default -> false;
                    };
                    var faces = new ArrayList<Face>();
                    for (var material : entry.getValue().getAsJsonObject().entrySet()) {
                        for (var value : material.getValue().getAsJsonArray()) {
                            var points = value.getAsJsonArray();
                            boolean projecting = false;
                            boolean rearJamb = steppedJamb;
                            int edge = LOW | HIGH;
                            for (var element : points) {
                                var p = element.getAsJsonArray();
                                if (p.get(0).getAsFloat() != 0) edge &= ~LOW;
                                if (p.get(0).getAsFloat() != 16) edge &= ~HIGH;
                                if (p.get(2).getAsDouble() < 2.75) rearJamb = false;
                                if (p.get(2).getAsDouble() < 0) projecting = true;
                            }
                            // Behind the adjacent 2.75-unit stile the hinge jamb
                            // remains exposed all the way to the 4-unit frame.
                            if (rearJamb) edge &= ~LOW;
                            if (projecting) for (var element : points) {
                                var p = element.getAsJsonArray();
                                if (p.get(2).getAsDouble() > 0) throw new IOException("Unsplit window depth");
                                p.set(2, new com.google.gson.JsonPrimitive(p.get(2).getAsDouble() + 16));
                            }
                            faces.add(new Face(material.getKey(), new PlanarMeshFace(points), edge, projecting));
                        }
                    }
                    parts.put(entry.getKey(), List.copyOf(faces));
                }
                result.put(style, Map.copyOf(parts));
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Missing casement mesh", failure);
        }
        return Map.copyOf(result);
    }

    private record Key(String part, int cut, boolean inward, int hidden) {}

    private BakedModel bake(Key key) {
        List<BakedQuad> quads = new ArrayList<>();
        for (Face face : mesh.get(key.part)) {
            if ((face.edge & key.hidden) == 0) quads.add(face.bake(sprites));
        }
        if (key.cut != 0)
            quads = WindowBottomRail.gothicMitre(quads, key.cut == HIGH,
                    key.part.equals("nose") || key.part.equals("sill"), key.inward);
        return new BasicBakedModel(List.copyOf(quads), WindowGothicBakedModel.Parts.emptySides(),
                wrapped.useAmbientOcclusion(), true, wrapped.isSideLit(), wrapped.getParticleSprite(),
                wrapped.getTransformation(), wrapped.getOverrides());
    }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override public void emitItemQuads(ItemStack stack, Supplier<Random> random, RenderContext context) {
        context.fallbackConsumer().accept(pieces.computeIfAbsent(new Key("icon", 0, false, 0), this::bake));
    }

    @Override public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                                         Supplier<Random> random, RenderContext context) {
        if (!(state.getBlock() instanceof CasementWindowBlock block)) return;
        draw(block, state, view, pos, context, null, null);
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (face != null) return List.of();
        if (item) return pieces.computeIfAbsent(new Key("icon", 0, false, 0), this::bake)
                .getQuads(null, null, random);
        if (state == null || !(state.getBlock() instanceof CasementWindowBlock block)) return List.of();
        List<BakedQuad> result = new ArrayList<>();
        draw(block, state, null, null, null, result, random);
        return result;
    }

    private void draw(CasementWindowBlock block, BlockState state, BlockRenderView view, BlockPos pos,
                      RenderContext context, List<BakedQuad> output, Random random) {
        var row = layout(state, view, pos);
        Direction facing = state.get(FACING), second = secondaryFacing(state);
        int cut = second == null ? 0 : second == facing.rotateYClockwise() ? HIGH : LOW;
        int hidden = connected(block, view, pos, facing, row.top());
        arm(state, facing, row, cut, hidden, context, output, random);
        if (second != null) arm(state, second, row, cut == LOW ? HIGH : LOW,
                connected(block, view, pos, second, row.top()), context, output, random);
    }

    private static int connected(CasementWindowBlock block, BlockRenderView view, BlockPos pos,
                                 Direction facing, boolean top) {
        if (view == null || pos == null) return 0;
        Direction right = facing.rotateYClockwise();
        return (sameRow(block, view, pos.offset(right.getOpposite()), facing, top) ? LOW : 0)
                | (sameRow(block, view, pos.offset(right), facing, top) ? HIGH : 0);
    }

    private static boolean sameRow(CasementWindowBlock block, BlockRenderView view, BlockPos pos,
                                   Direction facing, boolean top) {
        var state = view.getBlockState(pos);
        if (!state.isOf(block) || state.get(FACING) != facing && secondaryFacing(state) != facing) return false;
        var above = view.getBlockState(pos.up());
        return top == (!above.isOf(block) || above.get(FACING) != facing && secondaryFacing(above) != facing);
    }

    private void arm(BlockState state, Direction facing, Layout row, int cut, int hidden,
                     RenderContext context, List<BakedQuad> output, Random random) {
        var glass = state.get(GLASS);
        boolean inward = state.get(SILL_SIDE) == SillSide.INWARD;
        boolean sill = row.bottom() && state.get(SILL_SIDE) != SillSide.NONE;
        Direction outside = WindowGothicBakedModel.outside(facing, row.wing(), inward);
        Sprite coating = glass.isTwoWay() ? sprites.get("mirror") : null;
        boolean split = context != null && solid != null;
        if (split) {
            RenderMaterial reflective = coating != null && highPolish && ErydonHighPolishStatus.supportedGlassShaderInUse()
                    ? translucent : solid;
            context.pushTransform(quad -> {
                WindowArchBakedModel.applyGlassFinish(quad, glass, outside, coating,
                        solid, translucent, solid, reflective);
                return true;
            });
        }
        int start = output == null ? 0 : output.size();
        try {
            if (row.top()) {
                part(sill ? sillHead : "head", facing, cut, false, hidden, context, output, random);
                if (row.topRail() != Wing.NONE)
                    part(row.topRail() == Wing.LH ? "rail_lh" : "rail_rh", facing, 0, false, 0,
                            context, output, random);
            } else {
                String name = row.bottom() ? sill ? "bottom" : "flush" : "middle";
                if (!state.get(OPEN)) {
                    part(name, facing, cut, false, hidden, context, output, random);
                } else if (row.wing() != Wing.NONE) {
                    part(name + (row.wing() == Wing.LH ? "_lh" : "_rh"), facing, 0, false, 0,
                            context, output, random);
                } else if (cut == LOW) {
                    part(sill ? "post_bottom" : "post", facing, 0, false, 0, context, output, random);
                }
            }
            if (sill) {
                part(row.top() ? "nose" : "sill", facing, inward ? flip(cut) : cut, inward,
                        inward ? flip(hidden) : hidden,
                        context, output, random);
            }
        } finally {
            if (split) context.popTransform();
        }
        if (output != null && coating != null) for (int i = start; i < output.size(); i++) {
            var quad = output.get(i);
            if (glass.mirrorsFace(outside, quad.getFace(), quad.getColorIndex()))
                output.set(i, WindowArchBakedModel.mirrorQuad(quad, coating));
        }
    }

    private static int flip(int mask) { return (mask & LOW) * 2 | (mask & HIGH) / 2; }

    private void part(String name, Direction facing, int cut, boolean inward, int hidden,
                      RenderContext context, List<BakedQuad> output, Random random) {
        var model = pieces.computeIfAbsent(new Key(name, cut, inward, hidden), this::bake);
        WindowGothicBakedModel.emit(model, facing, inward, context, output, random);
    }
}
