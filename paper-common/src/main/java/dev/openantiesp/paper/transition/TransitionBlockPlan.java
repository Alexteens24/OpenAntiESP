package dev.openantiesp.paper.transition;

import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.spatial.CellIndex;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Pure deterministic composition of reveal/hide masks from a captured per-viewer baseline. */
public final class TransitionBlockPlan {
    private final List<BlockStateDelta> deltas;
    private final int[] revealedBlockIndices;

    private TransitionBlockPlan(List<BlockStateDelta> deltas, int[] revealedBlockIndices) {
        this.deltas = List.copyOf(deltas);
        this.revealedBlockIndices = revealedBlockIndices;
    }

    public static TransitionBlockPlan compose(
            UpstreamSectionBaseline baseline,
            int cellIndex,
            long revealMask,
            long hideMask) {
        Objects.requireNonNull(baseline, "baseline");
        CellIndex.requireIndex(cellIndex);
        if ((revealMask & hideMask) != 0L) {
            throw new IllegalArgumentException("reveal and hide masks must be disjoint");
        }
        if (revealMask != 0L && !baseline.known()) {
            throw new IllegalStateException("reveals require a known upstream block baseline");
        }
        long changed = revealMask | hideMask;
        if (changed == 0L) {
            throw new IllegalArgumentException("transition plan must change at least one block");
        }

        List<BlockStateDelta> deltas = new ArrayList<>(Long.bitCount(changed));
        int[] reveals = new int[Long.bitCount(revealMask)];
        int revealIndex = 0;
        long remaining = changed;
        while (remaining != 0L) {
            int blockBit = Long.numberOfTrailingZeros(remaining);
            long bit = 1L << blockBit;
            int blockIndex = CellIndex.blockIndex(cellIndex, blockBit);
            boolean reveal = (revealMask & bit) != 0L;
            int stateId = reveal
                    ? baseline.upstreamStateIdAtKnown(blockIndex)
                    : baseline.fakeStateIdAt(blockIndex);
            deltas.add(new BlockStateDelta(blockIndex, stateId));
            if (reveal) {
                reveals[revealIndex++] = blockIndex;
            }
            remaining &= ~bit;
        }
        return new TransitionBlockPlan(deltas, reveals);
    }

    public List<BlockStateDelta> deltas() {
        return deltas;
    }

    public int revealCount() {
        return revealedBlockIndices.length;
    }

    public int revealedBlockIndex(int index) {
        return revealedBlockIndices[index];
    }
}
