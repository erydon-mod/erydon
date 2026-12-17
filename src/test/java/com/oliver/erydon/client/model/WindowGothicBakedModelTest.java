package com.oliver.erydon.client.model;

import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WindowGothicBakedModelTest {
    @Test
    void ferriteCoreCanReplaceEachCulledFaceWithoutAffectingOtherPieces() {
        var first = WindowGothicBakedModel.Parts.emptySides();
        var second = WindowGothicBakedModel.Parts.emptySides();
        assertNotSame(first, second);
        for (Direction face : Direction.values()) {
            assertEquals(List.of(), first.put(face, List.of()));
            first.remove(face);
            assertEquals(List.of(), second.get(face));
        }
    }
}
