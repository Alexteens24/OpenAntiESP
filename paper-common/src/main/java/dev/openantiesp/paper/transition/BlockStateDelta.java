package dev.openantiesp.paper.transition;

import dev.openantiesp.core.spatial.BlockIndex;

/** One immutable section-local state change ready for the PacketEvents boundary. */
public record BlockStateDelta(int blockIndex, int stateId) {
    public BlockStateDelta {
        BlockIndex.requireIndex(blockIndex);
        if (stateId < 0) {
            throw new IllegalArgumentException("stateId must be non-negative");
        }
    }
}
