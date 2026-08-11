package dev.openantiesp.core.spatial;

/** Primitive coordinate packing used by hot-path geometry lookups. */
public final class CoordinatePacker {
    private static final int SECTION_XZ_BITS = 22;
    private static final int SECTION_Y_BITS = 20;
    private static final long SECTION_XZ_MASK = (1L << SECTION_XZ_BITS) - 1L;
    private static final long SECTION_Y_MASK = (1L << SECTION_Y_BITS) - 1L;
    private static final int MIN_SECTION_XZ = -(1 << (SECTION_XZ_BITS - 1));
    private static final int MAX_SECTION_XZ = (1 << (SECTION_XZ_BITS - 1)) - 1;
    private static final int MIN_SECTION_Y = -(1 << (SECTION_Y_BITS - 1));
    private static final int MAX_SECTION_Y = (1 << (SECTION_Y_BITS - 1)) - 1;

    private CoordinatePacker() {
    }

    public static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xffff_ffffL);
    }

    public static int chunkX(long chunkKey) {
        return (int) (chunkKey >> 32);
    }

    public static int chunkZ(long chunkKey) {
        return (int) chunkKey;
    }

    /**
     * Packs signed chunk X/Z coordinates and a signed section Y coordinate.
     * The layout is 22 bits X, 22 bits Z, and 20 bits Y.
     */
    public static long sectionKey(int chunkX, int sectionY, int chunkZ) {
        requireRange(chunkX, MIN_SECTION_XZ, MAX_SECTION_XZ, "chunkX");
        requireRange(chunkZ, MIN_SECTION_XZ, MAX_SECTION_XZ, "chunkZ");
        requireRange(sectionY, MIN_SECTION_Y, MAX_SECTION_Y, "sectionY");
        return ((chunkX & SECTION_XZ_MASK) << (SECTION_XZ_BITS + SECTION_Y_BITS))
            | ((chunkZ & SECTION_XZ_MASK) << SECTION_Y_BITS)
            | (sectionY & SECTION_Y_MASK);
    }

    public static long sectionKeyForBlock(int blockX, int blockY, int blockZ) {
        return sectionKey(sectionCoordinate(blockX), sectionCoordinate(blockY), sectionCoordinate(blockZ));
    }

    public static int sectionX(long sectionKey) {
        return signExtend(sectionKey >>> (SECTION_XZ_BITS + SECTION_Y_BITS), SECTION_XZ_BITS);
    }

    public static int sectionY(long sectionKey) {
        return signExtend(sectionKey, SECTION_Y_BITS);
    }

    public static int sectionZ(long sectionKey) {
        return signExtend(sectionKey >>> SECTION_Y_BITS, SECTION_XZ_BITS);
    }

    public static int sectionCoordinate(int blockCoordinate) {
        return Math.floorDiv(blockCoordinate, BlockIndex.SECTION_EDGE);
    }

    public static int localCoordinate(int blockCoordinate) {
        return Math.floorMod(blockCoordinate, BlockIndex.SECTION_EDGE);
    }

    public static int sectionMinBlock(int sectionCoordinate) {
        return Math.multiplyExact(sectionCoordinate, BlockIndex.SECTION_EDGE);
    }

    private static int signExtend(long value, int bits) {
        long mask = (1L << bits) - 1L;
        long sign = 1L << (bits - 1);
        long truncated = value & mask;
        return (int) ((truncated ^ sign) - sign);
    }

    private static void requireRange(int value, int minimum, int maximum, String name) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " out of packable range [" + minimum + ", "
                + maximum + "]: " + value);
        }
    }
}
