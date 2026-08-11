package dev.openantiesp.core.scheduler;

/** Primitive units charged against one scheduler tick. */
public record WorkCost(
        int rayStarts,
        int traversedVoxels,
        int candidateCells,
        int transitionBlocks,
        int validationSections,
        long validationNanos
) {
    public static final WorkCost ZERO = new WorkCost(0, 0, 0, 0, 0, 0L);

    public WorkCost {
        if (rayStarts < 0 || traversedVoxels < 0 || candidateCells < 0
                || transitionBlocks < 0 || validationSections < 0 || validationNanos < 0L) {
            throw new IllegalArgumentException("work costs must be non-negative");
        }
    }
}
