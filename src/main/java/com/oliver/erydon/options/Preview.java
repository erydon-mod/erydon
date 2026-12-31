package com.oliver.erydon.options;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.*;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.fluid.FluidState;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.biome.ColorResolver;
import net.minecraft.world.chunk.light.LightingProvider;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Render a draft through the terrain path, including Fabric-only OBJ meshes.
 * Only rebuild on a changed state or model. Rotation reuses the same GPU buffer. */
final class Preview implements AutoCloseable {
    private BlockState state;
    private BakedModel model;
    private VertexBuffer mesh;
    private final Vector3f low = new Vector3f(), high = new Vector3f();

    @Override public void close() {
        if (mesh != null) mesh.close();
        mesh = null;
        state = null;
        model = null;
    }

    private record View(BlockRenderView world, Map<BlockPos,BlockState> pieces) implements BlockRenderView {
        public BlockState getBlockState(BlockPos at) { return pieces.containsKey(at) ? pieces.get(at) : world.getBlockState(at); }
        public BlockEntity getBlockEntity(BlockPos at) { return world.getBlockEntity(at); }
        public FluidState getFluidState(BlockPos at) { return getBlockState(at).getFluidState(); }
        public int getColor(BlockPos at, ColorResolver resolver) { return world.getColor(at, resolver); }
        public float getBrightness(Direction side, boolean shade) { return 1; }
        public LightingProvider getLightingProvider() { return world.getLightingProvider(); }
        public int getHeight() { return world.getHeight(); }
        public int getBottomY() { return world.getBottomY(); }
    }

    // Store texture and tint with a soft three-quarter key light. Exclude world light levels.
    private final class Capture implements VertexConsumer {
        // Indium can store AO in the alpha byte of solid terrain vertices.
        // Texture alpha still comes from the atlas for cutouts and leaves.
        private final boolean translucent = RenderLayers.getBlockLayer(state) == RenderLayer.getTranslucent();
        private final BufferBuilder buffer = new BufferBuilder(65536);
        private float x,y,z,u,v,shade = 1;
        private int red=255,green=255,blue=255,alpha=255;

