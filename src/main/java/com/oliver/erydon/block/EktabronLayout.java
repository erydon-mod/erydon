package com.oliver.erydon.block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Saved, append-only layouts for circles centred on the original block's centre. */
public final class EktabronLayout {
    public static final int MIN_DIAMETER = 1;
    public static final int MAX_DIAMETER = 8;
    public static final int PART_COUNT = 224;
    private static final int[][][] INDEX = new int[MAX_DIAMETER + 1][9][9];
    private static final List<Part> PARTS;
    private static final List<List<Part>> BY_DIAMETER;

    static {
        for (int[][] diameter : INDEX) for (int[] row : diameter) Arrays.fill(row, -1);
        List<Part> all = new ArrayList<>(PART_COUNT);
        List<List<Part>> sizes = new ArrayList<>(MAX_DIAMETER + 1);
        sizes.add(List.of());
        for (int d = MIN_DIAMETER; d <= MAX_DIAMETER; d++) {
            List<Part> cells = new ArrayList<>();
            for (int x = -d / 2; x <= d / 2; x++) for (int z = -d / 2; z <= d / 2; z++) {
                double dx = Math.max(0, Math.abs(x) - .5), dz = Math.max(0, Math.abs(z) - .5);
                if (dx * dx + dz * dz >= d * d / 4.0 - 1.0e-10) continue;
                Part part = new Part(d, x, z);
                INDEX[d][x + 4][z + 4] = all.size();
                cells.add(part);
                all.add(part);
            }
            sizes.add(List.copyOf(cells));
        }
        if (all.size() != PART_COUNT) throw new ExceptionInInitializerError("Ektabron saved layout changed");
        PARTS = List.copyOf(all);
        BY_DIAMETER = List.copyOf(sizes);
    }

    private EktabronLayout() { }

    public record Part(int diameter, int x, int z) { }

    public static Part part(int index) { return PARTS.get(index); }

    public static List<Part> parts(int diameter) {
        if (diameter < MIN_DIAMETER || diameter > MAX_DIAMETER) throw new IllegalArgumentException("Diameter outside 1–8");
        return BY_DIAMETER.get(diameter);
    }

    /** Returns -1 for a cell with no positive-area intersection, including tangencies. */
    public static int partIndex(int diameter, int x, int z) {
        if (diameter < MIN_DIAMETER || diameter > MAX_DIAMETER || Math.abs(x) > 4 || Math.abs(z) > 4) return -1;
        return INDEX[diameter][x + 4][z + 4];
    }
}
