package dev.openantiesp.paper.visibility;

import dev.openantiesp.core.visibility.CellDisclosureGrant;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import java.util.Objects;
import java.util.UUID;

/**
 * Owner-thread request to make delivered state converge on proof-backed desired state.
 *
 * <p>A non-zero {@link #revealMask()} is only a candidate. The packet integration
 * must validate the corresponding native source states, compose from the captured
 * upstream presentation, send the delta, and only then acknowledge it.</p>
 */
public record VisibilityTransition(
        UUID viewerId,
        String worldKey,
        long chunkKey,
        long chunkGeneration,
        int sectionY,
        int cellIndex,
        long desiredMask,
        long deliveredMask,
        ViewerEpochSnapshot epochs,
        CellDisclosureGrant grant
) {
    public VisibilityTransition {
        viewerId = Objects.requireNonNull(viewerId, "viewerId");
        worldKey = Objects.requireNonNull(worldKey, "worldKey");
        epochs = Objects.requireNonNull(epochs, "epochs");
        if (chunkGeneration < 0L) {
            throw new IllegalArgumentException("chunkGeneration must be non-negative");
        }
        if (cellIndex < 0 || cellIndex >= 64) {
            throw new IllegalArgumentException("cellIndex must be in [0,64)");
        }
        if (desiredMask == deliveredMask) {
            throw new IllegalArgumentException("transition must change delivered state");
        }
        if (desiredMask != 0L) {
            if (grant == null || grant.visibleBlocks() != desiredMask) {
                throw new IllegalArgumentException("non-zero desired state requires its exact proof grant");
            }
            if (grant.chunkGeneration() != chunkGeneration
                    || grant.sectionY() != sectionY
                    || grant.cellIndex() != cellIndex) {
                throw new IllegalArgumentException("grant identity does not match transition");
            }
        } else if (grant != null) {
            throw new IllegalArgumentException("fully masked transition cannot carry a disclosure grant");
        }
    }

    public long revealMask() {
        return desiredMask & ~deliveredMask;
    }

    public long hideMask() {
        return deliveredMask & ~desiredMask;
    }

    public boolean requiresNativeValidation() {
        return revealMask() != 0L;
    }
}
