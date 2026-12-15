package com.oliver.erydon.block;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.BitSet;
import java.util.TreeSet;

/** Native, horizontal block-model components spanning at most one adjoining cell on each side. */
final class HorizontalModelShape {
    private static final int GRID = 32;
    private static final int WIDTH = 3 * GRID;
    private static final double EPS = 1.0e-7;
    private final double[] heights;
    private final int heightCells;
    private final BitSet cells = new BitSet();
    private double minX = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

    private HorizontalModelShape(double[] heights) {
        this.heights = heights;
        heightCells = heights.length - 1;
    }

    HorizontalModelShape emptyCopy() {
        return new HorizontalModelShape(heights);
    }

    /** Y rotations preserve every authored height. Share those levels across components so
     * a merged rail or capped spiral needs only one grid, including subpixel projecting rims. */
    static HorizontalModelShape[][] readFamily(String... names) {
        JsonArray[] models = new JsonArray[names.length];
        var levels = new TreeSet<Double>();
        for (int i = 0; i < names.length; i++) {
            models[i] = elements(names[i]);
            for (var value : models[i]) {
                var element = value.getAsJsonObject();
                levels.add(element.getAsJsonArray("from").get(1).getAsDouble() / 16);
                levels.add(element.getAsJsonArray("to").get(1).getAsDouble() / 16);
            }
        }
        double[] heights = levels.stream().mapToDouble(Double::doubleValue).toArray();
        var family = new HorizontalModelShape[names.length][];
        for (int i = 0; i < names.length; i++) family[i] = rotations(models[i], names[i], heights, null);
        return family;
    }

