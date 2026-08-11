package dev.openantiesp.core.presentation;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class UpstreamSectionBaselineTest {
    private static final ReplacementStrategy REPLACEMENT = new LayeredReplacementStrategy(0, 10, 20);

    @Test
    void canonicalBaselineStoresOnlyDifferencesAndSortedPalette() {
        int[] states = new int[4096];
        Arrays.fill(states, 10);
        states[0] = 44;
        states[63] = 42;
        states[64] = 43;
        states[4095] = 42;

        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(-1, states, REPLACEMENT);

        assertTrue(baseline.known());
        assertEquals(4, baseline.differenceCount());
        assertArrayEquals(new int[]{42, 43, 44}, baseline.copyPalette());
        assertEquals(44, baseline.upstreamStateIdAt(0).orElseThrow());
        assertEquals(42, baseline.upstreamStateIdAt(63).orElseThrow());
        assertEquals(43, baseline.upstreamStateIdAt(64).orElseThrow());
        assertEquals(10, baseline.upstreamStateIdAt(65).orElseThrow());
        assertEquals(10, baseline.fakeStateIdAt(4095));

        UpstreamSectionBaseline updated = baseline.withState(0, 10);
        assertEquals(3, updated.differenceCount());
        assertEquals(10, updated.upstreamStateIdAt(0).orElseThrow());
    }

    @Test
    void packedPaletteRoundTripsAcrossWordBoundaries() {
        int[] states = new int[4096];
        for (int index = 0; index < states.length; index++) {
            states[index] = 100 + index % 257;
        }

        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(-2, states, REPLACEMENT);

        assertArrayEquals(states, baseline.copyUpstreamStates());
        assertEquals(257, baseline.copyPalette().length);
    }

    @Test
    void unknownBaselineNeverSynthesizesUpstreamData() {
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.unknown(0, REPLACEMENT);

        assertFalse(baseline.known());
        assertTrue(baseline.upstreamStateIdAt(0).isEmpty());
        assertEquals(20, baseline.fakeStateIdAt(0));
        assertThrows(IllegalStateException.class, baseline::copyUpstreamStates);
        assertThrows(IllegalStateException.class, () -> baseline.withState(0, 3));
    }
}
