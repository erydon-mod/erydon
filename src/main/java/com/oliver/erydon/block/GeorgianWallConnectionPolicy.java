package com.oliver.erydon.block;

final class GeorgianWallConnectionPolicy {
    private static final int NORTH_OR_NORTH_EAST = 1;
    private static final int EAST_OR_SOUTH_EAST = 1 << 1;
    private static final int SOUTH_OR_SOUTH_WEST = 1 << 2;
    private static final int WEST_OR_NORTH_WEST = 1 << 3;

    private GeorgianWallConnectionPolicy() {
    }

    static final int FLAT_SHAPE_COUNT = 3 * 16 * 16;

    // Culling and interaction use separate geometry, but the same three centre
    // choices and two connection masks. TALL only selects the pier.
    static int flatShapeKey(boolean pier, boolean post, int cardinal, int diagonal) {
        return ((pier ? 2 : post ? 1 : 0) << 8) | (diagonal << 4) | cardinal;
    }

    static boolean allowsDiagonal(boolean firstCardinal, boolean secondCardinal) {
        return !firstCardinal && !secondCardinal;
    }

    static boolean hasConnectionTurn(int cardinalMask, int diagonalMask) {
        int cardinals = cardinalMask & 15;
        int diagonals = diagonalMask & 15;
        if (Integer.bitCount(cardinals) + Integer.bitCount(diagonals) < 2) {
            return false;
        }

        boolean straightCardinal = diagonals == 0
                && (cardinals == (NORTH_OR_NORTH_EAST | SOUTH_OR_SOUTH_WEST)
                || cardinals == (EAST_OR_SOUTH_EAST | WEST_OR_NORTH_WEST));
        boolean straightDiagonal = cardinals == 0
                && (diagonals == (NORTH_OR_NORTH_EAST | SOUTH_OR_SOUTH_WEST)
                || diagonals == (EAST_OR_SOUTH_EAST | WEST_OR_NORTH_WEST));
        return !straightCardinal && !straightDiagonal;
    }

    static boolean isStraightRunSection(int cardinalMask, int diagonalMask) {
        int cardinals = cardinalMask & 15;
        if ((diagonalMask & 15) != 0) {
            return false;
        }
        return Integer.bitCount(cardinals) == 1
                || cardinals == (NORTH_OR_NORTH_EAST | SOUTH_OR_SOUTH_WEST)
                || cardinals == (EAST_OR_SOUTH_EAST | WEST_OR_NORTH_WEST);
    }

    static int periodicPierStart(boolean[] blocked, int interval, int jointCount, int startingPier) {
        // A single joint fixes the rhythm on its open arm. The joint is one cell before the run.
        if (jointCount == 1) {
            return interval - 1;
        }
        int preferred = jointCount == 2 ? interval - 1 : Math.max(0, startingPier) % interval;
        boolean keepPreferredOnTie = jointCount == 2 || startingPier >= 0;
        int bestStart = preferred;
        int bestCount = -1;
        int bestEnds = -1;
        for (int offset = 0; offset < interval; offset++) {
            int first = (preferred + offset) % interval;
            int count = 0;
            int ends = 0;
            for (int index = first; index < blocked.length; index += interval) {
                if (!blocked[index]) {
                    count++;
                    if (index == 0 || index == blocked.length - 1) {
                        ends++;
                    }
                }
            }
            // The run excludes both joints. If every pier fits on the joint spacing,
            // keep the equal spans even when shifting would squeeze in another pier.
            if (jointCount == 2 && first == preferred && (count + 1) * interval == blocked.length + 1) {
                return first;
            }
            boolean betterEnds = count == bestCount && ends > bestEnds && (!keepPreferredOnTie || bestStart != preferred);
            if (count > bestCount || betterEnds) {
                bestStart = first;
                bestCount = count;
                bestEnds = ends;
            }
        }
        return bestStart;
    }
}
