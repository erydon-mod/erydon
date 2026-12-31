package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;

/** The same placed component and rotation select the render template and the server shape. */
public final class ColumnComponents {
    private ColumnComponents() { }

    enum Form {
        PLINTH("plinth"), BASE("base"), NARROW_BASE("base_narrow"), SHAFT("pillar"),
        CAPITAL("capital"), NARROW_CAPITAL("capital_narrow"), BYZANTINE_CAPITAL("capital_guilloche");
        final String suffix;
        Form(String suffix) { this.suffix = suffix; }
    }
    public enum Family {
        SQUARE("square"), CIRCULAR("circular"), GOTHIC("gothic");
        final String folder;
        Family(String folder) { this.folder = folder; }
    }
    static final int FORM_COUNT = Form.values().length;

    public static Family family(BlockState state) {
        String path = Registries.BLOCK.getId(state.getBlock()).getPath();
        if (path.contains("column_gothic")) return Family.GOTHIC;
        return path.contains("column_circular") ? Family.CIRCULAR : Family.SQUARE;
    }

    public static String suffix(BlockState state) { return form(state, family(state)).suffix; }
    public static boolean pilaster(String path) { return path.endsWith("_column_circular_pilaster"); }
    public static String pilasterSuffix(BlockState s) {
        return suffix(s) + (orientation(s) == ColumnBlock.Orientation.DIAGONAL ? "_45" : "");
    }
    public static String largeSuffix(BlockState state) { return largeForm(state).suffix; }

    public static String capitalSuffix(ColumnBlock.CapitalStyle capital, Family family) {
        return capital(capital, family).suffix;
    }

    public static boolean turnsTogether(BlockState state) {
        return family(state) != Family.CIRCULAR;
    }

    public static ColumnBlock.Orientation orientationForPart(Family family, ColumnBlock.ColumnPart part,
            ColumnBlock.CapitalStyle capital, ColumnBlock.Orientation capitalOrientation, ColumnBlock.Orientation baseOrientation) {
        // Earlier stacks saved both options on every cell, even when only one end
        // was turned. Honour either diagonal choice without rewriting old chunks.
        if (family != Family.CIRCULAR) {
            return capitalOrientation == ColumnBlock.Orientation.DIAGONAL ? capitalOrientation : baseOrientation;
        }
        return switch (part) {
            case PLINTH, BASE -> baseOrientation;
            case CAPITAL -> capital.hasCapital() ? capitalOrientation : ColumnBlock.Orientation.STRAIGHT;
            case PILLAR -> ColumnBlock.Orientation.STRAIGHT;
        };
    }

    public static ColumnBlock.Orientation orientation(BlockState state) {
        return orientationForPart(family(state), state.get(ColumnBlock.PART), state.get(ColumnBlock.CAPITAL),
                state.get(ColumnBlock.CAPITAL_ORIENTATION), state.get(ColumnBlock.BASE_ORIENTATION));
    }

    static Form capital(ColumnBlock.CapitalStyle capital, Family family) {
        if (capital == ColumnBlock.CapitalStyle.NONE) return Form.SHAFT;
        if (family == Family.GOTHIC) return Form.CAPITAL;
        return switch (capital) {
            case NARROW -> family == Family.CIRCULAR ? Form.NARROW_CAPITAL : Form.CAPITAL;
            case GUILLOCHE -> Form.BYZANTINE_CAPITAL;
            default -> Form.CAPITAL;
        };
    }

    static Form form(BlockState state, Family family) {
        return switch (state.get(ColumnBlock.PART)) {
            case PLINTH -> Form.PLINTH;
            case PILLAR -> Form.SHAFT;
            case BASE -> family != Family.GOTHIC && state.get(ColumnBlock.BASE) == ColumnBlock.BaseStyle.NARROW
                    ? Form.NARROW_BASE : Form.BASE;
            case CAPITAL -> capital(state.get(ColumnBlock.CAPITAL), family);
        };
    }

    static Form largeForm(BlockState state) {
        return switch (state.get(DoubleCircularColumnBlock.SECTION)) {
            case BASE_LOWER, BASE_UPPER -> state.get(DoubleCircularColumnBlock.BASE) == ColumnBlock.BaseStyle.NARROW
                    ? Form.NARROW_BASE : Form.BASE;
            case SHAFT -> Form.SHAFT;
            case CAPITAL_LOWER, CAPITAL_UPPER -> capital(state.get(DoubleCircularColumnBlock.CAPITAL), Family.CIRCULAR);
        };
    }

}
