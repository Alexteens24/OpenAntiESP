package dev.openantiesp.core.scheduler;

/** Thread-safe hard budget reset by the owner scheduler at the start of each tick. */
public final class WorkBudget {
    private final WorkLimits limits;
    private int rayStarts;
    private int traversedVoxels;
    private int candidateCells;
    private int transitionBlocks;
    private int validationSections;
    private long validationNanos;
    private long tick;
    private boolean initialized;

    public WorkBudget(WorkLimits limits) {
        this.limits = java.util.Objects.requireNonNull(limits, "limits");
    }

    public synchronized void beginTick(long tick) {
        if (tick < 0L || initialized && tick <= this.tick) {
            throw new IllegalArgumentException("tick must advance monotonically");
        }
        initialized = true;
        this.tick = tick;
        rayStarts = 0;
        traversedVoxels = 0;
        candidateCells = 0;
        transitionBlocks = 0;
        validationSections = 0;
        validationNanos = 0L;
    }

    /** Atomically reserves all requested categories or none of them. */
    public synchronized boolean tryConsume(WorkCost cost) {
        if (exceeds(rayStarts, cost.rayStarts(), limits.rayStarts())
                || exceeds(traversedVoxels, cost.traversedVoxels(), limits.traversedVoxels())
                || exceeds(candidateCells, cost.candidateCells(), limits.candidateCells())
                || exceeds(transitionBlocks, cost.transitionBlocks(), limits.transitionBlocks())
                || exceeds(validationSections, cost.validationSections(), limits.validationSections())
                || exceeds(validationNanos, cost.validationNanos(), limits.validationNanos())) {
            return false;
        }
        rayStarts += cost.rayStarts();
        traversedVoxels += cost.traversedVoxels();
        candidateCells += cost.candidateCells();
        transitionBlocks += cost.transitionBlocks();
        validationSections += cost.validationSections();
        validationNanos += cost.validationNanos();
        return true;
    }

    public synchronized WorkCost consumed() {
        return new WorkCost(
                rayStarts,
                traversedVoxels,
                candidateCells,
                transitionBlocks,
                validationSections,
                validationNanos
        );
    }

    /**
     * Charges measured validation time after an uninterruptible transition
     * call. One call may overrun the deadline, but the overrun is retained so
     * every later validation in the same tick is rejected.
     */
    public synchronized void chargeMeasuredValidationNanos(long alreadyReserved, long measuredNanos) {
        if (alreadyReserved < 0L || measuredNanos < 0L) {
            throw new IllegalArgumentException("validation timing must be non-negative");
        }
        long additional = Math.max(0L, measuredNanos - alreadyReserved);
        validationNanos = Math.addExact(validationNanos, additional);
    }

    public synchronized long tick() {
        return tick;
    }

    public WorkLimits limits() {
        return limits;
    }

    private static boolean exceeds(int consumed, int requested, int maximum) {
        if (requested == 0) {
            return false;
        }
        return requested > maximum - consumed;
    }

    private static boolean exceeds(long consumed, long requested, long maximum) {
        if (requested == 0L) {
            return false;
        }
        return requested > maximum - consumed;
    }
}
