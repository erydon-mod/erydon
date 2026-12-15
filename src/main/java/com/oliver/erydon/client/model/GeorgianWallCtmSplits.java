package com.oliver.erydon.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Fragment;
import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.util.math.Direction;

import java.util.List;

/** Shared across wall finishes. Only projected geometry is reusable, never the world tile or material. */
final class GeorgianWallCtmSplits {
    static final int LIMIT = 1024;
    private record Key(Direction face, List<Vertex> vertices) {}

    // Capture supplies immutable vertices, including per-corner colour, light and normals.
    private static final LoadingCache<Key, List<Fragment>> SPLITS = CacheBuilder.newBuilder()
            .maximumSize(LIMIT)
            .build(CacheLoader.from((Key key) -> SpiralStairCtmGeometry.split(key.face(), key.vertices())));

    private GeorgianWallCtmSplits() {}

    static List<Fragment> split(Direction face, List<Vertex> vertices) {
        return SPLITS.getUnchecked(new Key(face, List.copyOf(vertices)));
    }

    static void clear() {
        SPLITS.invalidateAll();
        SPLITS.cleanUp();
    }

    static long size() {
        return SPLITS.size();
    }
}
