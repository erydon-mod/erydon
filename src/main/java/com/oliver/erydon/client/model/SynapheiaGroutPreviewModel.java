package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Gives item icons and tools the same joint without requiring a precomposited sprite. */
final class SynapheiaGroutPreviewModel extends ForwardingBakedModel {
    private final SynapheiaManifest.Rule rule;
    private volatile Mesh itemMesh;

    SynapheiaGroutPreviewModel(BakedModel wrapped, SynapheiaManifest.Rule rule) {
        this.wrapped = wrapped;
        this.rule = rule;
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, Random random) {
        return withGrout(wrapped.getQuads(state, face, random), rule);
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
        Mesh mesh = itemMesh;
        if (mesh == null) {
            var renderer = RendererAccess.INSTANCE.getRenderer();
            if (renderer == null) {
                wrapped.emitItemQuads(stack, randomSupplier, context);
                return;
            }
            var builder = renderer.meshBuilder();
            var emitter = builder.getEmitter();
            Sprite stock = wrapped.getParticleSprite();
            Sprite grout = rule.grout().sprite(stock.getContents().getWidth());
            context.pushTransform(quad -> {
                Direction face = quad.nominalFace() == null ? quad.lightFace() : quad.nominalFace();
                if (!forEachPiece(vertices(quad, stock), face, stock, grout,
                        (vertices, sprite) -> emit(emitter, quad, vertices, sprite))) {
                    emitter.copyFrom(quad);
                    emitter.emit();
                }
                return false;
            });
            try {
                wrapped.emitItemQuads(stack, randomSupplier, context);
            } finally {
                context.popTransform();
            }
            mesh = builder.build();
            itemMesh = mesh;
        }
        mesh.outputTo(context.getEmitter());
    }

    static List<BakedQuad> withGrout(List<BakedQuad> source, SynapheiaManifest.Rule rule) {
        if (source.isEmpty() || rule == null) {
            return source;
        }
        List<BakedQuad> result = new ArrayList<>(source.size() * 3);
        for (BakedQuad quad : source) {
            appendGrout(quad, rule.grout().sprite(quad.getSprite().getContents().getWidth()), result);
        }
        return List.copyOf(result);
    }

    static void appendGrout(BakedQuad quad, Sprite grout, List<BakedQuad> output) {
        if (!forEachPiece(vertices(quad), quad.getFace(), quad.getSprite(), grout,
                (vertices, sprite) -> output.add(bake(quad, vertices, sprite)))) {
            output.add(quad);
        }
    }

    private static boolean forEachPiece(List<Vertex> vertices, Direction face, Sprite stock, Sprite grout,
                                        BiConsumer<List<Vertex>, Sprite> output) {
        var pieces = previewPieces(vertices, face, stock.getContents().getWidth());
        for (var piece : pieces) {
            Sprite sprite = piece.grout() ? grout : stock;
            var corners = piece.vertices();
            if (corners.size() == 4) {
                output.accept(corners, sprite);
            } else {
                for (int index = 1; index + 1 < corners.size(); index++) {
                    output.accept(SynapheiaRepeatBakedModel.padTriangle(
                            corners.get(0), corners.get(index), corners.get(index + 1)), sprite);
                }
            }
        }
        return !pieces.isEmpty();
    }

    private static List<SynapheiaGrout.Piece> previewPieces(List<Vertex> vertices, Direction face, int width) {
        // Lower shallow stairs extend below their block. Match the placed model's
        // UV and grout grid when the preview also enters a neighbouring texture cell.
        for (Vertex vertex : vertices) {
            float s = SpiralStairCtmGeometry.textureS(face, vertex.x(), vertex.y(), vertex.z());
            float t = SpiralStairCtmGeometry.textureT(face, vertex.x(), vertex.y(), vertex.z());
            if (outsideCell(s) || outsideCell(t)) {
                var fragments = SpiralStairCtmGeometry.splitPreservingThinSurfaces(face, vertices);
                if (fragments.isEmpty()) break;
                var pieces = new ArrayList<SynapheiaGrout.Piece>(fragments.size() * 3);
                for (var fragment : fragments) {
                    pieces.addAll(SynapheiaGrout.split(fragment.spriteVertices(face), width, face));
                }
                return pieces;
            }
        }
        return SynapheiaGrout.split(vertices, width, face);
    }

