package com.oliver.erydon.block;

import net.minecraft.util.shape.VoxelShape;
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
    private static final AtomicReferenceArray<VoxelShape> SHAPES = new AtomicReferenceArray<>(3 * 256);

    private GeorgianWallFlatShapes() { }

    static VoxelShape get(boolean pier, boolean post, int cardinal, int diagonal) {
        int key = ((pier ? 2 : post ? 1 : 0) << 8) | (diagonal << 4) | cardinal;
        VoxelShape existing = SHAPES.get(key);
        if (existing != null) return existing;
        synchronized (SHAPES) {
            existing = SHAPES.get(key);
            if (existing == null) {
                var merged = POST.emptyCopy();
                if (pier) merged.add(PIER);
                else if (post) merged.add(POST);
                for (int i = 0; i < 4; i++) {
                    if ((cardinal & (1 << i)) != 0) merged.add(pier ? STUBS[i] : SIDES[i]);
                    if ((diagonal & (1 << i)) != 0) merged.add(DIAGONALS[i]);
                }
                existing = merged.bake();
                SHAPES.set(key, existing);
            }
        }
        return existing;
    }
}
