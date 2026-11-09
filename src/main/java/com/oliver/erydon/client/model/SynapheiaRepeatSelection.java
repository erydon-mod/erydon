package com.oliver.erydon.client.model;

import net.minecraft.util.math.Direction;

import java.util.Locale;
import java.util.Properties;

/** World-cell tile selection for a 36-tile Synapheia repeat rule. */
public enum SynapheiaRepeatSelection {
    GRID,
    STAGGERED_RANDOM;

    private static final int TILES_PER_POOL = 18;

    public static SynapheiaRepeatSelection fromProperties(Properties properties) {
        String value = properties.getProperty("synapheiaRepeatSelection", "grid").trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "grid" -> GRID;
            case "staggered_random" -> STAGGERED_RANDOM;
            default -> throw new IllegalArgumentException("unsupported synapheiaRepeatSelection " + value);
        };
    }

    int tileIndex(int x, int y, int z, Direction face) {
        if (this == GRID) {
            return ErydonCtmService.repeatTileIndex(x, y, z, face);
        }

        // Stepping one cell along any axis switches pools without reading a neighbour.
        int pool = (x ^ y ^ z) & 1;
        int hash = x * 0x8da6b343 ^ y * 0xd8163841 ^ z * 0xcb1ab31f;
        hash = (hash ^ (hash >>> 16)) * 0x7feb352d;
        hash = (hash ^ (hash >>> 15)) * 0x846ca68b;
        hash ^= hash >>> 16;
        return pool * TILES_PER_POOL + Integer.remainderUnsigned(hash, TILES_PER_POOL);
    }
}
