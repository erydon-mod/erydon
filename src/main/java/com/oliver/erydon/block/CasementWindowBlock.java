package com.oliver.erydon.block;

/** Each column owns its fixed head. Hinges, turns and open runs follow Gothic windows. */
public final class CasementWindowBlock extends WindowGothicBlock {
    public enum Style {
        MODERN("modern"), ROMANESQUE("romanesque"), BYZANTINE("byzantine");

        public final String name;
        public final String suffix;

        Style(String name) {
            this.name = name;
            this.suffix = "_window_" + name;
        }

        public static Style fromPath(String path) {
            if (path.endsWith(MODERN.suffix)) return MODERN;
            if (path.endsWith(ROMANESQUE.suffix)) return ROMANESQUE;
            if (path.endsWith(BYZANTINE.suffix)) return BYZANTINE;
            return null;
        }
    }

    private final Style style;

    public CasementWindowBlock(Settings settings, Style style) {
        super(settings);
        this.style = style;
    }

    public Style style() { return style; }
}
