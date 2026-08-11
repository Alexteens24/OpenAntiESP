package dev.openantiesp.fixtures;

import dev.openantiesp.core.compose.ComposedSection;
import java.util.Arrays;

/**
 * A protocol-independent fixture for the block-state portion of a chunk section.
 *
 * <p>The fixture deliberately rebuilds its palette from the states that will be
 * delivered. It models the security property required from the real packet
 * encoder: a masked state must not survive as an unused palette entry.</p>
 */
public final class CanonicalSectionPacketFixture {
    public static final int BLOCK_COUNT = 4096;

    private final int[] states;
    private final int[] palette;
    private final int[] paletteIndices;

    private CanonicalSectionPacketFixture(int[] states, int[] palette, int[] paletteIndices) {
        this.states = states;
        this.palette = palette;
        this.paletteIndices = paletteIndices;
    }

    public static CanonicalSectionPacketFixture from(ComposedSection section) {
        if (section == null) {
            throw new NullPointerException("section");
        }
        return fromStates(section.copyStateIds());
    }

    public static CanonicalSectionPacketFixture fromStates(int[] deliveredStateIds) {
        if (deliveredStateIds.length != BLOCK_COUNT) {
            throw new IllegalArgumentException("section must contain exactly 4096 block states");
        }
        int[] states = deliveredStateIds.clone();
        for (int blockIndex = 0; blockIndex < states.length; blockIndex++) {
            if (states[blockIndex] < 0) {
                throw new IllegalArgumentException("state id must be non-negative at " + blockIndex);
            }
        }

        int[] sorted = states.clone();
        Arrays.sort(sorted);
        int unique = 1;
        for (int index = 1; index < sorted.length; index++) {
            if (sorted[index] != sorted[unique - 1]) {
                sorted[unique++] = sorted[index];
            }
        }
        int[] palette = Arrays.copyOf(sorted, unique);
        int[] paletteIndices = new int[BLOCK_COUNT];
        for (int blockIndex = 0; blockIndex < states.length; blockIndex++) {
            paletteIndices[blockIndex] = Arrays.binarySearch(palette, states[blockIndex]);
        }
        return new CanonicalSectionPacketFixture(states, palette, paletteIndices);
    }

    public static int[] uniformStates(int stateId) {
        if (stateId < 0) {
            throw new IllegalArgumentException("state id must be non-negative");
        }
        int[] states = new int[BLOCK_COUNT];
        Arrays.fill(states, stateId);
        return states;
    }

    public int stateAt(int blockIndex) {
        checkBlockIndex(blockIndex);
        return states[blockIndex];
    }

    public int decodedStateAt(int blockIndex) {
        checkBlockIndex(blockIndex);
        return palette[paletteIndices[blockIndex]];
    }

    public boolean paletteContains(int stateId) {
        return Arrays.binarySearch(palette, stateId) >= 0;
    }

    public int[] copyPalette() {
        return palette.clone();
    }

    public int[] copyPaletteIndices() {
        return paletteIndices.clone();
    }

    private static void checkBlockIndex(int blockIndex) {
        if (blockIndex < 0 || blockIndex >= BLOCK_COUNT) {
            throw new IndexOutOfBoundsException(blockIndex);
        }
    }
}
