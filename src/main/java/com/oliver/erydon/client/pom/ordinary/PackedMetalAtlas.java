package com.oliver.erydon.client.pom.ordinary;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;
import java.util.function.IntUnaryOperator;

/** Exact zero-record lookup for the pinned Iris XHFP layout and ERYDON atlas table. */
final class PackedMetalAtlas {
    static final int STRIDE = 40;
    static final int MID_U = 20;
    private static final int SIZE = 1024;
    private static final int MAGIC = 0x0154454d;
    private static final int HEADER = 4;

    private final int width;
    private final int height;
    private final int columns;
    private final BitSet hasRecord;
    private final int[] recordOrigins;
    private final int[] recordSizes;

    private PackedMetalAtlas(int width, int height, int columns, BitSet hasRecord,
                            int[] recordOrigins, int[] recordSizes) {
        this.width = width;
        this.height = height;
        this.columns = columns;
        this.hasRecord = hasRecord;
        this.recordOrigins = recordOrigins;
        this.recordSizes = recordSizes;
    }

    static PackedMetalAtlas read(int imageWidth, int imageHeight, IntUnaryOperator pixel) {
        if (imageWidth != SIZE || imageHeight < 1 || imageHeight > 8192 || pixel.applyAsInt(3) != MAGIC) {
            return null;
        }
        int atlas = pixel.applyAsInt(0);
        int width = atlas & 65535;
        int height = atlas >>> 16;
        if (!powerOfTwoAtlas(width) || !powerOfTwoAtlas(height)) return null;
        int columns = (width + 15) / 16;
        int rows = (height + 15) / 16;
        int expected = columns | (rows << 16);
        int records = HEADER + columns * rows;
        int capacity = SIZE * imageHeight;
        if (pixel.applyAsInt(1) != expected || pixel.applyAsInt(2) != records || records > capacity) {
            return null;
        }
        BitSet blocked = new BitSet(columns * rows);
        int[] origins = new int[columns * rows], sizes = new int[columns * rows];
        for (int i = 0; i < columns * rows; i++) {
            int record = pixel.applyAsInt(HEADER + i);
            if (record != 0) {
                // A malformed nonzero record makes the entire atlas unknown.
                if (record < records || record > capacity - 5 || (record - records) % 5 != 0) {
                    return null;
                }
                int origin = pixel.applyAsInt(record);
                int size = pixel.applyAsInt(record + 1);
                int w = size & 65535, h = size >>> 16;
                int x = origin & 65535, y = origin >>> 16;
                if (w < 1 || h < 1 || x > width - w || y > height - h) {
                    // Keep all such entries stock, where the original GPU lookup owns validation.
                    origin = 0;
                    size = width | height << 16;
                }
                origins[i] = origin;
                sizes[i] = size;
                blocked.set(i);
            }
        }
        return new PackedMetalAtlas(width, height, columns, blocked, origins, sizes);
    }

    private static boolean powerOfTwoAtlas(int value) {
        return value >= 16 && value <= 16384 && (value & (value - 1)) == 0;
    }

    private boolean emptyRecord(int u, int v) {
        if (u >= 32768 || v >= 32768) return false;
        // For a power-of-two atlas, the unsigned 16-bit packed midpoint,
        // exact binary 2^-15 scale, GPU float multiply and integer floor
        // are represented exactly by these integer multiplies/shifts.
        int x = (u * width) >>> 15;
        int y = (v * height) >>> 15;
        int cell = (y >>> 4) * columns + (x >>> 4);
        if (!hasRecord.get(cell)) return true;
        int origin = recordOrigins[cell], size = recordSizes[cell];
        int left = origin & 65535, top = origin >>> 16;
        // The vertex shader leaves info=ivec4(0) when this midpoint misses the selected record box.
        return x < left || y < top || x >= left + (size & 65535) || y >= top + (size >>> 16);
    }

    boolean ordinaryVertex(ByteBuffer data, int at) {
        int midpoint = data.getInt(at + MID_U);
        // The assembled vertex lookup does not depend on mat or the inlay transport.
        // The stock fragment inlay condition requires this raw class to equal 1.
        return emptyRecord(midpoint & 65535, midpoint >>> 16);
    }

    int[] ordinaryRuns(ByteBuffer vertices, int firstVertex, int vertexCount, int minimum, int cap) {
        if (vertexCount <= 0 || (vertexCount & 3) != 0 || firstVertex < 0
                || (long) (firstVertex + (long) vertexCount) * STRIDE > vertices.limit()
                || minimum <= 0 || cap <= 0) return null;

        int quads = vertexCount / 4;
        int start = -1;
        int[] pairs = null;
        int used = 0;
        boolean exceeded = false;
        for (int quad = 0; quad <= quads; quad++) {
            // The sentinel quad closes a usable run at the very end.
            boolean ordinaryQuad = quad < quads && ordinarySlice(vertices, firstVertex + quad * 4, 4);
            if (ordinaryQuad) {
                if (start < 0) start = quad;
            } else if (start >= 0) {
                int count = quad - start;
                if (start == 0 && quad == quads) {
                    return new int[]{0, quads};
                }
                if (count >= minimum && !exceeded) {
                    if (used / 2 == cap) {
                        // Too many alternations: stay on the stock draw, with
                        // zero partial coverage rather than reordering it.
                        pairs = null;
                        exceeded = true;
                    } else {
                        if (pairs == null) pairs = new int[Math.min(8, cap * 2)];
                        if (used == pairs.length) {
                            pairs = Arrays.copyOf(pairs, Math.min(pairs.length * 2, cap * 2));
                        }
                        pairs[used++] = start;
                        pairs[used++] = count;
                    }
                }
                start = -1;
            }
        }
        return pairs == null ? null : Arrays.copyOf(pairs, used);
    }

    boolean ordinarySlice(ByteBuffer vertices, int first, int count) {
        for (int i = 0; i < count; i++) {
            if (!ordinaryVertex(vertices, (first + i) * STRIDE)) return false;
        }
        return count != 0;
    }
}
