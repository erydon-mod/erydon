package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** Shared across all finishes. A LOW/TALL spelling only matters if it changes the rendered pier. */
final class GeorgianWallFlatShapes {
    private static final String PREFIX = "wall/georgian/wall_georgian_";
    private static final HorizontalModelShape[][] COMPONENTS = HorizontalModelShape.readFamily(
            PREFIX + "post", PREFIX + "pier", PREFIX + "side", PREFIX + "side_diagonal", PREFIX + "pier_stub");
    private static final HorizontalModelShape POST = COMPONENTS[0][0];
    private static final HorizontalModelShape PIER = COMPONENTS[1][0];
    private static final HorizontalModelShape[] SIDES = COMPONENTS[2];
    private static final HorizontalModelShape[] DIAGONALS = COMPONENTS[3];
    private static final HorizontalModelShape[] STUBS = COMPONENTS[4];
    private static final AtomicReferenceArray<VoxelShape> SHAPES =
            new AtomicReferenceArray<>(GeorgianWallConnectionPolicy.FLAT_SHAPE_COUNT);

    private GeorgianWallFlatShapes() { }

    // Most walls never need these extra arms. Cache the occupied combinations only,
    // keyed by the resolved geometry, never a world position or a material.
    private static final class Oblique {
        private static final HorizontalModelShape[] RIGHT = POST.obliqueWallArms(PREFIX + "side", GeorgianWallOblique.NNE);
        private static final HorizontalModelShape[] LEFT = POST.obliqueWallArms(PREFIX + "side", GeorgianWallOblique.NNW);
        private record Join(boolean pier, boolean post, int cardinal, int diagonal, int arms, VoxelShape landing) {}
        private static final LoadingCache<Join, VoxelShape> JOINS = CacheBuilder.newBuilder()
                .maximumSize(256).build(CacheLoader.from(Oblique::create));

        private static VoxelShape create(Join join) {
            var merged = components(join.pier, join.post, join.cardinal, join.diagonal);
            for (int bits = join.arms; bits != 0; bits &= bits - 1) {
                int i = Integer.numberOfTrailingZeros(bits);
                merged.add(i < 4 ? RIGHT[i] : LEFT[i - 4]);
            }
            var rail = merged.bake();
            return join.landing == null ? rail : VoxelShapes.union(join.landing, rail);
        }
    }

    static VoxelShape withObliqueLanding(VoxelShape landing, int arms) {
        return arms == 0 ? landing : Oblique.JOINS.getUnchecked(new Oblique.Join(false, false, 0, 0, arms, landing));
    }

    private static HorizontalModelShape components(boolean pier, boolean post, int cardinal, int diagonal) {
        var merged = POST.emptyCopy();
        if (pier) merged.add(PIER);
        else if (post) merged.add(POST);
        for (int i = 0; i < 4; i++) {
            if ((cardinal & (1 << i)) != 0) merged.add(pier ? STUBS[i] : SIDES[i]);
            if ((diagonal & (1 << i)) != 0) merged.add(DIAGONALS[i]);
        }
        return merged;
    }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal) {
        return get(pier, post, cardinal, diagonal, 0);
    }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal, int arms) {
        if (arms != 0) {
            return Oblique.JOINS.getUnchecked(new Oblique.Join(pier, post, cardinal, diagonal, arms, null));
        }
        int key = GeorgianWallConnectionPolicy.flatShapeKey(pier, post, cardinal, diagonal);
        VoxelShape existing = SHAPES.get(key);
        if (existing != null) return existing;
        synchronized (SHAPES) {
            existing = SHAPES.get(key);
            if (existing == null) {
                existing = components(pier, post, cardinal, diagonal).bake();
                SHAPES.set(key, existing);
            }
        }
        return existing;
    }
}
