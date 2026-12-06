package com.oliver.erydon.block;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.function.Predicate;

/** Builds a shared shape from a bundled element template; never reads the client's resource pack. */
final class AuthoredModelShape {
    private static final double EPS = 1e-8;

    private AuthoredModelShape() {}

    static VoxelShape rotateClockwise(VoxelShape shape) {
        var boxes = new ArrayList<double[]>();
        shape.forEachBox((x0, y0, z0, x1, y1, z1) ->
                boxes.add(new double[]{1 - z1, y0, x0, 1 - z0, y1, x1}));
        return AlcoveVoxelShapes.fromBoxes(boxes, true);
    }

    static VoxelShape load(String modelPath, Predicate<JsonObject> include) {
        return load(modelPath, include, 32);
    }

    static VoxelShape load(String modelPath, Predicate<JsonObject> include, int resolution) {
        String resource = "/assets/erydon/models/block/" + modelPath + ".json";
        var stream = AuthoredModelShape.class.getResourceAsStream(resource);
        if (stream == null) throw new IllegalStateException("Missing interaction model " + resource);
        var elements = new ArrayList<Element>();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            for (var value : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements")) {
                var json = value.getAsJsonObject();
                if (include.test(json)) elements.add(new Element(json));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read interaction model " + resource, exception);
        }
        if (elements.stream().allMatch(Element::axisAlignedSolid)) {
            var boxes = new ArrayList<double[]>(elements.size());
            for (var element : elements) boxes.add(element.exactBounds());
            return AlcoveVoxelShapes.fromBoxes(boxes, true);
        }
        double[] outer = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (var element : elements) {
            var bounds = element.exactBounds();
            for (int axis = 0; axis < 3; axis++) {
                outer[axis] = Math.min(outer[axis], bounds[axis]);
                outer[axis + 3] = Math.max(outer[axis + 3], bounds[axis + 3]);
            }
        }
        double[][] coordinates = new double[3][];
        int[] origin = new int[3];
        for (int axis = 0; axis < 3; axis++) {
            int lo = (int) Math.floor(outer[axis] * resolution + EPS);
            int hi = (int) Math.ceil(outer[axis + 3] * resolution - EPS);
            origin[axis] = lo;
            double[] values = new double[hi - lo + 1];
            for (int n = 0; n < values.length; n++) values[n] = (lo + n) / (double) resolution;
            // Retain exact outer limits, including lips a fraction of a pixel outside the cell.
            values[0] = outer[axis];
            values[values.length - 1] = outer[axis + 3];
            coordinates[axis] = values;
        }
        BitSetVoxelSet cells = new BitSetVoxelSet(coordinates[0].length - 1, coordinates[1].length - 1, coordinates[2].length - 1);
        for (Element element : elements) element.scan(cells, origin, 16.0 / resolution);
        return AlcoveVoxelShapes.fromGrid(cells, coordinates[0], coordinates[1], coordinates[2]);
    }

    /** A Minecraft element rotates about a single axis. In the other two axes it is a rectangle. */
    private static final class Element {
        private final double[] center = new double[3], half = new double[3], extent = new double[3];
        private final int u, v;
        private final double cos, sin, projectedWidth;
        private final boolean plane;

        Element(JsonObject json) {
            JsonArray from = json.getAsJsonArray("from"), to = json.getAsJsonArray("to");
            JsonObject rotation = json.getAsJsonObject("rotation");
            int axis = rotation == null ? 1 : "xyz".indexOf(rotation.get("axis").getAsString());
            if (axis < 0) throw new IllegalArgumentException("Unknown model rotation axis");
            u = (axis + 1) % 3;
            v = (axis + 2) % 3;
            double angle = rotation == null ? 0 : Math.toRadians(rotation.get("angle").getAsDouble());
            cos = Math.cos(angle);
            sin = Math.sin(angle);
            projectedWidth = Math.abs(cos) + Math.abs(sin);
            boolean flat = false;
            for (int i = 0; i < 3; i++) {
                double a = from.get(i).getAsDouble(), b = to.get(i).getAsDouble();
                center[i] = (a + b) * .5;
                half[i] = Math.abs(b - a) * .5;
                if (half[i] == 0) {
                    // A visible crossed fire plane can be picked from either side.
                    flat = true;
                    half[i] = 1.0 / 128;
                }
            }
            plane = flat;
            if (rotation != null && angle != 0) {
                JsonArray origin = rotation.getAsJsonArray("origin");
                double ou = origin.get(u).getAsDouble(), ov = origin.get(v).getAsDouble();
                double du = center[u] - ou, dv = center[v] - ov;
                double scale = rotation.has("rescale") && rotation.get("rescale").getAsBoolean() ? 1 / cos : 1;
                center[u] = ou + (cos * du - sin * dv) * scale;
                center[v] = ov + (sin * du + cos * dv) * scale;
                half[u] *= scale;
                half[v] *= scale;
            }
            extent[axis] = half[axis];
            extent[u] = Math.abs(cos) * half[u] + Math.abs(sin) * half[v];
            extent[v] = Math.abs(sin) * half[u] + Math.abs(cos) * half[v];
        }

        boolean axisAlignedSolid() { return sin == 0 && !plane; }

        double[] exactBounds() {
            double[] box = new double[6];
            for (int i = 0; i < 3; i++) {
                box[i] = (center[i] - extent[i]) / 16;
                box[i + 3] = (center[i] + extent[i]) / 16;
            }
            return box;
        }

        void scan(BitSetVoxelSet cells, int[] origin, double step) {
            int[] lo = new int[3], hi = new int[3];
            for (int i = 0; i < 3; i++) {
                lo[i] = (int) Math.floor((center[i] - extent[i]) / step + EPS);
                hi[i] = (int) Math.ceil((center[i] + extent[i]) / step - EPS);
            }
            double[] delta = new double[3];
            for (int x = lo[0]; x < hi[0]; x++) {
                delta[0] = (x + .5) * step - center[0];
                for (int y = lo[1]; y < hi[1]; y++) {
                    delta[1] = (y + .5) * step - center[1];
                    for (int z = lo[2]; z < hi[2]; z++) {
                        delta[2] = (z + .5) * step - center[2];
                        // The cell-range test already checked the world axes. The remaining
                        // separating axes are the two rotated face normals of the element.
                        if (Math.abs(cos * delta[u] + sin * delta[v]) < half[u] + step * .5 * projectedWidth - EPS
                                && Math.abs(-sin * delta[u] + cos * delta[v]) < half[v] + step * .5 * projectedWidth - EPS) {
                            cells.set(x - origin[0], y - origin[1], z - origin[2]);
                        }
                    }
                }
            }
        }
    }
}