    private static JsonArray elements(String name) {
        String resource = "assets/erydon/models/block/" + name + ".json";
        var stream = HorizontalModelShape.class.getClassLoader().getResourceAsStream(resource);
        if (stream == null) throw new IllegalStateException("Missing interaction model " + resource);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements");
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read interaction model " + resource, exception);
        }
    }

    HorizontalModelShape[] obliqueWallArms(String name, GeorgianWallOblique arm) {
        return rotations(elements(name), name, heights, arm);
    }

    private static HorizontalModelShape[] rotations(JsonArray elements, String name, double[] heights,
                                                    GeorgianWallOblique arm) {
        HorizontalModelShape[] rotations = {new HorizontalModelShape(heights), new HorizontalModelShape(heights),
                new HorizontalModelShape(heights), new HorizontalModelShape(heights)};
        for (var value : elements) {
            JsonObject element = value.getAsJsonObject();
            JsonObject rotation = element.getAsJsonObject("rotation");
            if (rotation != null && !rotation.get("axis").getAsString().equals("y"))
                throw new IllegalStateException("Non-horizontal element in " + name);
            var from = element.getAsJsonArray("from");
            var to = element.getAsJsonArray("to");
            int y0 = Arrays.binarySearch(heights, from.get(1).getAsDouble() / 16);
            int y1 = Arrays.binarySearch(heights, to.get(1).getAsDouble() / 16);
            double x0 = from.get(0).getAsDouble() * 2, x1 = to.get(0).getAsDouble() * 2;
            double z0 = from.get(2).getAsDouble() * 2, z1 = to.get(2).getAsDouble() * 2;
            double ox = rotation == null ? 0 : rotation.getAsJsonArray("origin").get(0).getAsDouble() * 2;
            double oz = rotation == null ? 0 : rotation.getAsJsonArray("origin").get(2).getAsDouble() * 2;
            double angle = rotation == null ? 0 : Math.toRadians(rotation.get("angle").getAsDouble());
            double c = Math.cos(angle), s = Math.sin(angle);
            double scale = rotation != null && rotation.has("rescale") && rotation.get("rescale").getAsBoolean()
                    ? 1 / Math.cos(angle) : 1;
            double cx = (x0 + x1) * .5 - ox, cz = (z0 + z1) * .5 - oz;
            double x = ox + (c * cx + s * cz) * scale, z = oz + (c * cz - s * cx) * scale;
            double halfLength = (z1 - z0) * .5 * scale;
            if (arm != null) {
                boolean rail = z1 - z0 > GRID / 2;
                double start = GeorgianWallOblique.northZ((z - halfLength) / GRID, z / GRID, rail) * GRID;
                double end = GeorgianWallOblique.northZ((z + halfLength) / GRID, z / GRID, rail) * GRID;
                halfLength = (end - start) * .5;
                double dx = x - GRID / 2, dz = (start + end - GRID) * .5;
                double cos = Math.cos(arm.angle()), sin = Math.sin(arm.angle());
                x = GRID / 2 + cos * dx + sin * dz;
                z = GRID / 2 + cos * dz - sin * dx;
                c = Math.cos(angle + arm.angle());
                s = Math.sin(angle + arm.angle());
            }
            raster(rotations, x, z, (x1 - x0) * .5 * scale, halfLength, c, s, y0, y1);
        }
        return rotations;
    }

    private static void raster(HorizontalModelShape[] out, double cx, double cz, double hx, double hz,
                               double c, double s, int y0, int y1) {
        if (y1 <= y0 || hx <= 0 || hz <= 0) return;
        double ex = Math.abs(c) * hx + Math.abs(s) * hz;
        double ez = Math.abs(s) * hx + Math.abs(c) * hz;
        double boundX = cx, boundZ = cz, extentX = ex, extentZ = ez;
        for (HorizontalModelShape shape : out) {
            shape.includeBounds(boundX - extentX, boundX + extentX, boundZ - extentZ, boundZ + extentZ);
            double nextX = GRID - boundZ, nextExtent = extentZ;
            boundZ = boundX; boundX = nextX;
            extentZ = extentX; extentX = nextExtent;
        }
        double halfProjectedCell = (Math.abs(c) + Math.abs(s)) * .5;
        // Exact rectangle/cell overlap: enclosing X/Z intervals, then the element's two local axes.
        // The spiral has a 0.004-model-pixel rounding sliver beyond its 3x3 footprint.
        // Trim at that outer footprint instead of turning the seam into an extra cell of ray discovery.
        int loX = Math.max(-GRID, (int) Math.floor(cx - ex + EPS)), hiX = Math.min(2 * GRID, (int) Math.ceil(cx + ex - EPS));
        int loZ = Math.max(-GRID, (int) Math.floor(cz - ez + EPS)), hiZ = Math.min(2 * GRID, (int) Math.ceil(cz + ez - EPS));
        for (int x = loX; x < hiX; x++) {
            for (int z = loZ; z < hiZ; z++) {
                double dx = x + .5 - cx, dz = z + .5 - cz;
                if (Math.abs(c * dx - s * dz) >= hx + halfProjectedCell - EPS
                        || Math.abs(s * dx + c * dz) >= hz + halfProjectedCell - EPS) continue;
                int rx = x, rz = z;
                for (HorizontalModelShape shape : out) {
                    int col = shape.column(rx, rz);
                    shape.cells.set(col + y0, col + y1);
                    int next = GRID - 1 - rz;
                    rz = rx;
                    rx = next;
                }
            }
        }
    }

    private int column(int x, int z) {
        if (x < -GRID || z < -GRID || x >= 2 * GRID || z >= 2 * GRID)
            throw new IllegalArgumentException("Interaction component exceeds neighbouring cells");
        return ((x + GRID) * WIDTH + z + GRID) * heightCells;
    }

    private void includeBounds(double x0, double x1, double z0, double z1) {
        minX = Math.min(minX, x0); maxX = Math.max(maxX, x1);
        minZ = Math.min(minZ, z0); maxZ = Math.max(maxZ, z1);
    }

    void add(HorizontalModelShape piece) {
        cells.or(piece.cells);
        includeBounds(piece.minX, piece.maxX, piece.minZ, piece.maxZ);
    }

    VoxelShape bake() {
        if (cells.isEmpty()) return VoxelShapes.empty();
        int loX = 2 * GRID, hiX = -GRID, loZ = 2 * GRID, hiZ = -GRID;
        for (int i = cells.nextSetBit(0); i >= 0; i = cells.nextSetBit((i / heightCells + 1) * heightCells)) {
            int x = i / heightCells / WIDTH - GRID, z = i / heightCells % WIDTH - GRID;
            loX = Math.min(loX, x); hiX = Math.max(hiX, x);
            loZ = Math.min(loZ, z); hiZ = Math.max(hiZ, z);
        }
        BitSetVoxelSet grid = new BitSetVoxelSet(hiX - loX + 1, heightCells, hiZ - loZ + 1);
        for (int i = cells.nextSetBit(0); i >= 0; i = cells.nextSetBit(i + 1)) {
            grid.set(i / heightCells / WIDTH - GRID - loX, i % heightCells, i / heightCells % WIDTH - GRID - loZ);
        }
        double[] xs = coordinates(loX, hiX + 1), zs = coordinates(loZ, hiZ + 1);
        // Do not turn a subpixel extension across a block boundary into a full half-pixel protrusion.
        xs[0] = Math.max(xs[0], minX / GRID); xs[xs.length - 1] = Math.min(xs[xs.length - 1], maxX / GRID);
        zs[0] = Math.max(zs[0], minZ / GRID); zs[zs.length - 1] = Math.min(zs[zs.length - 1], maxZ / GRID);
        return AlcoveVoxelShapes.fromGrid(grid, xs, heights, zs);
    }

    private static double[] coordinates(int first, int last) {
        double[] values = new double[last - first + 1];
        for (int i = 0; i < values.length; i++) values[i] = (first + i) / (double) GRID;
        return values;
    }
}
