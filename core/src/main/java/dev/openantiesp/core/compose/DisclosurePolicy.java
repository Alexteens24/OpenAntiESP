package dev.openantiesp.core.compose;

import dev.openantiesp.core.viewer.DesiredVisibilityState;
import dev.openantiesp.core.viewer.DisclosureGrantValidator;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;

/** Resolves proof-backed desired state into permission to use captured upstream data. */
public interface DisclosurePolicy {
    long disclosableMask(
            boolean upstreamPresentationKnown,
            int sectionY,
            int cellIndex,
            DesiredVisibilityState desired,
            ViewerEpochSnapshot currentEpochs,
            long currentChunkGeneration,
            DisclosureGrantValidator validator
    );

    default DisclosureDecision decideBlock(
            boolean upstreamPresentationKnown,
            int sectionY,
            int blockIndex,
            DesiredVisibilityState desired,
            ViewerEpochSnapshot currentEpochs,
            long currentChunkGeneration,
            DisclosureGrantValidator validator
    ) {
        if (blockIndex < 0 || blockIndex >= 4096) {
            return DisclosureDecision.MASK;
        }
        int localX = blockIndex & 15;
        int localZ = (blockIndex >>> 4) & 15;
        int localY = (blockIndex >>> 8) & 15;
        int cellIndex = ((localY >>> 2) << 4) | ((localZ >>> 2) << 2) | (localX >>> 2);
        int cellBit = ((localY & 3) << 4) | ((localZ & 3) << 2) | (localX & 3);
        long mask = disclosableMask(
                upstreamPresentationKnown,
                sectionY,
                cellIndex,
                desired,
                currentEpochs,
                currentChunkGeneration,
                validator
        );
        return (mask & (1L << cellBit)) != 0L
                ? DisclosureDecision.DISCLOSE_UPSTREAM
                : DisclosureDecision.MASK;
    }
}
