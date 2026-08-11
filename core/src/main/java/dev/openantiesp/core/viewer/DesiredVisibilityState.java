package dev.openantiesp.core.viewer;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** Desired per-block disclosure masks, where every non-zero mask is backed by a proof grant. */
public final class DesiredVisibilityState {
    public static final int CELL_COUNT = 64;

    private final AtomicReferenceArray<DisclosureGrant> grants = new AtomicReferenceArray<>(CELL_COUNT);

    public void install(DisclosureGrant grant) {
        if (grant.cellIndex() < 0 || grant.cellIndex() >= CELL_COUNT) {
            throw new IllegalArgumentException("cell index must be in [0,64)");
        }
        if (grant.visibleBlocks() == 0L) {
            grants.set(grant.cellIndex(), null);
        } else {
            grants.set(grant.cellIndex(), grant);
        }
    }

    public DisclosureGrant grant(int cellIndex) {
        checkCell(cellIndex);
        return grants.get(cellIndex);
    }

    public long desiredMask(int cellIndex) {
        DisclosureGrant grant = grant(cellIndex);
        return grant == null ? 0L : grant.visibleBlocks();
    }

    public void revokeCell(int cellIndex) {
        checkCell(cellIndex);
        grants.set(cellIndex, null);
    }

    public void revokeAll() {
        for (int cell = 0; cell < CELL_COUNT; cell++) {
            grants.set(cell, null);
        }
    }

    /**
     * Returns zero unless both epoch identity and live geometry validation pass.
     * The validator is deliberately invoked once per cell, not once per block.
     */
    public long validatedMask(
            int cellIndex,
            ViewerEpochSnapshot current,
            long currentChunkGeneration,
            DisclosureGrantValidator validator
    ) {
        DisclosureGrant grant = grant(cellIndex);
        if (grant == null || !grant.epochsMatch(current, currentChunkGeneration)) {
            return 0L;
        }
        return validator.isGeometryCurrent(grant) ? grant.visibleBlocks() : 0L;
    }

    private static void checkCell(int cellIndex) {
        if (cellIndex < 0 || cellIndex >= CELL_COUNT) {
            throw new IndexOutOfBoundsException(cellIndex);
        }
    }
}
