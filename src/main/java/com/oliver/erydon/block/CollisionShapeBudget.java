package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.shape.BitSetVoxelSet;
import net.minecraft.util.shape.VoxelShape;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/** Bound the physical shape after the block resolves its pose, neighbours and shared parts. */
public final class CollisionShapeBudget {
    public static final int MAX_BOXES = 50;

    // Weak identity keys share geometry across materials without keeping old joins alive.
    // An empty value means reuse the original. Storing it as the value would pin the key.
    private static final LoadingCache<VoxelShape, Optional<VoxelShape>> CACHE = CacheBuilder.newBuilder()
            .weakKeys().maximumSize(8192).build(CacheLoader.from(CollisionShapeBudget::reduce));

    private CollisionShapeBudget() { }

    public static VoxelShape limit(VoxelShape source) {
        return CACHE.getUnchecked(source).orElse(source);
    }

    private static Optional<VoxelShape> reduce(VoxelShape source) {
        List<Box> boxes = source.getBoundingBoxes();
        if (boxes.size() <= MAX_BOXES) return Optional.empty();

        double[] x = boundaries(boxes, Axis.X);
        double[] y = boundaries(boxes, Axis.Y);
        double[] z = boundaries(boxes, Axis.Z);
        // Count Minecraft's merged boxes, not the number of authoring elements.
        for (int resolution = 32; resolution > 3; resolution -= resolution / 4) {
            VoxelShape candidate = rasterize(boxes, coarsen(x, resolution), coarsen(y, resolution),
                    coarsen(z, resolution));
            if (candidate.getBoundingBoxes().size() <= MAX_BOXES) return Optional.of(candidate);
        }
        // Even without any merging, three intervals on each axis give at most 27 cells.
        return Optional.of(rasterize(boxes, coarsen(x, 3), coarsen(y, 3), coarsen(z, 3)));
    }

    private static double[] boundaries(List<Box> boxes, Axis axis) {
        var planes = new TreeSet<Double>();
        for (Box box : boxes) {
            planes.add(box.getMin(axis));
            planes.add(box.getMax(axis));
        }
        return planes.stream().mapToDouble(Double::doubleValue).toArray();
    }

    // Keep sparse axes (notably stair heights) exact. On dense axes use the original
    // planes nearest an evenly spaced grid, including both ends of any overhang.
    private static double[] coarsen(double[] planes, int intervals) {
        if (planes.length <= intervals + 1) return planes;
        double min = planes[0], max = planes[planes.length - 1];
        double[] result = new double[intervals + 1];
        result[0] = min;
        int count = 1;
        int nearest = 0;
        for (int i = 1; i < intervals; i++) {
            double target = min + (max - min) * i / intervals;
            while (nearest + 1 < planes.length && planes[nearest + 1] - target < target - planes[nearest]) {
                nearest++;
            }
            double plane = planes[nearest];
            if (plane > result[count - 1] && plane < max) result[count++] = plane;
        }
        result[count++] = max;
        return Arrays.copyOf(result, count);
    }

    private static VoxelShape rasterize(List<Box> boxes, double[] x, double[] y, double[] z) {
        var cells = new BitSetVoxelSet(x.length - 1, y.length - 1, z.length - 1);
        // Round outwards so thin supports and projecting pieces never disappear.
        for (Box box : boxes) {
            int x0 = floor(x, box.minX), x1 = ceil(x, box.maxX);
            int y0 = floor(y, box.minY), y1 = ceil(y, box.maxY);
            int z0 = floor(z, box.minZ), z1 = ceil(z, box.maxZ);
            for (int ix = x0; ix < x1; ix++) {
                for (int iy = y0; iy < y1; iy++) {
                    for (int iz = z0; iz < z1; iz++) cells.set(ix, iy, iz);
                }
            }
        }
        return AlcoveVoxelShapes.fromGrid(cells, x, y, z);
    }

    private static int floor(double[] planes, double value) {
        int index = Arrays.binarySearch(planes, value);
        return index >= 0 ? index : -index - 2;
    }

    private static int ceil(double[] planes, double value) {
        int index = Arrays.binarySearch(planes, value);
        return index >= 0 ? index : -index - 1;
    }
}
