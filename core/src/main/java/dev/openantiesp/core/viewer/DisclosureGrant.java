package dev.openantiesp.core.viewer;

/**
 * Minimal bridge from the proof engine into per-viewer disclosure state.
 * Implementations may carry an opaque geometry read-set; validation is delegated
 * to {@link DisclosureGrantValidator} so this package stays geometry-independent.
 */
public interface DisclosureGrant {
    long viewerEpoch();

    long eyeEpoch();

    long protectionConfigEpoch();

    long chunkGeneration();

    int sectionY();

    int cellIndex();

    /** Bit mask for the 64 blocks inside {@link #cellIndex()}. */
    long visibleBlocks();

    default boolean permits(int blockIndex) {
        if (blockIndex < 0 || blockIndex >= 4096) {
            return false;
        }
        int localX = blockIndex & 15;
        int localZ = (blockIndex >>> 4) & 15;
        int localY = (blockIndex >>> 8) & 15;
        int expectedCell = ((localY >>> 2) << 4) | ((localZ >>> 2) << 2) | (localX >>> 2);
        if (expectedCell != cellIndex()) {
            return false;
        }
        int cellBit = ((localY & 3) << 4) | ((localZ & 3) << 2) | (localX & 3);
        return (visibleBlocks() & (1L << cellBit)) != 0L;
    }

    default boolean epochsMatch(ViewerEpochSnapshot current, long currentChunkGeneration) {
        return current.active()
                && viewerEpoch() == current.viewerEpoch()
                && eyeEpoch() == current.eyeEpoch()
                && protectionConfigEpoch() == current.protectionConfigEpoch()
                && chunkGeneration() == currentChunkGeneration;
    }
}
