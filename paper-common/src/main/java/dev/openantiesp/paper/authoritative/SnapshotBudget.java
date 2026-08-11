package dev.openantiesp.paper.authoritative;

/** Hard owner-thread budget for one snapshot service tick. */
public record SnapshotBudget(int maximumSections, long maximumNanos) {
    public SnapshotBudget {
        if (maximumSections < 1) {
            throw new IllegalArgumentException("maximumSections must be positive");
        }
        if (maximumNanos < 1L) {
            throw new IllegalArgumentException("maximumNanos must be positive");
        }
    }

    public static SnapshotBudget conservativeDefault() {
        return new SnapshotBudget(4, 1_000_000L);
    }
}
