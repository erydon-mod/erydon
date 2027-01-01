package com.oliver.erydon.block;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.ArrayVoxelShape;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelSet;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/** Builds one exact coordinate grid instead of repeatedly merging authored slices. */
final class AlcoveVoxelShapes {
    private AlcoveVoxelShapes() { }

    static VoxelShape fromBoxes(List<double[]> boxes) {
        return fromBoxes(boxes, false);
    }

    static VoxelShape fromBoxes(List<double[]> boxes, boolean cacheOutline) {
        return build(boxes, cacheOutline ? Outline.CACHED : Outline.PLAIN);
    }

    static VoxelShape forAlcove(List<double[]> boxes) {
        return build(boxes, Outline.ALCOVE);
    }

    private enum Outline { PLAIN, CACHED, ALCOVE }

    private static VoxelShape build(List<double[]> boxes, Outline mode) {
        if (boxes.isEmpty()) return VoxelShapes.empty();
        double[][] coordinates = new double[3][];
        for (int axis = 0; axis < 3; axis++) {
            TreeSet<Double> values = new TreeSet<>();
            for (double[] box : boxes) {
                values.add(box[axis]);
                values.add(box[axis + 3]);
            }
            coordinates[axis] = values.stream().mapToDouble(Double::doubleValue).toArray();
        }
        BitSetVoxelSet cells = new BitSetVoxelSet(coordinates[0].length - 1,
                coordinates[1].length - 1, coordinates[2].length - 1);
        for (double[] box : boxes) {
            int[] first = new int[3], last = new int[3];
            for (int axis = 0; axis < 3; axis++) {
                first[axis] = Arrays.binarySearch(coordinates[axis], box[axis]);
                last[axis] = Arrays.binarySearch(coordinates[axis], box[axis + 3]);
            }
            for (int x = first[0]; x < last[0]; x++) {
                for (int y = first[1]; y < last[1]; y++) {
                    for (int z = first[2]; z < last[2]; z++) cells.set(x, y, z);
                }
            }
        }
        return mode != Outline.PLAIN
                ? new CachedOutlineShape(cells, coordinates[0], coordinates[1], coordinates[2], mode == Outline.ALCOVE)
                : new AuthoredShape(cells, coordinates[0], coordinates[1], coordinates[2]);
    }

    static VoxelShape fromGrid(VoxelSet cells, double[] x, double[] y, double[] z) {
        return new CachedOutlineShape(cells, x, y, z, false);
    }

    private static class AuthoredShape extends ArrayVoxelShape {
        private final List<Box> boxes;

        private AuthoredShape(VoxelSet cells, double[] x, double[] y, double[] z) {
            super(cells, x, y, z);
            boxes = List.copyOf(super.getBoundingBoxes());
        }

        @Override public List<Box> getBoundingBoxes() {
            return boxes;
        }
    }

    // Keep the exact grid and box list for picking. Only the edge traversal of a stone
    // alcove borrows its capped collision outline, which already caches the edge buffer.
    private static final class CachedOutlineShape extends AuthoredShape {
        private final boolean alcove;
        private volatile double[] outline;

        private CachedOutlineShape(VoxelSet cells, double[] x, double[] y, double[] z, boolean alcove) {
            super(cells, x, y, z);
            this.alcove = alcove;
        }

        @Override public void forEachEdge(VoxelShapes.BoxConsumer consumer) {
            if (alcove) {
                VoxelShape highlight = CollisionShapeBudget.limit(this);
                if (highlight != this) {
                    highlight.forEachEdge(consumer);
                    return;
                }
            }
            double[] edges = outline;
            if (edges == null) edges = prepareOutline();
            for (int i = 0; i < edges.length; i += 6) {
                consumer.consume(edges[i], edges[i + 1], edges[i + 2], edges[i + 3], edges[i + 4], edges[i + 5]);
            }
        }

        private synchronized double[] prepareOutline() {
            if (outline == null) {
                var edges = new DoubleArrayList();
                super.forEachEdge((x0, y0, z0, x1, y1, z1) -> {
                    edges.add(x0);
                    edges.add(y0);
                    edges.add(z0);
                    edges.add(x1);
                    edges.add(y1);
                    edges.add(z1);
                });
                outline = edges.toDoubleArray();
            }
            return outline;
        }
    }
}
