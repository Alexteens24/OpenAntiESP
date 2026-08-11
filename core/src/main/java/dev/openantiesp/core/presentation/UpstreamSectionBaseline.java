package dev.openantiesp.core.presentation;

import java.util.Arrays;
import java.util.OptionalInt;

/**
 * Immutable, canonical upstream block presentation for one 16-cubed section.
 *
 * <p>Only states different from the deterministic replacement are retained.
 * The mask is therefore safe to reuse as the canonical fake representation:
 * hidden state IDs never remain as unused palette entries.</p>
 */
public final class UpstreamSectionBaseline {
    public static final int BLOCK_COUNT = 4096;
    private static final int MASK_WORDS = BLOCK_COUNT / Long.SIZE;

    private final int sectionY;
    private final boolean known;
    private final int[] replacementByLocalY;
    private final long[] differenceMask;
    private final short[] rankPrefix;
    private final int[] palette;
    private final PackedPaletteIndices paletteIndices;

    private UpstreamSectionBaseline(
            int sectionY,
            boolean known,
            int[] replacementByLocalY,
            long[] differenceMask,
            short[] rankPrefix,
            int[] palette,
            PackedPaletteIndices paletteIndices
    ) {
        this.sectionY = sectionY;
        this.known = known;
        this.replacementByLocalY = replacementByLocalY;
        this.differenceMask = differenceMask;
        this.rankPrefix = rankPrefix;
        this.palette = palette;
        this.paletteIndices = paletteIndices;
    }

    public static UpstreamSectionBaseline unknown(int sectionY, ReplacementStrategy replacement) {
        return new UpstreamSectionBaseline(
                sectionY,
                false,
                replacement.replacementStatesForSection(sectionY),
                new long[MASK_WORDS],
                new short[MASK_WORDS + 1],
                new int[0],
                PackedPaletteIndices.pack(new int[0], 1)
        );
    }

    public static UpstreamSectionBaseline capture(
            int sectionY,
            int[] upstreamStateIds,
            ReplacementStrategy replacement
    ) {
        if (upstreamStateIds.length != BLOCK_COUNT) {
            throw new IllegalArgumentException("section must contain exactly 4096 block states");
        }
        int[] replacementByY = replacement.replacementStatesForSection(sectionY);
        long[] mask = new long[MASK_WORDS];
        int[] differingStates = new int[BLOCK_COUNT];
        int differenceCount = 0;
        for (int blockIndex = 0; blockIndex < BLOCK_COUNT; blockIndex++) {
            int stateId = upstreamStateIds[blockIndex];
            if (stateId < 0) {
                throw new IllegalArgumentException("state id must be non-negative at " + blockIndex);
            }
            int localY = blockIndex >>> 8;
            if (stateId != replacementByY[localY]) {
                mask[blockIndex >>> 6] |= 1L << (blockIndex & 63);
                differingStates[differenceCount++] = stateId;
            }
        }

        int[] palette = canonicalPalette(differingStates, differenceCount);
        int[] indices = new int[differenceCount];
        for (int index = 0; index < differenceCount; index++) {
            indices[index] = Arrays.binarySearch(palette, differingStates[index]);
        }
        return new UpstreamSectionBaseline(
                sectionY,
                true,
                replacementByY,
                mask,
                buildRankPrefix(mask),
                palette,
                PackedPaletteIndices.pack(indices, Math.max(1, palette.length))
        );
    }

    private static int[] canonicalPalette(int[] states, int count) {
        if (count == 0) {
            return new int[0];
        }
        int[] sorted = Arrays.copyOf(states, count);
        Arrays.sort(sorted);
        int unique = 1;
        for (int index = 1; index < sorted.length; index++) {
            if (sorted[index] != sorted[unique - 1]) {
                sorted[unique++] = sorted[index];
            }
        }
        return Arrays.copyOf(sorted, unique);
    }

    private static short[] buildRankPrefix(long[] mask) {
        short[] prefix = new short[mask.length + 1];
        int total = 0;
        for (int index = 0; index < mask.length; index++) {
            total += Long.bitCount(mask[index]);
            prefix[index + 1] = (short) total;
        }
        return prefix;
    }

    public boolean known() {
        return known;
    }

    public int sectionY() {
        return sectionY;
    }

    public int differenceCount() {
        return Short.toUnsignedInt(rankPrefix[MASK_WORDS]);
    }

    public int fakeStateIdAt(int blockIndex) {
        checkBlockIndex(blockIndex);
        return replacementByLocalY[blockIndex >>> 8];
    }

    public boolean differsFromFakeAt(int blockIndex) {
        checkBlockIndex(blockIndex);
        return (differenceMask[blockIndex >>> 6] & (1L << (blockIndex & 63))) != 0L;
    }

    /** Returns empty when the upstream baseline itself is unknown. */
    public OptionalInt upstreamStateIdAt(int blockIndex) {
        checkBlockIndex(blockIndex);
        if (!known) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(upstreamStateIdAtKnown(blockIndex));
    }

    /** Allocation-free lookup for callers that have already established {@link #known()}. */
    public int upstreamStateIdAtKnown(int blockIndex) {
        checkBlockIndex(blockIndex);
        if (!known) {
            throw new IllegalStateException("upstream presentation is unknown");
        }
        int wordIndex = blockIndex >>> 6;
        int bitIndex = blockIndex & 63;
        long bit = 1L << bitIndex;
        if ((differenceMask[wordIndex] & bit) == 0L) {
            return replacementByLocalY[blockIndex >>> 8];
        }
        long precedingBits = bitIndex == 0 ? 0L : differenceMask[wordIndex] & (bit - 1L);
        int ordinal = Short.toUnsignedInt(rankPrefix[wordIndex]) + Long.bitCount(precedingBits);
        return palette[paletteIndices.get(ordinal)];
    }

    public int[] copyUpstreamStates() {
        if (!known) {
            throw new IllegalStateException("upstream presentation is unknown");
        }
        int[] result = new int[BLOCK_COUNT];
        for (int blockIndex = 0; blockIndex < BLOCK_COUNT; blockIndex++) {
            result[blockIndex] = upstreamStateIdAtKnown(blockIndex);
        }
        return result;
    }

    public UpstreamSectionBaseline withState(int blockIndex, int upstreamStateId) {
        checkBlockIndex(blockIndex);
        if (!known) {
            throw new IllegalStateException("cannot apply an update to an unknown baseline");
        }
        if (upstreamStateId < 0) {
            throw new IllegalArgumentException("state id must be non-negative");
        }
        int[] states = copyUpstreamStates();
        states[blockIndex] = upstreamStateId;
        int sectionBaseY = Math.multiplyExact(sectionY, 16);
        return capture(sectionY, states, y -> replacementByLocalY[y - sectionBaseY]);
    }

    public long[] copyDifferenceMask() {
        return differenceMask.clone();
    }

    public int[] copyPalette() {
        return palette.clone();
    }

    public long estimatedBytes() {
        return 32L
                + Integer.BYTES * (long) replacementByLocalY.length
                + Long.BYTES * (long) differenceMask.length
                + Short.BYTES * (long) rankPrefix.length
                + Integer.BYTES * (long) palette.length
                + paletteIndices.estimatedBytes();
    }

    private static void checkBlockIndex(int blockIndex) {
        if (blockIndex < 0 || blockIndex >= BLOCK_COUNT) {
            throw new IndexOutOfBoundsException(blockIndex);
        }
    }
}
