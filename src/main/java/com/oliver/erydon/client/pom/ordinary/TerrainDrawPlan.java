package com.oliver.erydon.client.pom.ordinary;

import java.util.Arrays;
import java.util.function.IntUnaryOperator;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

final class TerrainDrawPlan {
    private int[] bases = new int[128], counts = new int[128];
    private long[] pointers = new long[128];
    private boolean[] kinds = new boolean[128];
    private int size, ordinaryRuns;
    private long partialIndices;

    int size() { return size; }
    int ordinaryRuns() { return ordinaryRuns; }
    long partialIndices() { return partialIndices; }
    boolean ordinaryAt(int position) { return kinds[position]; }

    void clear() {
        size = ordinaryRuns = 0;
        partialIndices = 0;
    }

    void add(int base, int count, long pointer, boolean ordinary, boolean subdivision) {
        if (size == bases.length) {
            int requested = size * 2;
            bases = Arrays.copyOf(bases, requested);
            counts = Arrays.copyOf(counts, requested);
            pointers = Arrays.copyOf(pointers, requested);
            kinds = Arrays.copyOf(kinds, requested);
        }
        if (ordinary && (size == 0 || !kinds[size - 1])) ordinaryRuns++;
        if (subdivision && ordinary) partialIndices += count;
        bases[size] = base;
        counts[size] = count;
        pointers[size] = pointer;
        kinds[size] = ordinary;
        size++;
    }

    boolean addRanges(int base, int elementCount, long pointer, int ranges,
                      IntUnaryOperator firstQuad, IntUnaryOperator quadCount) {
        // Every stock slot traverses the same generated OpenGL quad-index stream at offset 0.
        // Child slot starts at the relocated base vertex but preserves the original ordered absolute vertices.
        if (pointer != 0 || base < 0 || elementCount <= 0 || elementCount % 6 != 0) return false;
        int quads = elementCount / 6;
        if ((long)base + 4L * quads > Integer.MAX_VALUE) return false;
        int previous = 0;
        for (int i = 0; i < ranges; i++) {
            int first = firstQuad.applyAsInt(i);
            int count = quadCount.applyAsInt(i);
            if (first < previous || count < 1 || first > quads - count) return false;
            previous = first + count;
        }
        int cursor = 0;
        for (int i = 0; i < ranges; i++) {
            int first = firstQuad.applyAsInt(i);
            int count = quadCount.applyAsInt(i);
            if (cursor < first) {
                add(base + 4*cursor, 6*(first-cursor), pointer, false, true);
            }
            add(base + 4*first, 6*count, pointer, true, true);
            cursor = first + count;
        }
        if (cursor < quads) add(base + 4*cursor, 6*(quads-cursor), pointer, false, true);
        return true;
    }

    void copyTo(MultiDrawBatch output, int start, int end) {
        int entries = end-start;
        if (entries > output.capacity()) throw new IllegalArgumentException("Native split batch is too small");
        for (int i = 0; i < entries; i++) {
            int src = start + i;
            MemoryUtil.memPutInt(output.pBaseVertex + (long) i*4, bases[src]);
            MemoryUtil.memPutInt(output.pElementCount + (long) i*4, counts[src]);
            MemoryUtil.memPutAddress(output.pElementPointer + (long) i*Pointer.POINTER_SIZE, pointers[src]);
        }
        output.size = entries;
    }

}
