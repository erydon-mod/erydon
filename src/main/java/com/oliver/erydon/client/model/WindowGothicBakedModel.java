package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.WindowArchBlock.Glass;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.block.WindowGothicBlock;
import com.oliver.erydon.client.ErydonHighPolishStatus;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.oliver.erydon.block.WindowGothicBlock.*;

/** One wrapper per finish and model reload. No world or block positions are retained. */
public final class WindowGothicBakedModel extends ForwardingBakedModel {
    static final String MODEL_PATH = "block/window/gothic/";
    public static final String[] MODEL_SUFFIXES = {
            "head", "lower", "single_lh", "single_rh", "multi_lh", "multi_rh",
            "top_rail_lh", "top_rail_rh", "post", "sill", "sill_lh", "sill_rh", "rail"
    };
    private static final int STRAIGHT = 0, LEFT = 1, RIGHT = 2;
    private final Parts parts;
    private final boolean highPolishTwoWay;
    private final RenderMaterial solid, translucent;
    private volatile Sprite mirror;

    WindowGothicBakedModel(BakedModel model, Parts parts, boolean highPolishTwoWay) {
        wrapped = model;
        this.parts = parts;
        this.highPolishTwoWay = highPolishTwoWay;
        var renderer = RendererAccess.INSTANCE.getRenderer();
        solid = renderer == null ? null : renderer.materialFinder().clear().blendMode(BlendMode.SOLID).find();
        translucent = renderer == null ? null : renderer.materialFinder().clear().blendMode(BlendMode.TRANSLUCENT).find();
    }

    public static Identifier modelId(String blockPath, String suffix) {
        return new Identifier(Erydon.MOD_ID, MODEL_PATH + blockPath + "_" + suffix);
    }

    static void prepare(Map<String, Parts> windows, Identifier id, BakedModel child) {
        String leaf = id.getPath().substring(MODEL_PATH.length());
        int split = leaf.indexOf("_window_gothic_");
        if (split < 0) return;
        split += "_window_gothic".length();
        String path = leaf.substring(0, split);
        windows.computeIfAbsent(path, Parts::new).prepare(leaf.substring(split + 1), child);
    }

    /** Children are independently baked. Keep the original model manager's final wrappers
     * for straight parts and prepare the extra cuts once, regardless of bake order. */
    static final class Parts {
        private final Map<String, Part> children = new HashMap<>();
        private final Function<Identifier, BakedModel> lookup;

        Parts(String path) {
            this(path, id -> MinecraftClient.getInstance().getBakedModelManager().getModel(id));
        }

        Parts(String path, Function<Identifier, BakedModel> lookup) {
            this.lookup = lookup;
            for (String suffix : MODEL_SUFFIXES) children.put(suffix, new Part(modelId(path, suffix)));
        }

        // FerriteCore replaces all six entries during BasicBakedModel construction.
        // Only the empty quad lists can be shared between window pieces.
        static Map<Direction, List<BakedQuad>> emptySides() {
            var sides = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
            for (Direction direction : Direction.values()) sides.put(direction, List.of());
            return sides;
        }

        private static BakedModel piece(BakedModel model, List<BakedQuad> quads) {
            return new BasicBakedModel(quads, emptySides(), model.useAmbientOcclusion(), model.hasDepth(),
                    model.isSideLit(), model.getParticleSprite(), model.getTransformation(), model.getOverrides());
        }

        private static final class Part {
            final Identifier id;
            volatile BakedModel straight;
            BakedModel left, right, base, baseLeft, baseRight;

            Part(Identifier id) { this.id = id; }
        }

        void prepare(String suffix, BakedModel model) {
            Part part = children.get(suffix);
            if (part == null) return;
            boolean sill = suffix.equals("sill");
            boolean lower = suffix.equals("lower");
            boolean opening = suffix.startsWith("single_") || suffix.startsWith("multi_");
            if (!opening && !sill && !lower && !suffix.equals("head") && !suffix.equals("rail")) return;
            // The Gothic templates keep all faces in the unculled bucket.
            List<BakedQuad> quads = model.getQuads(null, null, Random.create(0));
            if (!opening) {
                part.left = piece(model, WindowBottomRail.gothicMitre(quads, false, sill, false));
                part.right = piece(model, WindowBottomRail.gothicMitre(quads, true, sill, false));
            }
            if (lower || opening) {
                quads = WindowBottomRail.gothicBase(quads, suffix);
                part.base = piece(model, quads);
            }
            if (lower || sill) {
                part.baseLeft = piece(model, WindowBottomRail.gothicMitre(quads, false, sill, sill));
                part.baseRight = piece(model, WindowBottomRail.gothicMitre(quads, true, sill, sill));
            }
        }

