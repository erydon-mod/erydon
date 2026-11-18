package com.oliver.erydon.client.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ErydonRecalcFormLayoutTest {
    @Test void enlargedBodyAndStatusKeepEveryRecalcControlSeparateAtTheSmallestPanel() {
        for (int wrappedLines = 1; wrappedLines <= 80; wrappedLines++) {
            var layout = ErydonRecalcCommandConfigScreen.FormLayout.measure(220, 64, wrappedLines, 12, 9, 26);
            assertEquals(Math.min(2, wrappedLines), layout.descriptionLines());
            assertEquals(64 + layout.descriptionHeight() + 4, layout.toggleTop());
            assertTrue(layout.toggleTop() + 24 <= layout.defaultSliderTop());
            assertTrue(layout.defaultSliderTop() + 20 <= layout.maxSliderTop());
            assertTrue(layout.maxSliderTop() + 20 + 4 <= layout.statusTop());
            assertTrue(layout.statusTop() + 26 + 4 <= 220 - 29);
        }
    }

    @Test void tallerPanelsGiveLongTranslationsMoreRoomWithoutMovingControlsIntoTheFooter() {
        int previous = 0;
        for (int panelHeight = 220; panelHeight <= 400; panelHeight++) {
            var layout = ErydonRecalcCommandConfigScreen.FormLayout.measure(panelHeight, 64, 80, 12, 9, 26);
            assertTrue(layout.descriptionLines() >= previous);
            assertTrue(layout.maxSliderTop() + 24 <= layout.statusTop());
            assertTrue(layout.statusTop() + 30 <= panelHeight - 29);
            previous = layout.descriptionLines();
        }
    }
}
