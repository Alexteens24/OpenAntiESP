package dev.openantiesp.core.presentation;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PresentationPrimitiveTest {
    @Test
    void lightChannelsPreserveUnknownZeroAndPresentStates() {
        assertFalse(LightNibbleArray.unknown().known());
        assertEquals(LightNibbleArray.Kind.ZERO, LightNibbleArray.capture(new byte[2048]).kind());

        byte[] encoded = new byte[2048];
        encoded[0] = (byte) 0xa3;
        LightNibbleArray light = LightNibbleArray.capture(encoded);
        encoded[0] = 0;

        assertEquals(3, light.valueAt(0));
        assertEquals(10, light.valueAt(1));
        byte[] copy = light.encodedBytes();
        copy[0] = 0;
        assertEquals(3, light.valueAt(0));
    }

    @Test
    void blockEntityStateIsSortedSparseAndImmutable() {
        byte[] payload = {1, 2, 3};
        BlockEntityPresentation later = new BlockEntityPresentation(200, 8, payload);
        BlockEntityPresentation earlier = new BlockEntityPresentation(10, 7, new byte[]{4});
        payload[0] = 99;

        UpstreamBlockEntityState state = UpstreamBlockEntityState.capture(
                new BlockEntityPresentation[]{later, earlier}
        );

        assertEquals(10, state.entries()[0].blockIndex());
        assertArrayEquals(new byte[]{1, 2, 3}, state.at(200).orElseThrow().payload());
        assertEquals(1, state.without(10).size());
        assertEquals(3, state.with(new BlockEntityPresentation(30, 9, new byte[0])).size());
    }

    @Test
    void boundedStoreDoesNotSilentlyEvict() {
        ReplacementStrategy replacement = y -> 1;
        int[] states = new int[4096];
        Arrays.fill(states, 1);
        UpstreamSectionPresentation presentation = new UpstreamSectionPresentation(
                UpstreamSectionBaseline.capture(-4, states, replacement),
                UpstreamBlockEntityState.knownEmpty(),
                UpstreamLightState.canonicalZero()
        );
        UpstreamPresentationStore store = new UpstreamPresentationStore(presentation.estimatedBytes());

        assertTrue(store.put(1L, presentation));
        assertFalse(store.put(2L, presentation));
        assertEquals(1, store.chunkCount());
        assertTrue(store.get(1L, -4).isPresent());
        store.removeChunk(1L);
        assertEquals(0L, store.estimatedBytes());
    }
}
