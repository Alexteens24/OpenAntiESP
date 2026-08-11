package dev.openantiesp.core.scheduler;

/** Hard per-tick work limits; zero deliberately disables that category. */
public record WorkLimits(
        int rayStarts,
        int traversedVoxels,
        int candidateCells,
        int transitionBlocks,
        int validationSections,
        long validationNanos
) {
    public WorkLimits {
        if (rayStarts < 0 || traversedVoxels < 0 || candidateCells < 0
                || transitionBlocks < 0 || validationSections < 0 || validationNanos < 0L) {
            throw new IllegalArgumentException("work limits must be non-negative");
        }
    }

    public static WorkLimits v1Defaults() {
        // maximumDispatchPerTick is 16, so this reserves the exact worst-case
        // voxel work for at most 16 complete 64-block cell jobs. The previous
        // 262,144 limit admitted only one cell/tick (~16 seconds for one five-
        // section chunk) despite four bounded workers.
        return new WorkLimits(8_192, 4_194_304, 1_024, 4_096, 4_096, 2_000_000L);
    }
}
