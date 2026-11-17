package com.oliver.erydon.client.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ErydonHighPolishLayoutTest {
    @Test void compactMenuKeepsEveryPresetAndAtLeastOneMaterialRowClearOfNavigation() {
        for (int height = 238; height <= 400; height++) {
            assertTrue(ErydonHighPolishLayout.PRESETS_Y + 20 <= ErydonHighPolishLayout.GRID_Y);
            int rows = ErydonHighPolishLayout.rows(height);
            assertTrue(rows >= 1);
            int lastRowBottom = ErydonHighPolishLayout.GRID_Y + (rows - 1) * 22 + 20;
            int pagerTop = height - ErydonHighPolishLayout.PAGER_FROM_BOTTOM;
            assertTrue(lastRowBottom <= pagerTop, "Preset/material/navigation overlap at height " + height);
            assertTrue(pagerTop + 20 <= height - 46, "Pager overlaps the preference notice");
        }
    }
}
