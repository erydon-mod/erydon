package com.oliver.erydon.block;

import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WallLightMountTest {
    @Test void allLayerFacesMeetTheActualSupportPlaneAndCentre() {
        for (Direction layer : Direction.Type.HORIZONTAL) for (int depth = 1; depth <= 8; depth++) {
            double t = depth / 8.0;
            double minX = layer == Direction.EAST ? 1 - t : 0;
            double maxX = layer == Direction.WEST ? t : 1;
            double minZ = layer == Direction.SOUTH ? 1 - t : 0;
            double maxZ = layer == Direction.NORTH ? t : 1;
            for (Direction facing : Direction.Type.HORIZONTAL) {
                WallLightMount mount = WallLightMount.forLayer(facing, layer, depth);
                double rearX = facing == Direction.WEST ? 0 : facing == Direction.EAST ? 1 : .5;
                double rearZ = facing == Direction.NORTH ? 0 : facing == Direction.SOUTH ? 1 : .5;
                double actualX = rearX + mount.x() - facing.getOffsetX();
                double actualZ = rearZ + mount.z() - facing.getOffsetZ();
                assertEquals(facing == Direction.WEST ? maxX : facing == Direction.EAST ? minX : (minX + maxX) / 2, actualX, 1e-7);
                assertEquals(facing == Direction.NORTH ? maxZ : facing == Direction.SOUTH ? minZ : (minZ + maxZ) / 2, actualZ, 1e-7);
                assertSame(mount, WallLightMount.forLayer(facing, layer, depth), "Reuse the finite pose cache");
                if (depth == 8) assertSame(WallLightMount.NONE, mount);
            }
        }
    }

    @Test void quarterTurnsRotateTheWholeTranslationWithoutChangingDepth() {
        for (Direction layer : Direction.Type.HORIZONTAL) for (Direction facing : Direction.Type.HORIZONTAL)
            for (int depth = 1; depth <= 8; depth++) {
                WallLightMount a = WallLightMount.forLayer(facing, layer, depth);
                WallLightMount b = WallLightMount.forLayer(facing.rotateYClockwise(), layer.rotateYClockwise(), depth);
                assertEquals(-a.z(), b.x(), 1e-7);
                assertEquals(a.x(), b.z(), 1e-7);
            }
    }

    @Test void rejectsUnsupportedDirectionsAndDepths() {
        assertThrows(IllegalArgumentException.class, () -> WallLightMount.forLayer(Direction.UP, Direction.NORTH, 1));
        assertThrows(IllegalArgumentException.class, () -> WallLightMount.forLayer(Direction.NORTH, Direction.UP, 1));
        assertThrows(IllegalArgumentException.class, () -> WallLightMount.forLayer(Direction.NORTH, Direction.NORTH, 0));
        assertThrows(IllegalArgumentException.class, () -> WallLightMount.forLayer(Direction.NORTH, Direction.NORTH, 9));
    }
}
