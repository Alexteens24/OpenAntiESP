package dev.openantiesp.core.presentation;

import java.util.Arrays;

/** Compact fixed-width integer storage used by presentation palettes. */
final class PackedPaletteIndices {
    private final int size;
    private final int bitsPerEntry;
    private final long mask;
    private final long[] words;

    private PackedPaletteIndices(int size, int bitsPerEntry, long[] words) {
        this.size = size;
        this.bitsPerEntry = bitsPerEntry;
        this.mask = bitsPerEntry == 0 ? 0L : (1L << bitsPerEntry) - 1L;
        this.words = words;
    }

    static PackedPaletteIndices pack(int[] values, int valueCount) {
        if (valueCount < 1) {
            throw new IllegalArgumentException("valueCount must be positive");
        }
        int bits = valueCount == 1 ? 0 : 32 - Integer.numberOfLeadingZeros(valueCount - 1);
        if (bits == 0) {
            for (int value : values) {
                if (value != 0) {
                    throw new IllegalArgumentException("single-value palette requires zero indices");
                }
            }
            return new PackedPaletteIndices(values.length, 0, new long[0]);
        }

        long bitCount = (long) values.length * bits;
        long[] words = new long[Math.toIntExact((bitCount + 63L) >>> 6)];
        long mask = (1L << bits) - 1L;
        for (int index = 0; index < values.length; index++) {
            int value = values[index];
            if (value < 0 || value >= valueCount) {
                throw new IllegalArgumentException("palette index out of range at " + index);
            }
            long bitIndex = (long) index * bits;
            int wordIndex = (int) (bitIndex >>> 6);
            int shift = (int) (bitIndex & 63L);
            words[wordIndex] |= ((long) value & mask) << shift;
            if (shift + bits > 64) {
                words[wordIndex + 1] |= ((long) value & mask) >>> (64 - shift);
            }
        }
        return new PackedPaletteIndices(values.length, bits, words);
    }

    int get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException(index);
        }
        if (bitsPerEntry == 0) {
            return 0;
        }
        long bitIndex = (long) index * bitsPerEntry;
        int wordIndex = (int) (bitIndex >>> 6);
        int shift = (int) (bitIndex & 63L);
        long value = words[wordIndex] >>> shift;
        if (shift + bitsPerEntry > 64) {
            value |= words[wordIndex + 1] << (64 - shift);
        }
        return (int) (value & mask);
    }

    int size() {
        return size;
    }

    int estimatedBytes() {
        return Integer.BYTES * 2 + Long.BYTES + Long.BYTES * words.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PackedPaletteIndices that
                && size == that.size
                && bitsPerEntry == that.bitsPerEntry
                && Arrays.equals(words, that.words);
    }

    @Override
    public int hashCode() {
        int result = 31 * size + bitsPerEntry;
        return 31 * result + Arrays.hashCode(words);
    }
}
