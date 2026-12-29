package com.oliver.erydon.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.Erydon;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.render.model.ModelRotation;
import net.minecraft.client.render.model.json.JsonUnbakedModel;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Sparse, offline-compiled face replacements. Applied once, before material pooling. */
public final class SurfaceMeshes {
    private static final Direction[] SIDES = Direction.values();

    private SurfaceMeshes() { }

    // The plan addresses the exact bytes of a geometry master. Packs can still
    // change any sprite, replace a master, or supply a child's own geometry.
    static JsonObject read(String kind) {
        if (!ErydonRawModelLoadingPlugin.sharedGeometryEnabled()) return new JsonObject();
        String file = "/assets/erydon/meshes/surfaces/" + kind + ".json";
        try (var input = SurfaceMeshes.class.getResourceAsStream(file)) {
            if (input == null) throw new IOException("Missing " + file);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException failure) {
            Erydon.LOGGER.warn("Cannot read {}. Using authored surfaces.", file, failure);
            return new JsonObject();
        }
    }

    static JsonObject rawPlans(ResourceManager resources, Identifier back) {
        JsonObject plans = read("raw");
        byte[] bytes = null;
        if (back != null && plans.size() > 0) {
            var active = resources.getResource(back);
            if (active.isPresent()) {
                try (var input = active.get().getInputStream()) {
                    bytes = input.readAllBytes();
                } catch (IOException failure) {
                    Erydon.LOGGER.warn("Cannot verify alcove back. Keeping original joints.", failure);
                }
            }
        }
        checkBack(plans, bytes);
        return plans;
    }

    static void checkBack(JsonObject plans, byte[] bytes) {
        String digest = bytes == null ? null : PlanarMeshFace.digest(bytes);
        plans.entrySet().removeIf(entry -> {
            var back = entry.getValue().getAsJsonObject().get("back");
            return back != null && !back.getAsString().equals(digest);
        });
    }

    static JsonElement raw(JsonObject plans, String path, byte[] bytes) {
        JsonElement original = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
        if (!plans.has(path)) return original;
        try {
            JsonObject plan = plans.getAsJsonObject(path);
            if (!PlanarMeshFace.matches(plan, bytes)) return original;
            JsonObject result = original.getAsJsonObject().deepCopy();
            JsonArray elements = result.getAsJsonArray("elements");
            for (var entry : plan.getAsJsonArray("groups")) {
                JsonArray group = entry.getAsJsonArray();
                JsonObject material = null;
                for (var id : group.get(0).getAsJsonArray()) {
                    int index = id.getAsInt();
                    var faces = elements.get(index / 6).getAsJsonObject().getAsJsonObject("faces");
                    material = faces.remove(SIDES[index % 6].getName()).getAsJsonObject();
                }
                if (material == null) return original;
                material.remove("erydon_normal_offset");
                // Keep group indices intact. Appended faces have already been
                // transformed to component coordinates by the mesh compiler.
                for (var piece : group.get(1).getAsJsonArray()) {
                    JsonArray points = piece.getAsJsonArray().deepCopy();
                    if (points.size() == 3) points.add(points.get(2));
                    if (points.size() != 4) return original;
                    JsonObject face = material.deepCopy();
                    face.add("erydon_vertices", points);
                    JsonObject faces = new JsonObject();
                    faces.add("north", face);
                    JsonObject element = new JsonObject();
                    element.add("from", vector(0));
                    element.add("to", vector(16));
                    element.add("faces", faces);
                    elements.add(element);
                }
            }
            return result;
        } catch (RuntimeException failure) {
            Erydon.LOGGER.warn("Skipping invalid raw mesh for {}.", path, failure);
            return original;
        }
    }

    private static JsonArray vector(int value) {
        var result = new JsonArray(3);
        for (int i = 0; i < 3; i++) result.add(value);
        return result;
    }

    public static void register() {
        // Fabric initializes ordinary plugins before preparable ones. Use the
        // override phase so shared geometry pools the new surfaces, never the old bake.
        PreparableModelLoadingPlugin.register(
                (resources, executor) -> CompletableFuture.supplyAsync(() -> prepare(resources), executor),
                (plans, context) -> context.modifyModelAfterBake().register(ModelModifier.OVERRIDE_PHASE, (model, bake) -> {
                    Identifier id = bake.id();
                    if (plans.isEmpty() || id == null || !Erydon.MOD_ID.equals(id.getNamespace())
                            || !id.getPath().startsWith("block/") || !(model instanceof BasicBakedModel)
                            || bake.settings() != ModelRotation.X0_Y0
                            || !(bake.sourceModel() instanceof JsonUnbakedModel child)) return model;
                    Template direct = plans.get(id);
                    if (direct != null) return direct.bind(model, child);
                    var dependencies = child.getModelDependencies();
                    if (dependencies.size() != 1) return model;
                    Identifier parent = dependencies.iterator().next();
                    Template plan = plans.get(parent);
                    if (plan == null || !(bake.baker().getOrLoadModel(parent) instanceof JsonUnbakedModel master)
                            || child.getElements() != master.getElements()) return model;
                    return plan.bind(model, child);
                }));
    }

