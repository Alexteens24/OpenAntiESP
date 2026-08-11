package dev.openantiesp.fixtures;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.compose.FailSecureDisclosurePolicy;
import dev.openantiesp.core.compose.SectionBlockComposer;
import dev.openantiesp.core.presentation.LayeredReplacementStrategy;
import dev.openantiesp.core.presentation.ReplacementStrategy;
import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.viewer.DesiredVisibilityState;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import org.junit.jupiter.api.Test;

final class CanonicalPaletteSecurityTest {
    private static final int FAKE = 17;
    private static final int SECRET = 4_242;
    private static final int SECTION_Y = -3;
    private static final int SECRET_BLOCK = 0;
    private static final ReplacementStrategy REPLACEMENT = new LayeredReplacementStrategy(0, FAKE, FAKE);
    private static final SectionBlockComposer COMPOSER =
            new SectionBlockComposer(FailSecureDisclosurePolicy.INSTANCE);
    private static final ViewerEpochSnapshot CURRENT = new ViewerEpochSnapshot(7, 11, 13, true);

    @Test
    void maskedStateIsAbsentEvenAsUnusedPaletteEntry() {
        int[] upstream = CanonicalSectionPacketFixture.uniformStates(FAKE);
        upstream[SECRET_BLOCK] = SECRET;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(SECTION_Y, upstream, REPLACEMENT);

        var composed = COMPOSER.compose(
                baseline,
                new DesiredVisibilityState(),
                CURRENT,
                19,
                ignored -> true
        );
        var encoded = CanonicalSectionPacketFixture.from(composed);

        assertArrayEquals(new int[] {FAKE}, encoded.copyPalette());
        assertFalse(encoded.paletteContains(SECRET));
        for (int blockIndex = 0; blockIndex < CanonicalSectionPacketFixture.BLOCK_COUNT; blockIndex++) {
            assertEquals(FAKE, encoded.decodedStateAt(blockIndex));
        }
    }

    @Test
    void onlyAValidPositiveGrantCanAddUpstreamStateToPalette() {
        int[] upstream = CanonicalSectionPacketFixture.uniformStates(FAKE);
        upstream[SECRET_BLOCK] = SECRET;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(SECTION_Y, upstream, REPLACEMENT);
        DesiredVisibilityState desired = new DesiredVisibilityState();
        desired.install(new TestGrant(7, 11, 13, 19, SECTION_Y, 0, 1L));

        var composed = COMPOSER.compose(baseline, desired, CURRENT, 19, ignored -> true);
        var encoded = CanonicalSectionPacketFixture.from(composed);

        assertTrue(encoded.paletteContains(SECRET));
        assertEquals(SECRET, encoded.decodedStateAt(SECRET_BLOCK));
        assertEquals(FAKE, encoded.decodedStateAt(SECRET_BLOCK + 1));
    }

    @Test
    void staleGrantCannotLeakIntoPalette() {
        int[] upstream = CanonicalSectionPacketFixture.uniformStates(FAKE);
        upstream[SECRET_BLOCK] = SECRET;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(SECTION_Y, upstream, REPLACEMENT);
        DesiredVisibilityState desired = new DesiredVisibilityState();
        desired.install(new TestGrant(7, 10, 13, 19, SECTION_Y, 0, 1L));

        var composed = COMPOSER.compose(baseline, desired, CURRENT, 19, ignored -> true);
        var encoded = CanonicalSectionPacketFixture.from(composed);

        assertFalse(encoded.paletteContains(SECRET));
        assertEquals(FAKE, encoded.decodedStateAt(SECRET_BLOCK));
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
