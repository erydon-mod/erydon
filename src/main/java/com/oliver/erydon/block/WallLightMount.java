package com.oliver.erydon.block;

import net.minecraft.util.math.Direction;

/** Finite, shared translations from the ordinary wall plane to a vertical layer's actual face. */
public record WallLightMount(int cacheIndex, float x, float z) {
    public static final int POSE_COUNT = 4 * 4 * 8;
    public static final WallLightMount NONE = new WallLightMount(-1, 0, 0);
    private static final WallLightMount[] LAYERS = createLayers();

    public static WallLightMount forLayer(Direction support, Direction layerFacing, int layers) {
        if (!support.getAxis().isHorizontal() || !layerFacing.getAxis().isHorizontal()
                || layers < 1 || layers > 8) throw new IllegalArgumentException("Invalid vertical wall support");
        return LAYERS[(support.getHorizontal() * 4 + layerFacing.getHorizontal()) * 8 + layers - 1];
    }

    private static WallLightMount[] createLayers() {
        WallLightMount[] mounts = new WallLightMount[POSE_COUNT];
        for (Direction support : Direction.Type.HORIZONTAL) for (Direction layer : Direction.Type.HORIZONTAL)
            for (int layers = 1; layers <= 8; layers++) {
                float thickness = layers / 8.0F;
                float minX = layer == Direction.EAST ? 1 - thickness : 0;
                float maxX = layer == Direction.WEST ? thickness : 1;
                float minZ = layer == Direction.SOUTH ? 1 - thickness : 0;
                float maxZ = layer == Direction.NORTH ? thickness : 1;
                float x = switch (support) {
                    case WEST -> maxX - 1;
                    case EAST -> minX;
                    default -> (minX + maxX) / 2 - .5F;
                };
                float z = switch (support) {
                    case NORTH -> maxZ - 1;
                    case SOUTH -> minZ;
                    default -> (minZ + maxZ) / 2 - .5F;
                };
                int index = (support.getHorizontal() * 4 + layer.getHorizontal()) * 8 + layers - 1;
                mounts[index] = x == 0 && z == 0 ? NONE : new WallLightMount(index, x, z);
            }
        return mounts;
    }
}
