package com.oliver.erydon.client.config;

/** Content-sized text panels share the standard menu header and footer. */
record ErydonTextPanelLayout(int panelHeight, int contentHeight, int viewportHeight, int maxScroll) {
    static final int CONTENT_TOP = 72;
    static final int FOOTER_HEIGHT = 43;
    static final int PARAGRAPH_GAP = 6;

    static ErydonTextPanelLayout measure(int contentHeight, int standardHeight, int responsiveCap) {
        int content = Math.max(0, contentHeight);
        int height = Math.min(responsiveCap, Math.max(standardHeight, CONTENT_TOP + content + FOOTER_HEIGHT));
        int viewport = Math.max(0, height - CONTENT_TOP - FOOTER_HEIGHT);
        return new ErydonTextPanelLayout(height, content, viewport, Math.max(0, content - viewport));
    }
}
