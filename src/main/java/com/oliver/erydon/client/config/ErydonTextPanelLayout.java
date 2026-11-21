package com.oliver.erydon.client.config;

/** Content-sized text panels share the standard menu header and footer. */
record ErydonTextPanelLayout(int panelHeight, int contentHeight, int viewportHeight, int maxScroll) {
    static final int CONTENT_TOP = 72;
    static final int FOOTER_HEIGHT = 43;
    static final int PARAGRAPH_GAP = 6;

    // At the configured size Minecraft puts Cinzel ink up to 3.01 GUI pixels above the draw Y.
    static final int INK_ABOVE_DRAW_Y = 4;

    static boolean showsWholeLine(int drawY, int top, int bottom, int fontHeight) {
        return drawY - INK_ABOVE_DRAW_Y >= top && drawY + fontHeight <= bottom;
    }

    static ErydonTextPanelLayout measure(int contentHeight, int standardHeight, int responsiveCap) {
        int content = Math.max(0, contentHeight);
        int height = Math.min(responsiveCap, Math.max(standardHeight, CONTENT_TOP + content + FOOTER_HEIGHT));
        int viewport = Math.max(0, height - CONTENT_TOP - FOOTER_HEIGHT);
        return new ErydonTextPanelLayout(height, content, viewport, Math.max(0, content - viewport));
    }
}
