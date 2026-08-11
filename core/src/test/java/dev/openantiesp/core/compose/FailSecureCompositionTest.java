package dev.openantiesp.core.compose;

import dev.openantiesp.core.presentation.BlockEntityPresentation;
import dev.openantiesp.core.presentation.LayeredReplacementStrategy;
import dev.openantiesp.core.presentation.UpstreamBlockEntityState;
import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.viewer.DesiredVisibilityState;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class FailSecureCompositionTest {
    @Test
    void discloseRequiresKnownUpstreamMatchingEpochAndCurrentGeometry() {
        int[] upstreamStates = new int[4096];
        Arrays.fill(upstreamStates, 1);
        upstreamStates[0] = 99;
        UpstreamSectionBaseline upstream = UpstreamSectionBaseline.capture(
                -4,
                upstreamStates,
                new LayeredReplacementStrategy(0, 1, 2)
        );
        DesiredVisibilityState desired = new DesiredVisibilityState();
        desired.install(new TestGrant(5, 7, 11, 13, -4, 0, 1L));
        SectionBlockComposer composer = new SectionBlockComposer(FailSecureDisclosurePolicy.INSTANCE);

        ComposedSection disclosed = composer.compose(
                upstream,
                desired,
                new ViewerEpochSnapshot(5, 7, 11, true),
                13,
                grant -> true
        );
        assertEquals(99, disclosed.stateIdAt(0));
        assertEquals(1L, disclosed.disclosedMask(0));

        ComposedSection staleEye = composer.compose(
                upstream,
                desired,
                new ViewerEpochSnapshot(5, 8, 11, true),
                13,
                grant -> true
        );
        assertEquals(1, staleEye.stateIdAt(0));

        ComposedSection failedValidator = composer.compose(
                upstream,
                desired,
                new ViewerEpochSnapshot(5, 7, 11, true),
                13,
                grant -> { throw new IllegalStateException("dirty"); }
        );
        assertEquals(1, failedValidator.stateIdAt(0));

        ComposedSection wrongChunkGeneration = composer.compose(
                upstream,
                desired,
                new ViewerEpochSnapshot(5, 7, 11, true),
                14,
                grant -> true
        );
        assertEquals(1, wrongChunkGeneration.stateIdAt(0));
    }

    @Test
    void blockEntitiesAreFilteredByValidatedBlockMask() {
        UpstreamBlockEntityState entities = UpstreamBlockEntityState.capture(new BlockEntityPresentation[]{
                new BlockEntityPresentation(0, 1, new byte[]{1}),
                new BlockEntityPresentation(1, 1, new byte[]{2})
        });

        BlockEntityPresentation[] filtered = new BlockEntityComposer().compose(entities, masks(1L));

        assertEquals(1, filtered.length);
        assertEquals(0, filtered[0].blockIndex());
        assertEquals(0, new BlockEntityComposer().compose(UpstreamBlockEntityState.unknown(), masks(-1L)).length);
    }

    private static long[] masks(long firstCell) {
        long[] masks = new long[64];
        masks[0] = firstCell;
        return masks;
    }

    private record TestGrant(
            long viewerEpoch,
            long eyeEpoch,
            long protectionConfigEpoch,
            long chunkGeneration,
            int sectionY,
            int cellIndex,
            long visibleBlocks
    ) implements DisclosureGrant {
    }
}
