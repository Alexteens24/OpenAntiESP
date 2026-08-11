package dev.openantiesp.core.spatial;

/** Indexing helpers for the sixty-four 4x4x4 cells in a chunk section. */
public final class CellIndex {
    public static final int CELL_EDGE = 4;
    public static final int CELL_COUNT = 64;
    public static final int BLOCKS_PER_CELL = 64;

    private CellIndex() {
    }

    public static int of(int cellX, int cellY, int cellZ) {
        requireCellCoordinate(cellX, "cellX");
        requireCellCoordinate(cellY, "cellY");
        requireCellCoordinate(cellZ, "cellZ");
        return unchecked(cellX, cellY, cellZ);
    }

    public static int unchecked(int cellX, int cellY, int cellZ) {
        return (cellY << 4) | (cellZ << 2) | cellX;
    }

    public static int fromLocalBlock(int localX, int localY, int localZ) {
        return unchecked(localX >>> 2, localY >>> 2, localZ >>> 2);
    }

    public static int fromBlockIndex(int blockIndex) {
        return fromLocalBlock(BlockIndex.x(blockIndex), BlockIndex.y(blockIndex), BlockIndex.z(blockIndex));
    }

    public static int x(int cellIndex) {
        requireIndex(cellIndex);
        return cellIndex & 3;
    }

    public static int y(int cellIndex) {
        requireIndex(cellIndex);
        return cellIndex >>> 4;
    }

    public static int z(int cellIndex) {
        requireIndex(cellIndex);
        return (cellIndex >>> 2) & 3;
    }

    /** Returns the bit position for a block within its 4x4x4 cell. */
    public static int blockBit(int localX, int localY, int localZ) {
        return ((localY & 3) << 4) | ((localZ & 3) << 2) | (localX & 3);
    }

    public static int blockBit(int blockIndex) {
        return blockBit(BlockIndex.x(blockIndex), BlockIndex.y(blockIndex), BlockIndex.z(blockIndex));
    }

    public static int blockIndex(int cellIndex, int blockBit) {
        requireIndex(cellIndex);
        if (blockBit < 0 || blockBit >= BLOCKS_PER_CELL) {
            throw new IndexOutOfBoundsException("blockBit must be in [0, 63]: " + blockBit);
        }
        int localX = (x(cellIndex) << 2) | (blockBit & 3);
        int localY = (y(cellIndex) << 2) | (blockBit >>> 4);
        int localZ = (z(cellIndex) << 2) | ((blockBit >>> 2) & 3);
        return BlockIndex.unchecked(localX, localY, localZ);
    }

    public static void requireIndex(int cellIndex) {
        if (cellIndex < 0 || cellIndex >= CELL_COUNT) {
            throw new IndexOutOfBoundsException("cellIndex must be in [0, 63]: " + cellIndex);
        }
    }

    private static void requireCellCoordinate(int coordinate, String name) {
        if (coordinate < 0 || coordinate >= CELL_EDGE) {
            throw new IndexOutOfBoundsException(name + " must be in [0, 3]: " + coordinate);
        }
    }
}
