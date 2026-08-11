package dev.openantiesp.core.scheduler;

/** Immutable priority metadata assigned by {@link BoundedWorkQueue}. */
public record QueuedWork<T>(
        WorkPriority priority,
        double distanceSquared,
        long sequence,
        T payload
) {
    public QueuedWork {
        if (priority == null || payload == null) {
            throw new NullPointerException("priority/payload");
        }
        if (!Double.isFinite(distanceSquared) || distanceSquared < 0.0) {
            throw new IllegalArgumentException("distanceSquared must be finite and non-negative");
        }
        if (sequence < 0L) {
            throw new IllegalArgumentException("sequence must be non-negative");
        }
    }
}
