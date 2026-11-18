package com.oliver.erydon.client.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ErydonLightingPagingTest {
    @Test void pageKeysExposeAllSixCompleteSlidersAtEverySupportedViewport() {
        for (int viewport = 50; viewport <= 300; viewport++) {
            for (boolean forward : new boolean[]{true, false}) {
                int maxScroll = Math.max(0, 300 - viewport);
                int scroll = forward ? 0 : maxScroll;
                int visited = 0;
                for (int page = 0; page < 8; page++) {
                    visited |= visibleSliders(scroll, viewport);
                    int next = clamp(ErydonLightBlocksConfigScreen.Paging.target(scroll, viewport, forward), maxScroll);
                    if (next == scroll) break;
                    assertTrue(forward ? next > scroll : next < scroll);
                    scroll = next;
                }
                assertEquals(0b111111, visited, "Skipped slider at viewport=" + viewport + ", forward=" + forward);
            }
        }
    }

    @Test void pagingAfterMouseScrollingCannotPreserveAnUnusablePartialRowPhase() {
        for (int viewport = 50; viewport <= 300; viewport++) {
            int maxScroll = Math.max(0, 300 - viewport);
            int step = ErydonLightBlocksConfigScreen.Paging.step(viewport);
            assertEquals(0, step % 50);
            assertTrue(step >= 50 && step <= Math.max(50, viewport));
            for (int scroll = 0; scroll <= maxScroll; scroll++) {
                for (boolean forward : new boolean[]{true, false}) {
                    int next = clamp(ErydonLightBlocksConfigScreen.Paging.target(scroll, viewport, forward), maxScroll);
                    assertTrue(next == maxScroll || next % 50 == 0);
                    assertNotEquals(0, visibleSliders(next, viewport), "No complete slider after keyboard paging");
                }
            }
        }
    }

    private static int visibleSliders(int scroll, int viewport) {
        int result = 0;
        for (int row = 0; row < 6; row++) {
            int sliderTop = row * 50 + 24 - scroll;
            if (sliderTop >= 0 && sliderTop + 20 <= viewport) result |= 1 << row;
        }
        return result;
    }

    private static int clamp(int value, int max) { return Math.max(0, Math.min(max, value)); }
}
