package com.oliver.erydon.client.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ErydonTextPanelLayoutTest {
    @Test void shortStatusUsesTheStandardFormInsteadOfTheResponsiveMaximum() {
        var layout = ErydonTextPanelLayout.measure(60, 220, 320);
        assertEquals(220, layout.panelHeight());
        assertEquals(0, layout.maxScroll());
        assertTrue(layout.viewportHeight() >= 60);
    }

    @Test void aFewExtraWrappedLinesGrowOnlyToTheirNaturalHeight() {
        var layout = ErydonTextPanelLayout.measure(117, 220, 320);
        assertEquals(232, layout.panelHeight());
        assertEquals(117, layout.viewportHeight());
        assertEquals(0, layout.maxScroll());
    }

    @Test void smallGuiKeepsItsMarginsAndFitsShortTextWithoutAScrollbar() {
        // A 240px GUI leaves 208px after the standard 16px top/bottom margins.
        var layout = ErydonTextPanelLayout.measure(60, 220, 208);
        assertEquals(208, layout.panelHeight());
        assertEquals(0, layout.maxScroll());
        assertEquals(93, layout.viewportHeight());
    }

    @Test void longTranslationsAndSeveralPacksRemainReadableAtTheEndOfTheScroll() {
        for (int cap : new int[]{208, 220, 256, 320}) {
            for (int content : new int[]{130, 480, 1_200}) {
                var layout = ErydonTextPanelLayout.measure(content, 220, cap);
                assertTrue(layout.panelHeight() <= cap);
                int lastInkAtEnd = ErydonTextPanelLayout.CONTENT_TOP + content - layout.maxScroll();
                int listBottom = layout.panelHeight() - ErydonTextPanelLayout.FOOTER_HEIGHT;
                int backButtonTop = layout.panelHeight() - 29;
                assertTrue(lastInkAtEnd <= listBottom, "Last line is clipped at the maximum scroll");
                assertTrue(listBottom < backButtonTop, "Scrollable text overlaps Back");
                assertTrue(layout.viewportHeight() > 0, "No readable viewport remains");
            }
        }
    }
}
