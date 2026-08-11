package dev.openantiesp.core.spatial;

/**
 * Indexing helpers for the 4096 blocks in a 16x16x16 chunk section.
 *
 * <p>The layout intentionally matches Minecraft's common Y-Z-X ordering:
 * {@code (y << 8) | (z << 4) | x}.</p>
 */
public final class BlockIndex {
    public static final int SECTION_EDGE = 16;
    public static final int BLOCK_COUNT = 4096;

    private BlockIndex() {
    }

    public static int of(int localX, int localY, int localZ) {
        requireLocal(localX, "localX");
        requireLocal(localY, "localY");
        requireLocal(localZ, "localZ");
        return unchecked(localX, localY, localZ);
    }

    public static int unchecked(int localX, int localY, int localZ) {
        return (localY << 8) | (localZ << 4) | localX;
    }

    public static int x(int blockIndex) {
        requireIndex(blockIndex);
        return blockIndex & 15;
    }

    public static int y(int blockIndex) {
        requireIndex(blockIndex);
        return blockIndex >>> 8;
    }

    public static int z(int blockIndex) {
        requireIndex(blockIndex);
        return (blockIndex >>> 4) & 15;
    }

    public static int fromWorld(int blockX, int blockY, int blockZ) {
        return unchecked(blockX & 15, blockY & 15, blockZ & 15);
    }

    public static void requireIndex(int blockIndex) {
        if (blockIndex < 0 || blockIndex >= BLOCK_COUNT) {
            throw new IndexOutOfBoundsException("blockIndex must be in [0, 4095]: " + blockIndex);
        }
    }

    private static void requireLocal(int coordinate, String name) {
        if (coordinate < 0 || coordinate >= SECTION_EDGE) {
            throw new IndexOutOfBoundsException(name + " must be in [0, 15]: " + coordinate);
        }
    }
}