        Capture() {
            low.set(Float.POSITIVE_INFINITY);
            high.set(Float.NEGATIVE_INFINITY);
            buffer.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        }
        public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float)x; this.y = (float)y; this.z = (float)z;
            low.x = Math.min(low.x,this.x); low.y = Math.min(low.y,this.y); low.z = Math.min(low.z,this.z);
            high.x = Math.max(high.x,this.x); high.y = Math.max(high.y,this.y); high.z = Math.max(high.z,this.z);
            return this;
        }
        public VertexConsumer color(int r, int g, int b, int a) {
            red=r; green=g; blue=b; alpha=translucent ? a : 255;
            return this;
        }
        public VertexConsumer texture(float u, float v) { this.u=u; this.v=v; return this; }
        public VertexConsumer overlay(int u, int v) { return this; }
        public VertexConsumer light(int u, int v) { return this; }
        public VertexConsumer normal(float x, float y, float z) {
            shade = Math.min(1, .72f + .25f*y - .14f*x + .06f*z);
            return this;
        }
        public void fixedColor(int r,int g,int b,int a) { color(r,g,b,a); }
        public void unfixColor() { color(255,255,255,255); }
        public void next() {
            buffer.vertex(x,y,z).texture(u,v).color((int)(red*shade),(int)(green*shade),(int)(blue*shade),alpha).next();
        }
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState source, BlockState target, Property<T> p) {
        return target.with(p, source.get(p));
    }

    // Bound the preview only. The server still edits the whole connected run.
    private Map<BlockPos,BlockState> parts(MinecraftClient mc, BlockPos pos, BlockState draft) {
        var pieces = new HashMap<BlockPos,BlockState>();
        pieces.put(pos, draft);
        String path = Registries.BLOCK.getId(draft.getBlock()).getPath();
        boolean sofa = path.endsWith("_sofa");
        boolean window = path.startsWith("window_") || path.contains("_window_") || path.endsWith("_window");
        if ((!sofa && !window) || !draft.contains(Properties.HORIZONTAL_FACING)) return pieces;
        var original = mc.world.getBlockState(pos);
        if (!draft.isOf(original.getBlock())) return pieces;
        var front = original.get(Properties.HORIZONTAL_FACING);
        var side = front.rotateYClockwise();
        var axes = sofa ? java.util.List.of(side, side.getOpposite())
                : java.util.List.of(Direction.UP, Direction.DOWN, side, side.getOpposite());
        var cells = new ArrayList<BlockPos>();
        cells.add(pos);
        for (int i=0; i<cells.size(); i++) {
            for (var d : axes) {
                var at = cells.get(i).offset(d);
                if (pieces.containsKey(at) || !mc.world.isChunkLoaded(at)) continue;
                BlockState other = mc.world.getBlockState(at);
                if (!other.isOf(original.getBlock()) || other.get(Properties.HORIZONTAL_FACING) != front
                        || sofa && other != original) continue;
                if (cells.size() >= (sofa ? 6 : 12)) continue;
                for (var p : draft.getProperties()) {
                    if (!draft.get(p).equals(original.get(p))) other = copy(draft,other,p);
                }
                pieces.put(at,other);
                cells.add(at);
            }
        }
        return pieces;
    }

    private void build(MinecraftClient mc, BlockState draft, BlockPos pos, BakedModel baked) {
        close();
        state = draft;
        model = baked;
        var capture = new Capture();
        var view = new View(mc.world, parts(mc,pos,draft));
        for (var part : view.pieces.entrySet()) {
            var at = part.getKey();
            var block = part.getValue();
            var stack = new MatrixStack();
            stack.translate(at.getX()-pos.getX(),at.getY()-pos.getY(),at.getZ()-pos.getZ());
            var manager = mc.getBlockRenderManager();
            manager.getModelRenderer().render(view, manager.getModel(block), block, at, stack, capture, false,
                    Random.create(0), block.getRenderingSeed(at), OverlayTexture.DEFAULT_UV);
        }
        var built = capture.buffer.endNullable();
        if (built == null) return;
        // Frame the full range once. Recentring each planting level would hide the movement.
        if (draft.contains(Properties.LAYERS)) {
            var id = Registries.BLOCK.getId(draft.getBlock());
            if ("botanikos".equals(id.getNamespace())) {
                int layers = draft.get(Properties.LAYERS);
                if ("mowed_lawn_layer".equals(id.getPath())) {
                    high.y = Math.max(high.y, 1f);
                } else {
                    low.y -= (layers - 1) / 8f;
                    high.y += (8 - layers) / 8f;
                }
            }
        }
        mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.bind();
        try { mesh.upload(built); } finally { VertexBuffer.unbind(); }
    }

    void draw(DrawContext dc, Draft draft, int x, int y, int width, int height, float yaw) {
        var mc = MinecraftClient.getInstance();
        if (mc.world == null || !mc.world.isChunkLoaded(draft.pos)) return;
        var baked = mc.getBlockRenderManager().getModel(draft.state());
        if (draft.state() != state || model != baked) build(mc,draft.state(),draft.pos,baked);
        if (mesh == null) return;
        var size = new Vector3f(high).sub(low);
        float radius = Math.max(.25f,(float)Math.hypot(size.x,size.z));
        float scale = Math.min((width-10)/radius, (height-10)/(.93f*size.y+.38f*radius));
        var centre = new Vector3f(high).add(low).mul(.5f);
        var transform = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(dc.getMatrices().peek().getPositionMatrix())
                .translate(x+width*.5f,y+height*.5f,100).scale(scale,-scale,Math.min(64,scale))
                .rotateX((float)Math.toRadians(22)).rotateY((float)Math.toRadians(yaw))
                .translate(-centre.x,-centre.y,-centre.z);
        dc.draw();
        dc.enableScissor(x,y,x+width,y+height);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, PlayerScreenHandler.BLOCK_ATLAS_TEXTURE);
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        mesh.bind();
        try { mesh.draw(transform,RenderSystem.getProjectionMatrix(),RenderSystem.getShader()); }
        finally {
            VertexBuffer.unbind();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            dc.disableScissor();
        }
    }
}