    private static boolean outsideCell(float coordinate) {
        return coordinate < -SpiralStairCtmGeometry.CELL_SNAP_EPSILON
                || coordinate > 1.0F + SpiralStairCtmGeometry.CELL_SNAP_EPSILON;
    }

    private static List<Vertex> vertices(MutableQuadView quad, Sprite sprite) {
        List<Vertex> vertices = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            boolean normal = quad.hasNormal(i);
            vertices.add(new Vertex(quad.x(i), quad.y(i), quad.z(i), quad.color(i), quad.lightmap(i), normal,
                    normal ? quad.normalX(i) : 0, normal ? quad.normalY(i) : 0, normal ? quad.normalZ(i) : 0,
                    normalized(quad.u(i), sprite.getMinU(), sprite.getMaxU()),
                    normalized(quad.v(i), sprite.getMinV(), sprite.getMaxV())));
        }
        return vertices;
    }

    private static List<Vertex> vertices(BakedQuad quad) {
        Sprite sprite = quad.getSprite();
        int[] data = quad.getVertexData();
        List<Vertex> vertices = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            int offset = i * 8;
            int normal = data[offset + 7];
            vertices.add(new Vertex(
                    value(data, offset), value(data, offset + 1), value(data, offset + 2),
                    data[offset + 3], data[offset + 6], normal != 0,
                    (byte) normal / 127.0F, (byte) (normal >> 8) / 127.0F, (byte) (normal >> 16) / 127.0F,
                    normalized(value(data, offset + 4), sprite.getMinU(), sprite.getMaxU()),
                    normalized(value(data, offset + 5), sprite.getMinV(), sprite.getMaxV())));
        }
        return vertices;
    }

    private static float value(int[] data, int index) {
        return Float.intBitsToFloat(data[index]);
    }

    private static float normalized(float uv, float min, float max) {
        return SpiralStairCtmGeometry.clamp01((uv - min) / (max - min));
    }

    private static void emit(QuadEmitter out, MutableQuadView source, List<Vertex> vertices, Sprite sprite) {
        out.material(source.material());
        out.colorIndex(source.colorIndex());
        out.tag(source.tag());
        out.cullFace(source.cullFace());
        out.nominalFace(source.nominalFace());
        for (int i = 0; i < 4; i++) {
            Vertex vertex = vertices.get(i);
            out.pos(i, vertex.x(), vertex.y(), vertex.z());
            out.color(i, vertex.color());
            out.lightmap(i, vertex.lightmap());
            out.uv(i, vertex.sourceU(), vertex.sourceV());
            if (vertex.hasNormal()) {
                out.normal(i, vertex.normalX(), vertex.normalY(), vertex.normalZ());
            }
        }
        out.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);
        out.emit();
    }

    private static BakedQuad bake(BakedQuad source, List<Vertex> vertices, Sprite sprite) {
        int[] data = new int[32];
        for (int i = 0; i < 4; i++) {
            int offset = i * 8;
            Vertex vertex = vertices.get(i);
            data[offset] = Float.floatToRawIntBits(vertex.x());
            data[offset + 1] = Float.floatToRawIntBits(vertex.y());
            data[offset + 2] = Float.floatToRawIntBits(vertex.z());
            data[offset + 3] = vertex.color();
            data[offset + 4] = Float.floatToRawIntBits(sprite.getFrameU(vertex.sourceU() * 16.0F));
            data[offset + 5] = Float.floatToRawIntBits(sprite.getFrameV(vertex.sourceV() * 16.0F));
            data[offset + 6] = vertex.lightmap();
            if (vertex.hasNormal()) {
                data[offset + 7] = normalByte(vertex.normalX())
                        | (normalByte(vertex.normalY()) << 8) | (normalByte(vertex.normalZ()) << 16);
            }
        }
        return new BakedQuad(data, source.getColorIndex(), source.getFace(), sprite, source.hasShade());
    }

    private static int normalByte(float normal) {
        return Math.round(normal * 127.0F) & 0xFF;
    }
}
