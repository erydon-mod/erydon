package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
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
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/** Real vanilla bake buckets, replacement geometry, retained glazing and prepared corner cuts. */
final class WindowMeshLaunchChecks {
    private WindowMeshLaunchChecks() { }

    static BakedModel run(Sprite headSprite) throws Exception {
        BakedModel head = null;
        try (var stream = WindowMeshLaunchChecks.class.getResourceAsStream("/assets/erydon/meshes/windows.json")) {
            var entries = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            require(entries.size() == 12, "Expected nine shells and three corner guards");
            int count = 0;
            for (int size : new int[]{16, 32, 64}) {
                try (SpriteContents contents = new SpriteContents(new Identifier("erydon", "block/aganite_block"),
                        new SpriteDimensions(size, size), new NativeImage(size, size, false), AnimationResourceMetadata.EMPTY)) {
                    Sprite sprite = new Sprite(new Identifier("erydon", "window_atlas"), contents,
                            4 * size, 4 * size, size, size) {};
                    for (var entry : entries.entrySet()) {
                        String path = "block/window/" + entry.getKey();
                        if (path.endsWith("_open_corner_post")) continue;
                        Identifier parent = new Identifier("erydon", path);
                        String childPath = path.replace("/window_", "/aganite_window_");
                        Identifier child = new Identifier("erydon", childPath);
                        require(WindowMeshBaker.parentPath(child).equals(path), "Unrecognized child " + child);
                        var json = entry.getValue().getAsJsonObject();
                        byte[] raw;
                        try (var source = WindowMeshLaunchChecks.class.getResourceAsStream("/assets/erydon/models/" + path + ".json")) {
                            raw = source.readAllBytes();
                        }
                        require(WindowMeshBaker.checked(parent, json, new byte[]{1}) == null, "Changed master accepted");
                        var template = WindowMeshBaker.checked(parent, json, raw);
                        require(template != null, "Rejected native master " + path);
                        var model = JsonUnbakedModel.deserialize(new StringReader(new String(raw, StandardCharsets.UTF_8)));
                        boolean gothic = path.endsWith("_gothic_head");
                        BakedModel result = bake(template, model, gothic && size == 16 ? headSprite : sprite);
                        if (gothic && size == 16) head = result;
                        count++;
                    }
                }
            }
            require(count == 33 && head != null, "Missing window mesh cases");
            System.out.println("ERYDON_WINDOW_MESH_OK cases=" + count + " atlas=16,32,64 cornerCuts=checked");
        }
        return head;
    }

    private static BakedModel bake(WindowMeshBaker.Template template, JsonUnbakedModel model, Sprite sprite) {
        var sides = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (Direction side : Direction.values()) sides.put(side, new ArrayList<>());
        var general = new ArrayList<BakedQuad>();
        var retained = new ArrayList<BakedQuad>();
        var factory = new BakedQuadFactory();
        int index = 0;
        for (var element : model.getElements()) {
            for (var pair : element.faces.entrySet()) {
                var face = pair.getValue();
                var baked = factory.bake(element.from, element.to, face, sprite, pair.getKey(),
                        ModelRotation.X0_Y0, element.rotation, element.shade, template.parent());
                (face.cullFace == null ? general : sides.get(face.cullFace)).add(baked);
                if (!template.selected().get(index)) retained.add(baked);
            }
            index++;
        }
        var original = new BasicBakedModel(general, sides, true, true, true, sprite,
                ModelTransformation.NONE, ModelOverrideList.EMPTY);
        BakedModel result = template.replace(original, model, sprite);
        require(result != original, "Unexpected window fallback " + template.parent());
        List<BakedQuad> all = new ArrayList<>(result.getQuads(null, null, Random.create(0)));
        for (Direction side : Direction.values()) all.addAll(result.getQuads(null, side, Random.create(0)));
        require(all.size() == retained.size() + template.faces().size() && all.containsAll(retained),
                "Authored glazing, leading or trim changed " + template.parent());
        for (var face : all) if (!retained.contains(face)) {
            require(face.getSprite() == sprite && face.getColorIndex() == -1 && face.hasShade(), "Lost stone material");
            for (int offset = 0; offset < 32; offset += 8) {
                float u = Float.intBitsToFloat(face.getVertexData()[offset + 4]);
                float v = Float.intBitsToFloat(face.getVertexData()[offset + 5]);
                require(u >= sprite.getMinU() && u <= sprite.getMaxU()
                        && v >= sprite.getMinV() && v <= sprite.getMaxV(), "Window escaped atlas tile");
            }
        }
        if (result instanceof WindowBottomRail.CornerCuts cuts) {
            boolean post = template.parent().getPath().endsWith("_mid");
            boolean sill = template.parent().getPath().endsWith("_sill");
            for (boolean right : new boolean[]{false, true}) for (boolean alternate : new boolean[]{false, true}) {
                var part = right ? alternate ? cuts.alternateRight : cuts.right : alternate ? cuts.alternateLeft : cuts.left;
                var quads = part.getQuads(null, null, Random.create(0));
                require(!quads.isEmpty(), "Empty window corner");
                int joined = 0;
                for (BakedQuad quad : quads) for (int at = 0; at < 32; at += 8) {
                    int[] data = quad.getVertexData();
                    float x = Float.intBitsToFloat(data[at]);
                    float y = Float.intBitsToFloat(data[at + 1]);
                    float z = Float.intBitsToFloat(data[at + 2]);
                    if (sill && alternate) { x = 1 - x; z = .25f - z; }
                    float margin = (right ? 1 - x : x) - (post ? .25f : z);
                    require(margin >= -1e-6f, "Intersecting window arms");
                    if (Math.abs(margin) < 1e-6f) joined++;
                    require(!alternate || post || sill || y >= 1.5f / 16 - 1e-6f, "Corner cuts cross the bottom rail");
                }
                require(joined > 0, "Corner does not meet its neighbour");
            }
            if (sill) verifySillSelection(template.parent(), cuts, model, sprite);
        }
        return result;
    }

    private static void verifySillSelection(Identifier parent, WindowBottomRail.CornerCuts cuts,
                                            JsonUnbakedModel model, Sprite sprite) {
        var seed = net.minecraft.registry.Registries.BLOCK.get(new Identifier("erydon", "aganite_window_french_georgian")).getDefaultState();
        var wrapped = WindowBottomRail.wrapSill(cuts, model, ignored -> sprite, ModelRotation.X0_Y0, parent, seed);
        for (var corner : WindowFrenchGeorgianBlock.Corner.values())
            for (var side : WindowFrenchGeorgianBlock.SillSide.values()) {
                var state = seed.with(WindowFrenchGeorgianBlock.CORNER, corner).with(WindowFrenchGeorgianBlock.SILL_SIDE, side);
                Direction primary = state.get(WindowFrenchGeorgianBlock.FACING);
                Direction secondary = corner.secondaryFacing(primary);
                for (Direction facing : new Direction[]{primary, secondary}) {
                    if (facing == null) continue;
                    BakedModel expected = wrapped;
                    if (secondary != null && side != WindowFrenchGeorgianBlock.SillSide.NONE) {
                        boolean right = (corner == WindowFrenchGeorgianBlock.Corner.RIGHT) == (facing == primary);
                        expected = side == WindowFrenchGeorgianBlock.SillSide.OUTWARD
                                ? right ? cuts.right : cuts.left : right ? cuts.alternateRight : cuts.alternateLeft;
                    }
                    require(WindowBottomRail.georgianArm(wrapped, true, state, facing) == expected, "Wrong sill arm");
                }
            }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