    static Map<Identifier, Template> prepare(ResourceManager resources) {
        Map<Identifier, Template> result = new HashMap<>();
        for (var entry : read("standard").entrySet()) {
            String path = entry.getKey();
            var file = new Identifier(Erydon.MOD_ID, path);
            var resource = resources.getResource(file);
            if (resource.isEmpty()) continue;
            try (var input = resource.get().getInputStream()) {
                JsonObject plan = entry.getValue().getAsJsonObject();
                if (!PlanarMeshFace.matches(plan, input.readAllBytes())) continue;
                String name = path.substring("models/".length(), path.length() - ".json".length());
                result.put(new Identifier(Erydon.MOD_ID, name), Template.parse(plan));
            } catch (IOException | RuntimeException failure) {
                Erydon.LOGGER.warn("Skipping invalid surface mesh for {}.", file, failure);
            }
        }
        return Map.copyOf(result);
    }

    record Region(int[] ids, List<PlanarMeshFace> pieces) { }

    /** Keep each side joined to its cap, preserving its exact atlas UV, shade and normal. */
    record Endpoint(int axis, float from, float to) {
        BakedQuad adjust(BakedQuad source) {
            int[] data = source.getVertexData();
            int[] copy = null;
            for (int slot = axis; slot < data.length; slot += 8) {
                if (Math.abs(Float.intBitsToFloat(data[slot]) - from) > 1e-6f) continue;
                if (copy == null) copy = data.clone();
                copy[slot] = Float.floatToRawIntBits(to);
            }
            return copy == null ? source : new BakedQuad(copy, source.getColorIndex(),
                    source.getFace(), source.getSprite(), source.hasShade());
        }
    }

    record Template(List<Region> regions, int addressCount, Map<Integer, Endpoint> moves) {
        static Template parse(JsonObject plan) {
            List<Region> regions = new ArrayList<>();
            int count = 0;
            for (var entry : plan.getAsJsonArray("groups")) {
                JsonArray group = entry.getAsJsonArray();
                JsonArray indices = group.get(0).getAsJsonArray();
                int[] ids = new int[indices.size()];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = indices.get(i).getAsInt();
                    count = Math.max(count, ids[i] + 1);
                }
                List<PlanarMeshFace> pieces = new ArrayList<>();
                for (var piece : group.get(1).getAsJsonArray()) {
                    pieces.add(new PlanarMeshFace(piece.getAsJsonArray()));
                }
                regions.add(new Region(ids, List.copyOf(pieces)));
            }
            Map<Integer, Endpoint> moves = new HashMap<>();
            if (plan.has("moves")) {
                for (var entry : plan.getAsJsonArray("moves")) {
                    JsonArray move = entry.getAsJsonArray();
                    moves.put(move.get(0).getAsInt(), new Endpoint(move.get(1).getAsInt(),
                            move.get(2).getAsFloat() / 16, move.get(3).getAsFloat() / 16));
                }
            }
            return new Template(List.copyOf(regions), count, Map.copyOf(moves));
        }

        BakedModel bind(BakedModel model, JsonUnbakedModel child) {
            // Vanilla appends in element order within each culling bucket.
            // Reject mismatched bakes before replacing any part of the model.
            if (addressCount > child.getElements().size() * 6) return model;
            var buckets = new HashMap<Direction, Iterator<BakedQuad>>();
            var sides = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
            var general = new ArrayList<BakedQuad>();
            Random random = Random.create(0);
            buckets.put(null, model.getQuads(null, null, random).iterator());
            for (Direction face : SIDES) {
                buckets.put(face, model.getQuads(null, face, random).iterator());
                sides.put(face, new ArrayList<>());
            }
            var selected = new boolean[addressCount];
            var sources = new BakedQuad[addressCount];
            for (var region : regions) {
                for (int id : region.ids) selected[id] = true;
            }
            int elementIndex = 0;
            for (var element : child.getElements()) {
                Endpoint move = moves.isEmpty() ? null : moves.get(elementIndex);
                for (var face : element.faces.entrySet()) {
                    int id = elementIndex * 6 + face.getKey().ordinal();
                    Direction cull = face.getValue().cullFace;
                    var bucket = buckets.get(cull);
                    if (!bucket.hasNext()) return model;
                    BakedQuad quad = bucket.next();
                    if (id < addressCount && selected[id]) {
                        if (quad.getColorIndex() != -1 || !quad.hasShade()) return model;
                        sources[id] = quad;
                    } else {
                        (cull == null ? general : sides.get(cull)).add(move == null ? quad : move.adjust(quad));
                    }
                }
                elementIndex++;
            }
            if (buckets.values().stream().anyMatch(Iterator::hasNext)) return model;
            for (var region : regions) {
                int first = region.ids[0];
                BakedQuad source = sources[first];
                if (source == null) return model;
                Direction cull = child.getElements().get(first / 6).faces.get(SIDES[first % 6]).cullFace;
                for (int id : region.ids) {
                    if (sources[id] == null || sources[id].getSprite() != source.getSprite()) return model;
                }
                for (var face : region.pieces) {
                    (cull == null ? general : sides.get(cull)).add(face.bake(source.getSprite()));
                }
            }
            return new BasicBakedModel(List.copyOf(general), sides, model.useAmbientOcclusion(), model.hasDepth(),
                    model.isSideLit(), model.getParticleSprite(), model.getTransformation(), model.getOverrides());
        }
    }
}