        BakedModel get(String suffix, int end, boolean base) {
            Part part = children.get(suffix);
            BakedModel selected = switch (end) {
                case LEFT -> base ? part.baseLeft : part.left;
                case RIGHT -> base ? part.baseRight : part.right;
                default -> base ? part.base : part.straight;
            };
            if (selected == null) {
                selected = part.straight;
                if (selected == null) part.straight = selected = lookup.apply(part.id);
            }
            return selected;
        }
    }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override
    public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos,
                               Supplier<Random> random, RenderContext context) {
        if (!(state.getBlock() instanceof WindowGothicBlock)) {
            wrapped.emitBlockQuads(view, state, pos, random, context);
            return;
        }
        draw(state, layout(state, view, pos), context, null, null);
    }

    /** Context-free previews use an isolated fixed head. The inventory has its own authored icon. */
    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (state == null || !(state.getBlock() instanceof WindowGothicBlock))
            return wrapped.getQuads(state, face, random);
        if (face != null) return List.of();
        List<BakedQuad> quads = new ArrayList<>();
        draw(state, layout(state, null, null), null, quads, random);
        return quads;
    }

    private void draw(BlockState state, Layout row, RenderContext context, List<BakedQuad> output, Random random) {
        Direction facing = state.get(FACING);
        Direction second = secondaryFacing(state);
        int end = second == null ? STRAIGHT : second == facing.rotateYClockwise() ? RIGHT : LEFT;
        face(state, row, facing, end, context, output, random);
        if (second != null) {
            face(state, row, second, end == LEFT ? RIGHT : LEFT, context, output, random);
        }
    }

    private void face(BlockState state, Layout row, Direction facing, int end, RenderContext context,
                      List<BakedQuad> output, Random random) {
        boolean inward = state.get(SILL_SIDE) == SillSide.INWARD;
        boolean sill = state.get(SILL_SIDE) != SillSide.NONE;
        boolean open = state.get(OPEN);
        Glass glass = state.get(GLASS);
        Direction outside = outside(facing, row.wing(), inward);
        Sprite coating = glass == Glass.TWO_WAY ? mirrorSprite() : null;
        boolean split = context != null && solid != null;
        if (split) {
            RenderMaterial reflective = coating != null && highPolishTwoWay && ErydonHighPolishStatus.supportedGlassShaderInUse()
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
                emit(parts.get("head", end, false), facing, false, context, output, random);
                if (row.topRail() != Wing.NONE)
                    emit(parts.get(row.topRail() == Wing.LH ? "top_rail_lh" : "top_rail_rh", STRAIGHT, false),
                            facing, false, context, output, random);
            } else if (!open) {
                boolean rail = row.bottom() && !sill;
                emit(parts.get("lower", end, rail), facing, false, context, output, random);
                if (rail) emit(parts.get("rail", end, false), facing, false, context, output, random);
            } else if (row.wing() != Wing.NONE) {
                boolean left = row.wing() == Wing.LH;
                String leaf = row.single() ? left ? "single_lh" : "single_rh" : left ? "multi_lh" : "multi_rh";
                emit(parts.get(leaf, STRAIGHT, row.bottom()), facing, false, context, output, random);
                if (row.bottom()) emit(parts.get(left ? "sill_lh" : "sill_rh", STRAIGHT, false),
                        facing, false, context, output, random);
            } else if (end == LEFT) {
                // Only the arm whose local left edge meets the turn owns the shared post.
                emit(parts.get("post", STRAIGHT, false), facing, false, context, output, random);
            }
            if (row.bottom() && sill) {
                // Reversing an inward sill exchanges its two ends.
                int cut = !inward || end == STRAIGHT ? end : end == LEFT ? RIGHT : LEFT;
                emit(parts.get("sill", cut, inward), facing, inward, context, output, random);
            }
        } finally {
            if (split) context.popTransform();
        }
        if (output != null && coating != null) {
            for (int i = start; i < output.size(); i++) {
                BakedQuad quad = output.get(i);
                if (glass.mirrorsFace(outside, quad.getFace(), quad.getColorIndex()))
                    output.set(i, WindowArchBakedModel.mirrorQuad(quad, coating));
            }
        }
    }

    static Direction outside(Direction facing, Wing wing, boolean inward) {
        Direction outer = switch (wing) {
            case LH -> facing.rotateYCounterclockwise();
            case RH -> facing.rotateYClockwise();
            case NONE -> facing;
        };
        return inward ? outer.getOpposite() : outer;
    }

    private Sprite mirrorSprite() {
        Sprite sprite = mirror;
        if (sprite == null) mirror = sprite = parts.lookup.apply(WindowArchBakedModel.MIRROR_MATERIAL_MODEL).getParticleSprite();
        return sprite;
    }

    private static void emit(BakedModel model, Direction facing, boolean inward, RenderContext context,
                             List<BakedQuad> output, Random random) {
        int rotation = switch (inward ? facing.getOpposite() : facing) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        };
        if (context != null) {
            if (inward) context.pushTransform(new WindowSillTransform(facing));
            try {
                WorldAlignedYRotation.emitUsingBakedFace(context, model, rotation);
            } finally {
                if (inward) context.popTransform();
            }
        } else {
            int start = output.size();
            AxiomFallbackQuads.add(output, model, rotation, null, random, true);
            if (inward) for (int i = start; i < output.size(); i++)
                output.set(i, WindowSillTransform.translate(output.get(i), facing));
        }
    }
}
