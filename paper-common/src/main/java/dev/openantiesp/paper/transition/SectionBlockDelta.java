package dev.openantiesp.paper.transition;

import java.util.List;
import java.util.Objects;

/** A non-empty, immutable MULTI_BLOCK_CHANGE payload for one chunk section. */
public record SectionBlockDelta(
        int chunkX,
        int sectionY,
        int chunkZ,
        List<BlockStateDelta> blocks) {
    public SectionBlockDelta {
        Objects.requireNonNull(blocks, "blocks");
        blocks = List.copyOf(blocks);
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException("section delta must contain at least one block");
        }
    }
}
