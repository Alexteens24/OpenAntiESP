package dev.openantiesp.paper.transition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class PresentationNativeBoundaryTest {
    @Test
    void axPresentationIdMayDifferFromAcceptedNativeAuthorityId() {
        int[] upstream = new int[UpstreamSectionBaseline.BLOCK_COUNT];
        Arrays.fill(upstream, 7);
        upstream[0] = 41;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(-1, upstream, ignored -> 7);
        TransitionBlockPlan plan = TransitionBlockPlan.compose(baseline, 0, 1L, 0L);

        AtomicInteger validatedNativeId = new AtomicInteger(-1);
        boolean valid = PresentationNativeBoundary.validate(41, 9_001, nativeStateId -> {
            validatedNativeId.set(nativeStateId);
            return true;
        });

        assertTrue(valid);
        assertEquals(9_001, validatedNativeId.get());
        assertEquals(41, plan.deltas().getFirst().stateId());
    }
}
