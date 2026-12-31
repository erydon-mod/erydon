package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** Shared across all finishes. A LOW/TALL spelling only matters if it changes the rendered pier. */
final class GeorgianWallFlatShapes {
    private static final AtomicReferenceArray<VoxelShape> SHAPES =
            new AtomicReferenceArray<>(GeorgianWallConnectionPolicy.FLAT_SHAPE_COUNT);

    private GeorgianWallFlatShapes() { }

    // Most walls never need these extra arms. Cache the occupied combinations only,
    // keyed by the resolved geometry, never a world position or a material.
    private record Join(boolean pier, boolean post, int cardinal, int diagonal, int arms, int closed, int columns) {}
    private static final LoadingCache<Join, VoxelShape> JOINS = CacheBuilder.newBuilder()
            .maximumSize(256).build(CacheLoader.from((Join join) -> components(join.pier, join.post,
                    join.cardinal, join.diagonal, join.arms, join.closed, join.columns)));

    private static VoxelShape components(boolean pier, boolean post, int cardinal, int diagonal,
                                         int arms, int closed, int columns) {
        var shape = new GeorgianWallShapeBuilder();
        int count = Integer.bitCount(cardinal) + Integer.bitCount(diagonal) + Integer.bitCount(arms);
        if (pier) shape.pier(0, 0, GeorgianWallPierFooting.FLAT);
        else if (post || count > 0) shape.centre(0, count < 2, 0);
        for (int i = 0; i < 4; i++) {
            // Flat masks start at north, unlike Minecraft's south-first order.
            Direction side = Direction.fromHorizontal(i ^ 2);
            if ((cardinal & (1 << i)) != 0) shape.levelArm(side, false, 0, 0, closed, columns, 0);
            if ((diagonal & (1 << i)) != 0) shape.levelArm(side, true, 0, 0, closed, columns, 0);
        }
        shape.obliques(arms);
        return shape.bake();
    }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal) {
        return get(pier, post, cardinal, diagonal, 0);
    }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal, int arms) {
        return get(pier, post, cardinal, diagonal, arms, 0, 0);
    }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal, int arms, int closed, int columns) {
        if ((arms | closed | columns) != 0) {
            return JOINS.getUnchecked(new Join(pier, post, cardinal, diagonal, arms, closed, columns));
        }
        int key = GeorgianWallConnectionPolicy.flatShapeKey(pier, post, cardinal, diagonal);
        VoxelShape existing = SHAPES.get(key);
        if (existing != null) return existing;
        synchronized (SHAPES) {
            existing = SHAPES.get(key);
            if (existing == null) {
                existing = components(pier, post, cardinal, diagonal, 0, 0, 0);
                SHAPES.set(key, existing);
            }
        }
        return existing;
    }
}
