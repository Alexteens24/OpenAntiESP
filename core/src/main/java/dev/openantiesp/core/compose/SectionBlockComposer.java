package dev.openantiesp.core.compose;

import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.viewer.DesiredVisibilityState;
import dev.openantiesp.core.viewer.DisclosureGrantValidator;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;

/** Composes a protected section without ever consulting authoritative world state. */
public final class SectionBlockComposer {
    private final DisclosurePolicy disclosurePolicy;

    public SectionBlockComposer(DisclosurePolicy disclosurePolicy) {
        this.disclosurePolicy = java.util.Objects.requireNonNull(disclosurePolicy, "disclosurePolicy");
    }

    public ComposedSection compose(
            UpstreamSectionBaseline upstream,
            DesiredVisibilityState desired,
            ViewerEpochSnapshot currentEpochs,
            long currentChunkGeneration,
            DisclosureGrantValidator validator
    ) {
        long[] disclosed = new long[DesiredVisibilityState.CELL_COUNT];
        for (int cell = 0; cell < disclosed.length; cell++) {
            disclosed[cell] = disclosurePolicy.disclosableMask(
                    upstream.known(),
                    upstream.sectionY(),
                    cell,
                    desired,
                    currentEpochs,
                    currentChunkGeneration,
                    validator
            );
        }

        int[] states = new int[UpstreamSectionBaseline.BLOCK_COUNT];
        for (int blockIndex = 0; blockIndex < states.length; blockIndex++) {
            int localX = blockIndex & 15;
            int localZ = (blockIndex >>> 4) & 15;
            int localY = (blockIndex >>> 8) & 15;
            int cell = ((localY >>> 2) << 4) | ((localZ >>> 2) << 2) | (localX >>> 2);
            int cellBit = ((localY & 3) << 4) | ((localZ & 3) << 2) | (localX & 3);
            boolean mayDisclose = (disclosed[cell] & (1L << cellBit)) != 0L;
            states[blockIndex] = mayDisclose
                    ? upstream.upstreamStateIdAtKnown(blockIndex)
                    : upstream.fakeStateIdAt(blockIndex);
        }
        return new ComposedSection(states, disclosed);
    }
}
