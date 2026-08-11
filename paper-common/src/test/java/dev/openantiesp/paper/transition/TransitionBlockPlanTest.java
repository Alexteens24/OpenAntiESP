package dev.openantiesp.paper.transition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.spatial.CellIndex;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

final class TransitionBlockPlanTest {
    @Test
    void composesRevealsFromUpstreamAndHidesFromDeterministicFakeBaseline() {
        int[] upstream = new int[UpstreamSectionBaseline.BLOCK_COUNT];
        Arrays.fill(upstream, 3);
        int revealBlock = CellIndex.blockIndex(5, 2);
        int hideBlock = CellIndex.blockIndex(5, 9);
        upstream[revealBlock] = 77;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(2, upstream, ignored -> 3);

        TransitionBlockPlan plan = TransitionBlockPlan.compose(
                baseline, 5, 1L << 2, 1L << 9);

        assertEquals(
                java.util.List.of(
                        new BlockStateDelta(revealBlock, 77),
                        new BlockStateDelta(hideBlock, 3)),
                plan.deltas());
        assertEquals(1, plan.revealCount());
        assertEquals(revealBlock, plan.revealedBlockIndex(0));
    }

    @Test
    void unknownBaselineCanHideButCannotReveal() {
        UpstreamSectionBaseline unknown = UpstreamSectionBaseline.unknown(2, ignored -> 3);

        TransitionBlockPlan hide = TransitionBlockPlan.compose(unknown, 0, 0L, 1L);
        assertEquals(3, hide.deltas().getFirst().stateId());
        assertThrows(IllegalStateException.class,
                () -> TransitionBlockPlan.compose(unknown, 0, 1L, 0L));
    }
}
