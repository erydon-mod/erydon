package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.migration.ErydonIdMigration;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.Layout;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.Piece;
import com.oliver.erydon.block.WindowArchBlock;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.MaterialFinder;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.function.Supplier;

public final class WindowFrenchGeorgianBakedModel implements BakedModel, FabricBakedModel {
    private static final String MODEL_PATH = "block/window/french_georgian/";
    private static final Object MATERIAL_LOCK = new Object();
    private static RenderMaterial solidMaterial;
    private static RenderMaterial translucentMaterial;

    public static final String[] MODEL_SUFFIXES = {
            "closed_upper_single",
            "closed_lower_single",
            "open_upper_single_lh",
            "open_upper_single_rh",
            "open_lower_single_lh",
            "open_lower_single_rh",
            "open_lower_multi_lh",
            "open_lower_multi_rh",
            "open_upper_single_edge_lh",
            "open_upper_single_edge_rh",
            "open_upper_single_mid",
            "open_corner_post",
            "sill",
            "sill_lh",
            "sill_rh"
    };

    private final BakedModel wrapped;
    private final Map<String, Identifier> parts;
    private final boolean highPolishTwoWay;
    private volatile Sprite mirrorSprite;
    private final Sprite particle;

    public WindowFrenchGeorgianBakedModel(BakedModel wrapped, String blockPath, boolean highPolishTwoWay) {
        Map<String, Identifier> ids = new HashMap<>();
        for (String suffix : MODEL_SUFFIXES) ids.put(suffix, modelId(blockPath, suffix));
        this.parts = Map.copyOf(ids);
        this.highPolishTwoWay = highPolishTwoWay;
        this.wrapped = wrapped;
        this.particle = wrapped.getParticleSprite();
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    @SuppressWarnings("removal")
    public void emitBlockQuads(BlockRenderView view,
                               BlockState state,
                               BlockPos pos,
                               Supplier<Random> randomSupplier,
                               RenderContext context) {
        if (!(state.getBlock() instanceof WindowFrenchGeorgianBlock)) {
            context.fallbackConsumer().accept(wrapped);
            return;
        }
        draw(state, WindowFrenchGeorgianBlock.renderLayout(state, view, pos), context, null, null, null);
    }

    /** Context-free editor previews show the complete, isolated one-block window. */
    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        if (state == null || !(state.getBlock() instanceof WindowFrenchGeorgianBlock))
            return wrapped.getQuads(state, face, random);
        return getQuads(state, WindowFrenchGeorgianBlock.layout(state, null, null), face, random);
    }

    public List<BakedQuad> getQuads(BlockState state, Layout row, Direction face, Random random) {
        List<BakedQuad> quads = new ArrayList<>();
        draw(state, row, null, quads, face, random);
        return quads;
    }

    private void draw(BlockState state, Layout row, RenderContext context, List<BakedQuad> output,
                      Direction face, Random random) {
        Direction primary = state.get(WindowFrenchGeorgianBlock.FACING);
        Direction secondary = WindowFrenchGeorgianBlock.secondaryFacing(state);
        boolean open = state.get(WindowFrenchGeorgianBlock.OPEN);
        DoorHinge hinge = state.get(WindowFrenchGeorgianBlock.HINGE);
        boolean sill = WindowFrenchGeorgianBlock.hasSill(state, row);
        boolean inward = inwardSill(state);
        boolean openCorner = open && secondary != null;
        for (int arm = 0; arm < (secondary == null ? 1 : 2); arm++) {
            Direction facing = arm == 0 ? primary : secondary;
            Piece piece = arm == 0 ? WindowFrenchGeorgianBlock.primaryPiece(state, row)
                    : WindowFrenchGeorgianBlock.cornerPiece(state, row);
            int start = output == null ? 0 : output.size();
            boolean split = context != null && pushSplitLayerTransform(context, state, facing, piece, hinge);
            try {
                String main = mainSuffix(piece, open, hinge, openCorner);
                if (main != null)
                    emit(state, main, row.bottom(), facing, false, context, output, face, random);
                if (row.bottom()) {
                    if (open && !openCorner) {
                        String moving = movingRailSuffix(piece, hinge);
                        if (moving != null)
                            emit(state, moving, true, facing, false, context, output, face, random);
                    }
                    // The no-sill closed rail is one union covering both arms of a turn.
                    if (sill || !open && arm == 0)
                        emit(state, "sill", true, facing, inward, context, output, face, random);
                }
                if (openCorner && arm == 1) {
                    Direction post = state.get(WindowFrenchGeorgianBlock.CORNER) == WindowFrenchGeorgianBlock.Corner.RIGHT
                            ? secondary : primary;
                    emit(state, "open_corner_post", row.bottom(), post, false, context, output, face, random);
                }
            } finally {
                if (split) context.popTransform();
            }
            if (output != null) {
                WindowArchBlock.Glass glass = state.get(WindowFrenchGeorgianBlock.GLASS);
                if (glass.isTwoWay()) coatPanes(output, start, facing, leftWing(piece, hinge), open, inward, glass);
            }
        }
    }

