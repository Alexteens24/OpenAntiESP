package dev.openantiesp.core.compose;

/** Canonical protected block states plus the proof-backed masks used to create them. */
public final class ComposedSection {
    private final int[] stateIds;
    private final long[] disclosedMasks;

    public ComposedSection(int[] stateIds, long[] disclosedMasks) {
        if (stateIds.length != 4096 || disclosedMasks.length != 64) {
            throw new IllegalArgumentException("invalid section composition dimensions");
        }
        this.stateIds = stateIds.clone();
        this.disclosedMasks = disclosedMasks.clone();
    }

    public int stateIdAt(int blockIndex) {
        return stateIds[blockIndex];
    }

    public int[] copyStateIds() {
        return stateIds.clone();
    }

    public long disclosedMask(int cellIndex) {
        return disclosedMasks[cellIndex];
    }

    public long[] copyDisclosedMasks() {
        return disclosedMasks.clone();
    }
}
