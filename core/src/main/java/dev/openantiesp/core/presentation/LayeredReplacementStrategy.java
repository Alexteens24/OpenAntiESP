package dev.openantiesp.core.presentation;

/** A deterministic two-layer replacement strategy, e.g. deepslate below Y=0 and stone above. */
public record LayeredReplacementStrategy(
        int splitY,
        int belowStateId,
        int atOrAboveStateId
) implements ReplacementStrategy {
    public LayeredReplacementStrategy {
        if (belowStateId < 0 || atOrAboveStateId < 0) {
            throw new IllegalArgumentException("replacement state ids must be non-negative");
        }
    }

    @Override
    public int replacementStateId(int blockY) {
        return blockY < splitY ? belowStateId : atOrAboveStateId;
    }
}