    private void emit(BlockState state, String suffix, boolean bottom, Direction facing, boolean inward,
                      RenderContext context, List<BakedQuad> output, Direction face, Random random) {
        BakedModel model = MinecraftClient.getInstance().getBakedModelManager().getModel(parts.get(suffix));
        model = WindowBottomRail.georgianArm(model, bottom, state, facing);
        int rotation = rotationForFacing(inward ? facing.getOpposite() : facing);
        if (context != null) {
            if (inward) context.pushTransform(new WindowSillTransform(facing));
            try {
                WorldAlignedYRotation.emit(context, model, rotation, true);
            } finally {
                if (inward) context.popTransform();
            }
        } else {
            int start = output.size();
            AxiomFallbackQuads.addWithState(output, model, state, rotation, face, random, true);
            if (inward) for (int i = start; i < output.size(); i++)
                output.set(i, WindowSillTransform.translate(output.get(i), facing));
        }
    }

    @Override
    @SuppressWarnings("removal")
    public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
        context.fallbackConsumer().accept(wrapped);
    }

    private static String mainSuffix(Piece piece, boolean open, DoorHinge hinge,
                                     boolean corner) {
        if (!open) {
            return piece.single() == Piece.UPPER_SINGLE
                    ? "closed_upper_single" : "closed_lower_single";
        }

        if (corner) {
            // Both faces share the wingless fanlight. The turn has one separate post below it.
            return piece.single() == Piece.UPPER_SINGLE ? "open_upper_single_mid" : null;
        }

        return switch (piece) {
            case UPPER_SINGLE -> hinge == DoorHinge.LEFT ? "open_upper_single_lh" : "open_upper_single_rh";
            case LOWER_SINGLE -> hinge == DoorHinge.LEFT ? "open_lower_single_lh" : "open_lower_single_rh";
            case UPPER_MULTI_LH -> "open_upper_single_edge_lh";
            case UPPER_MULTI_RH -> "open_upper_single_edge_rh";
            case UPPER_MULTI_MID -> "open_upper_single_mid";
            case LOWER_MULTI_LH -> "open_lower_multi_lh";
            case LOWER_MULTI_RH -> "open_lower_multi_rh";
            case LOWER_MULTI_MID -> null;
        };
    }

    private static String movingRailSuffix(Piece piece, DoorHinge hinge) {
        return switch (piece) {
            case LOWER_SINGLE, UPPER_SINGLE -> hinge == DoorHinge.LEFT ? "sill_lh" : "sill_rh";
            case LOWER_MULTI_LH, UPPER_MULTI_LH -> "sill_lh";
            case LOWER_MULTI_RH, UPPER_MULTI_RH -> "sill_rh";
            default -> null;
        };
    }

    private static boolean inwardSill(BlockState state) {
        return state.get(WindowFrenchGeorgianBlock.SILL_SIDE) == WindowFrenchGeorgianBlock.SillSide.INWARD;
    }

    public static Identifier modelId(String blockPath, String suffix) {
        String resourcePath = ErydonIdMigration.legacyResourcePath(blockPath);
        boolean aged = resourcePath.endsWith("_aged");
        String basePath = aged ? resourcePath.substring(0, resourcePath.length() - "_aged".length()) : resourcePath;
        return new Identifier(Erydon.MOD_ID, MODEL_PATH + basePath + "_" + suffix + (aged ? "_aged" : ""));
    }

    private static int rotationForFacing(Direction facing) {
        return switch (facing) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        };
    }

    private boolean pushSplitLayerTransform(RenderContext context, BlockState state, Direction facing,
                                            Piece piece, DoorHinge hinge) {
        if (!ensureMaterials()) {
            return false;
        }

        RenderMaterial stone = solidMaterial;
        WindowArchBlock.Glass glass = state.get(WindowFrenchGeorgianBlock.GLASS);
        boolean open = state.get(WindowFrenchGeorgianBlock.OPEN);
        boolean leftWing = leftWing(piece, hinge);
        boolean inward = inwardSill(state);
        Sprite mirror = glass.isTwoWay() ? mirrorSprite() : null;
        RenderMaterial mirrorMaterial = highPolishTwoWay
                && com.oliver.erydon.client.ErydonHighPolishStatus.supportedGlassShaderInUse()
                ? translucentMaterial : solidMaterial;
        context.pushTransform(quad -> {
            float depthSpan = 0;
            if (glass.isTwoWay() && open && quad.colorIndex() == 0) {
                float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
                for (int i = 0; i < 4; i++) {
                    float depth = facing.getAxis() == Direction.Axis.X ? quad.x(i) : quad.z(i);
                    min = Math.min(min, depth);
                    max = Math.max(max, depth);
                }
                depthSpan = max - min;
            }
            Direction outside = outsideForPane(facing, leftWing, depthSpan, inward);
            WindowArchBakedModel.applyGlassFinish(quad, glass, outside, mirror,
                    solidMaterial, translucentMaterial, stone, mirrorMaterial);
            return true;
        });
        return true;
    }

    static boolean leftWing(Piece piece, DoorHinge hinge) {
        return switch (piece) {
            case UPPER_SINGLE, LOWER_SINGLE -> hinge == DoorHinge.LEFT;
            case UPPER_MULTI_LH, LOWER_MULTI_LH -> true;
            default -> false;
        };
    }

    static Direction outsideForPane(Direction facing, boolean leftWing, float depthSpan) {
        return outsideForPane(facing, leftWing, depthSpan, false);
    }

    static Direction outsideForPane(Direction facing, boolean leftWing, float depthSpan, boolean inward) {
        // Open windows retain a fixed fanlight. Only the deep, hinged pane turns its coating.
        Direction outside = depthSpan > 0.25F
                ? (leftWing ? facing.rotateYCounterclockwise() : facing.rotateYClockwise()) : facing;
        // The sill's existing inward/outward control also chooses the coated side.
        return inward ? outside.getOpposite() : outside;
    }

    private Sprite mirrorSprite() {
        Sprite sprite = mirrorSprite;
        if (sprite == null) {
            sprite = MinecraftClient.getInstance().getBakedModelManager()
                    .getModel(WindowArchBakedModel.MIRROR_MATERIAL_MODEL).getParticleSprite();
            mirrorSprite = sprite;
        }
        return sprite;
    }

    private static boolean ensureMaterials() {
        if (solidMaterial != null && translucentMaterial != null) {
            return true;
        }

        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) {
            return false;
        }

        synchronized (MATERIAL_LOCK) {
            if (solidMaterial == null || translucentMaterial == null) {
                MaterialFinder finder = renderer.materialFinder();
                solidMaterial = finder.clear().blendMode(BlendMode.SOLID).find();
                translucentMaterial = finder.clear().blendMode(BlendMode.TRANSLUCENT).find();
            }
        }

        return true;
    }

    private void coatPanes(List<BakedQuad> quads, int start, Direction facing, boolean leftWing,
                           boolean open, boolean inward, WindowArchBlock.Glass glass) {
        Sprite mirror = mirrorSprite();
        for (int i = start; i < quads.size(); i++) {
            BakedQuad quad = quads.get(i);
            if (quad.getColorIndex() != 0) continue;
            float depthSpan = 0;
            if (open) {
                int axis = facing.getAxis() == Direction.Axis.X ? 0 : 2;
                int[] data = quad.getVertexData();
                float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
                for (int vertex = 0; vertex < 4; vertex++) {
                    float depth = Float.intBitsToFloat(data[vertex * 8 + axis]);
                    min = Math.min(min, depth);
                    max = Math.max(max, depth);
                }
                depthSpan = max - min;
            }
            Direction outside = outsideForPane(facing, leftWing, depthSpan, inward);
            if (glass.mirrorsFace(outside, quad.getFace(), quad.getColorIndex()))
                quads.set(i, WindowArchBakedModel.mirrorQuad(quad, mirror));
        }
    }

    @Override
    public boolean useAmbientOcclusion() {
        return wrapped.useAmbientOcclusion();
    }

    @Override
    public boolean hasDepth() {
        return wrapped.hasDepth();
    }

    @Override
    public boolean isSideLit() {
        return wrapped.isSideLit();
    }

    @Override
    public boolean isBuiltin() {
        return wrapped.isBuiltin();
    }

    @Override
    public Sprite getParticleSprite() {
        return particle;
    }

    @Override
    public ModelTransformation getTransformation() {
        return wrapped.getTransformation();
    }

    @Override
    public ModelOverrideList getOverrides() {
        return wrapped.getOverrides();
    }
}
