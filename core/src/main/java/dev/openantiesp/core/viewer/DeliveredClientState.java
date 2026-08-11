package dev.openantiesp.core.viewer;

/** Tracks which protected block presentations have actually been delivered upstream-equivalent. */
public final class DeliveredClientState {
    private final long[] disclosedBlocks = new long[DesiredVisibilityState.CELL_COUNT];

    public synchronized long disclosedMask(int cellIndex) {
        checkCell(cellIndex);
        return disclosedBlocks[cellIndex];
    }

    public synchronized void commitReveal(int cellIndex, long blocks) {
        checkCell(cellIndex);
        disclosedBlocks[cellIndex] |= blocks;
    }

    public synchronized void commitHide(int cellIndex, long blocks) {
        checkCell(cellIndex);
        disclosedBlocks[cellIndex] &= ~blocks;
    }

    public synchronized void commitExact(int cellIndex, long blocks) {
        checkCell(cellIndex);
        disclosedBlocks[cellIndex] = blocks;
    }

    public synchronized boolean hasAnyDisclosed() {
        for (long mask : disclosedBlocks) {
            if (mask != 0L) {
                return true;
            }
        }
        return false;
    }

    public synchronized long[] copyMasks() {
        return disclosedBlocks.clone();
    }

    public synchronized void clear() {
        java.util.Arrays.fill(disclosedBlocks, 0L);
    }

    private static void checkCell(int cellIndex) {
        if (cellIndex < 0 || cellIndex >= DesiredVisibilityState.CELL_COUNT) {
            throw new IndexOutOfBoundsException(cellIndex);
        }
    }
}
