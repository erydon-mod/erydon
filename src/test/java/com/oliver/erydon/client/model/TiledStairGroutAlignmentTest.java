package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BakedQuadFactory;
import net.minecraft.client.render.model.ModelBakeSettings;
import net.minecraft.client.render.model.ModelRotation;
import net.minecraft.client.render.model.json.JsonUnbakedModel;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.AffineTransformation;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TiledStairGroutAlignmentTest {
    private static final double EPSILON = 0.000005;

    @Test
    void bakedTreadsRisersAndCubesUseTheSameWorldGridAtEachResolution() throws Exception {
        JsonObject cube = readJson("assets/erydon/blockstates/calacattum_tiled_block.json")
                .getAsJsonObject("variants").getAsJsonObject("");
        var stairs = new ArrayList<JsonObject>();
        for (String form : List.of("stairs", "stairs_shallow_bottom", "stairs_shallow_top")) {
            JsonObject variants = readJson("assets/erydon/blockstates/calacattum_tiled_" + form + ".json")
                    .getAsJsonObject("variants");
            assertEquals(40, variants.size(), form);
            stairs.add(variants);
        }
        for (int size : new int[]{16, 32, 64}) {
            try (var stoneContents = contents("stone", size); var groutContents = contents("grout", size)) {
                Identifier atlas = new Identifier("erydon", "tiled_alignment_atlas");
                Sprite stone = new Sprite(atlas, stoneContents, 512, 512, 64, 128) { };
                Sprite grout = new Sprite(atlas, groutContents, 512, 512, 256, 320) { };
                double width = (size == 16 ? 1.0 : 2.0) / size;
                verifyModel("cube", cube, stone, grout, width);
                for (JsonObject variants : stairs) {
                    for (var variant : variants.entrySet()) {
                        verifyModel(variant.getKey(), variant.getValue().getAsJsonObject(), stone, grout, width);
                    }
                }
            }
        }
    }

    private static void verifyModel(String label, JsonObject definition,
                                    Sprite stone, Sprite grout, double width) throws Exception {
        Identifier id = new Identifier(definition.get("model").getAsString());
        ModelBakeSettings settings = settings(definition);
        var factory = new BakedQuadFactory();
        JsonUnbakedModel model = inheritedGeometry(id);
        assertFalse(model.getElements().isEmpty(), id::toString);
        for (var element : model.getElements()) {
            for (var face : element.faces.entrySet()) {
                BakedQuad source = factory.bake(element.from, element.to, face.getValue(), stone, face.getKey(),
                        settings, element.rotation, element.shade, id);
                verifyFace(id + " " + label + " " + source.getFace(), source, grout, width);
            }
        }
    }

    private static JsonUnbakedModel inheritedGeometry(Identifier id) throws Exception {
        JsonObject json = readJson("assets/" + id.getNamespace() + "/models/" + id.getPath() + ".json");
        if (json.has("elements")) return JsonUnbakedModel.deserialize(json.toString());
        assertTrue(json.has("parent"), id::toString);
        return inheritedGeometry(new Identifier(json.get("parent").getAsString()));
    }

    private static void verifyFace(String label, BakedQuad source, Sprite grout, double width) {
        Direction face = source.getFace();
        List<Vertex> vertices = vertices(source);
        var fragments = SpiralStairCtmGeometry.split(face, vertices);
        assertFalse(fragments.isEmpty(), label);
        int expectedOrientation = switch (face) {
            case NORTH, EAST -> 1;
            case DOWN -> 2;
            default -> 0;
        };

        var preview = new ArrayList<BakedQuad>();
        SynapheiaGroutPreviewModel.appendGrout(source, grout, preview);
        var previewPieces = preview.stream().map(quad -> new SynapheiaGrout.Piece(
                vertices(quad), quad.getSprite() == grout)).toList();
        int previewPiecesInGrid = 0;
        for (var fragment : fragments) {
            var cell = new SynapheiaCellGeometry.Cell(fragment.cellS(), fragment.cellT());
            var projected = fragment.spriteVertices(face);
            Bounds sourceBounds = bounds(projected, face, cell);
            var partition = SynapheiaGrout.partition(projected, source.getSprite().getContents().getWidth(), face, true);
            assertEquals(expectedOrientation, partition.orientation(), label);
            verifyPieces("Placed " + label, partition.pieces(), face, cell, sourceBounds, width);

            var inCell = previewPieces.stream()
                    .filter(piece -> bounds(piece.vertices(), face, cell).insideTextureCell()).toList();
            verifyPieces("Preview " + label, inCell, face, cell, sourceBounds, width);
            previewPiecesInGrid += inCell.size();
        }
        assertEquals(previewPieces.size(), previewPiecesInGrid, label);
    }

    private static void verifyPieces(String label, List<SynapheiaGrout.Piece> pieces, Direction face,
                                     SynapheiaCellGeometry.Cell cell, Bounds source, double width) {
        double total = 0;
        double grout = 0;
        for (var piece : pieces) {
            Bounds part = bounds(piece.vertices(), face, cell);
            total += part.area();
            if (piece.grout()) {
                assertTrue(part.maxU <= width + EPSILON || part.maxV <= width + EPSILON, label);
                grout += part.area();
            } else {
                assertTrue(part.minU >= width - EPSILON && part.minV >= width - EPSILON, label);
            }
        }
        double stripU = Math.max(0, Math.min(width, source.maxU) - source.minU);
        double stripV = Math.max(0, Math.min(width, source.maxV) - source.minV);
        assertEquals(source.area(), total, EPSILON, label);
        assertEquals(stripU * (source.maxV - source.minV)
                + stripV * (source.maxU - source.minU - stripU), grout, EPSILON, label);
    }

    private static Bounds bounds(List<Vertex> vertices, Direction face, SynapheiaCellGeometry.Cell cell) {
        double minU = Double.POSITIVE_INFINITY, maxU = Double.NEGATIVE_INFINITY;
        double minV = Double.POSITIVE_INFINITY, maxV = Double.NEGATIVE_INFINITY;
        for (Vertex vertex : vertices) {
            double u = (face.getAxis() == Direction.Axis.X ? vertex.z() : vertex.x()) - cell.cellS();
            double v = face.getAxis().isVertical() ? vertex.z() - cell.cellT() : 1 + cell.cellT() - vertex.y();
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
            minV = Math.min(minV, v);
            maxV = Math.max(maxV, v);
        }
        return new Bounds(minU, maxU, minV, maxV);
    }

    private record Bounds(double minU, double maxU, double minV, double maxV) {
        double area() {
            return (maxU - minU) * (maxV - minV);
        }

        boolean insideTextureCell() {
            return minU >= -EPSILON && minV >= -EPSILON && maxU <= 1 + EPSILON && maxV <= 1 + EPSILON;
        }
    }

    private static List<Vertex> vertices(BakedQuad quad) {
        var vertices = new ArrayList<Vertex>(4);
        int[] data = quad.getVertexData();
        for (int i = 0; i < 32; i += 8) {
            vertices.add(new Vertex(Float.intBitsToFloat(data[i]), Float.intBitsToFloat(data[i + 1]),
                    Float.intBitsToFloat(data[i + 2]), data[i + 3], data[i + 6], false, 0, 0, 0));
        }
        return vertices;
    }

    private static ModelBakeSettings settings(JsonObject definition) {
        ModelRotation rotation = ModelRotation.get(definition.has("x") ? definition.get("x").getAsInt() : 0,
                definition.has("y") ? definition.get("y").getAsInt() : 0);
        boolean uvlock = definition.has("uvlock") && definition.get("uvlock").getAsBoolean();
        return new ModelBakeSettings() {
            @Override public AffineTransformation getRotation() {
                return rotation.getRotation();
            }

            @Override public boolean isUvLocked() {
                return uvlock;
            }
        };
    }

    private static SpriteContents contents(String name, int size) {
        return new SpriteContents(new Identifier("erydon", "tiled_alignment_" + name),
                new SpriteDimensions(size, size), new NativeImage(size, size, false), AnimationResourceMetadata.EMPTY);
    }

    private static JsonObject readJson(String path) throws Exception {
        var input = TiledStairGroutAlignmentTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(input, path);
        try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
