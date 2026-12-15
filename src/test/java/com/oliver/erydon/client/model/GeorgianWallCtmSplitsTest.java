package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GeorgianWallCtmSplitsTest {
    @AfterEach void reset() {
        GeorgianWallCtmSplits.clear();
    }

    @Test void oppositeProjectionsAndChangingCornerAttributesKeepTheirExactInterpolation() {
        for (Direction face : Direction.values()) {
            for (int i = 0; i < 8; i++) {
                var source = crossing(i, 0);
                var expected = SpiralStairCtmGeometry.split(face, source);
                assertTrue(expected.size() > 1);
                var cached = GeorgianWallCtmSplits.split(face, source);
                assertEquals(expected, cached);
                assertSame(cached, GeorgianWallCtmSplits.split(face, crossing(i, 0)));
            }
        }
    }

    @Test void customGeometryCannotGrowTheCacheIndefinitelyAndReloadDiscardsIt() {
        for (int i = 0; i < GeorgianWallCtmSplits.LIMIT * 2; i++) {
            GeorgianWallCtmSplits.split(Direction.UP, crossing(0, i / 4096F));
        }
        assertTrue(GeorgianWallCtmSplits.size() > 0);
        assertTrue(GeorgianWallCtmSplits.size() <= GeorgianWallCtmSplits.LIMIT);
        SynapheiaRepeatBakedModel.clearCaches();
        assertEquals(0, GeorgianWallCtmSplits.size());
    }

    private static List<Vertex> crossing(int variant, float shift) {
        return List.of(
                new Vertex(.75F + shift, .25F, .625F, (variant & 1) == 0 ? -1 : 0xFF775533,
                        (variant & 2) == 0 ? 0 : 0xA00040, true, 0, (variant & 4) == 0 ? 1 : -1, 0),
                new Vertex(1.25F + shift, .25F, 1.125F, -1, 0, true, 1, 0, 0),
                new Vertex(1.25F + shift, .75F, 1.375F, -1, 0, true, 1, 0, 0),
                new Vertex(.75F + shift, .75F, .875F, -1, 0, true, 1, 0, 0));
    }
}
