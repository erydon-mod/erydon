package com.oliver.erydon.client.pom.ordinary;

import java.util.Arrays;

final class TerrainRangeSelector {
    private long[] low = new long[0], high = new long[0];
    private final int[] slots = new int[32], indices = new int[32], lengths = new int[32];
    private int limit, used, slotsUsed;

    private int keptRanges;

    void begin(int slotCount, int allowance) {
        if (allowance < 0 || allowance > lengths.length) throw new IllegalArgumentException("Unsupported ordinary run limit");
        if (low.length < slotCount) {
            low = new long[slotCount];
            high = new long[slotCount];
        }
        Arrays.fill(low, 0, slotCount, 0);
        Arrays.fill(high, 0, slotCount, 0);
        slotsUsed = slotCount;
        limit = allowance;
        used = keptRanges = 0;
    }

    void consider(int slot, int index, int length, boolean joinsWholeRun) {
        if (slot < 0 || slot >= slotsUsed || index < 0 || index >= 128 || length < 1) {
            throw new IllegalArgumentException("Invalid certified ordinary range");
        }
        if (joinsWholeRun) {
            accept(slot, index);
            return;
        }
        if (limit == 0) return;
        if (used < limit) {
            record(used++, slot, index, length);
            return;
        }
        int weakest = 0;
        for (int i = 1; i < used; i++) {
            if (lengths[i] < lengths[weakest] || lengths[i] == lengths[weakest]
                    && (slots[i] > slots[weakest] || slots[i] == slots[weakest] && indices[i] > indices[weakest])) {
                weakest = i;
            }
        }
        if (length > lengths[weakest]) record(weakest, slot, index, length);
    }

    private void record(int index, int slot, int range, int length) {
        slots[index] = slot;
        indices[index] = range;
        lengths[index] = length;
    }

    void finish() {
        for (int i = 0; i < used; i++) accept(slots[i], indices[i]);
    }

    private void accept(int slot, int range) {
        long mask = 1L << (range & 63);
        if (range < 64) low[slot] |= mask;
        else high[slot] |= mask;
        keptRanges++;
    }

    int selected(int slot, int[] output) {
        int size = 0;
        long bits = low[slot];
        while (bits != 0) {
            output[size++] = Long.numberOfTrailingZeros(bits);
            bits &= bits - 1;
        }
        bits = high[slot];
        while (bits != 0) {
            output[size++] = 64 + Long.numberOfTrailingZeros(bits);
            bits &= bits - 1;
        }
        return size;
    }

    int keptRanges() { return keptRanges; }
}
