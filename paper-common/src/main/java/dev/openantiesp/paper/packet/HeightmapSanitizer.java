package dev.openantiesp.paper.packet;

import com.github.retrooper.packetevents.protocol.world.chunk.HeightmapType;
import java.util.EnumMap;
import java.util.Map;

/** Clamps protected underground heightmap values to the canonical solid cover. */
public final class HeightmapSanitizer {
    private static final int HEIGHTMAP_COLUMNS = 16 * 16;

    private HeightmapSanitizer() {
    }

    public static Map<HeightmapType, long[]> clamp(
            Map<HeightmapType, long[]> upstream,
            int worldMinY,
            int worldMaxY,
            int protectionMaxYExclusive
    ) {
        if (upstream == null || upstream.isEmpty()) {
            throw new IllegalArgumentException("modern chunk packet is missing heightmaps");
        }
        int worldHeight = Math.subtractExact(worldMaxY, worldMinY);
        int bits = ceilLog2(Math.addExact(worldHeight, 1));
        int minimumStoredHeight = Math.subtractExact(protectionMaxYExclusive, worldMinY);
        if (minimumStoredHeight < 0 || minimumStoredHeight > worldHeight) {
            throw new IllegalArgumentException("protection max is outside the world height");
        }

        Map<HeightmapType, long[]> result = new EnumMap<>(HeightmapType.class);
        for (Map.Entry<HeightmapType, long[]> entry : upstream.entrySet()) {
            long[] data = entry.getValue().clone();
            validateLength(data, bits);
            for (int column = 0; column < HEIGHTMAP_COLUMNS; column++) {
                if (read(data, bits, column) < minimumStoredHeight) {
                    write(data, bits, column, minimumStoredHeight);
                }
            }
            result.put(entry.getKey(), data);
        }
        return Map.copyOf(result);
    }

    static int read(long[] data, int bits, int index) {
        int valuesPerLong = Long.SIZE / bits;
        int word = index / valuesPerLong;
        int shift = (index - word * valuesPerLong) * bits;
        long mask = (1L << bits) - 1L;
        return (int) ((data[word] >>> shift) & mask);
    }

    static void write(long[] data, int bits, int index, int value) {
        long mask = (1L << bits) - 1L;
        if (value < 0 || ((long) value & ~mask) != 0L) {
            throw new IllegalArgumentException("heightmap value does not fit " + bits + " bits: " + value);
        }
        int valuesPerLong = Long.SIZE / bits;
        int word = index / valuesPerLong;
        int shift = (index - word * valuesPerLong) * bits;
        data[word] = (data[word] & ~(mask << shift)) | ((long) value << shift);
    }

    private static void validateLength(long[] data, int bits) {
        int valuesPerLong = Long.SIZE / bits;
        int expected = (HEIGHTMAP_COLUMNS + valuesPerLong - 1) / valuesPerLong;
        if (data.length != expected) {
            throw new IllegalArgumentException(
                    "invalid heightmap storage length " + data.length + "; expected " + expected);
        }
    }

    private static int ceilLog2(int value) {
        if (value <= 1) {
            return 1;
        }
        return Integer.SIZE - Integer.numberOfLeadingZeros(value - 1);
    }
}
