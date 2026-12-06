package com.oliver.erydon.block;

import com.oliver.erydon.migration.ErydonIdMigration;

/** Shared component selection and orientation for the rendered and interactive ceiling. */
public enum CofferedCeilingStyle {
    GEORGIAN("georgian", "outer_corner", 0),
    GUILLOCHE("guilloche", "outer_corner", 0),
    MODERN("modern", "outer", 90);

    private final String path;
    private final String outerSuffix;
    private final int outerRotationOffset;

    CofferedCeilingStyle(String path, String outerSuffix, int outerRotationOffset) {
        this.path = path;
        this.outerSuffix = outerSuffix;
        this.outerRotationOffset = outerRotationOffset;
    }

    public String corniceSuffix(boolean outer) {
        return outer ? outerSuffix : "straight";
    }

    public int outerCornerRotation(int baseRotation) {
        return Math.floorMod(baseRotation + outerRotationOffset, 360);
    }

    public String path() {
        return path;
    }

    public static CofferedCeilingStyle fromBlockPath(String blockPath) {
        blockPath = ErydonIdMigration.legacyResourcePath(blockPath);
        if (blockPath.contains("ceiling_coffered_georgian_")) {
            return GEORGIAN;
        }
        if (blockPath.contains("ceiling_coffered_guilloche_")) {
            return GUILLOCHE;
        }
        if (blockPath.contains("ceiling_coffered_modern_")) {
            return MODERN;
        }
        return null;
    }

    public static String materialPrefix(String blockPath) {
        int index = blockPath.indexOf("ceiling_coffered_");
        if (index <= 0) {
            return "";
        }

        String prefix = blockPath.substring(0, index);
        return prefix.endsWith("_") ? prefix.substring(0, prefix.length() - 1) : prefix;
    }
}
