package dev.openantiesp.core.presentation;

/**
 * Selects the deterministic state sent for a protected block while it is masked.
 *
 * <p>The returned value is an upstream/protocol-neutral integer chosen by the
 * adapter that owns the presentation. Core never interprets the value.</p>
 */
@FunctionalInterface
public interface ReplacementStrategy {
    int replacementStateId(int blockY);

    default int[] replacementStatesForSection(int sectionY) {
        int[] result = new int[16];
        int blockY = Math.multiplyExact(sectionY, 16);
        for (int localY = 0; localY < result.length; localY++) {
            int stateId = replacementStateId(blockY + localY);
            if (stateId < 0) {
                throw new IllegalStateException("replacement state id must be non-negative");
            }
            result[localY] = stateId;
        }
        return result;
    }
}
