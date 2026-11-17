package com.oliver.erydon.client.config;

/** Geometry shared by the compact and full finish menus. */
final class ErydonHighPolishLayout {
    static final int PRESETS_Y = 122;
    static final int GRID_Y = 148;
    static final int PAGER_FROM_BOTTOM = 70;

    static int rows(int panelHeight) {
        return Math.max(1, (panelHeight - GRID_Y - PAGER_FROM_BOTTOM + 2) / 22);
    }

    private ErydonHighPolishLayout() { }
}
