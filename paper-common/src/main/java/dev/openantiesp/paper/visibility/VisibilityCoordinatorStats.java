package dev.openantiesp.paper.visibility;

import dev.openantiesp.core.scheduler.WorkCost;

/** Point-in-time scheduler counters for diagnostics and overload tests. */
public record VisibilityCoordinatorStats(
        boolean running,
        int pendingJobs,
        int workerQueueDepth,
        int inFlightJobs,
        int completedResults,
        long acceptedJobs,
        long rejectedJobs,
        long visibleProofs,
        long unknownProofs,
        long raysCast,
        long rayVoxelsTraversed,
        long staleResults,
        long droppedResults,
        long transitionRequests,
        long transitionSinkFailures,
        WorkCost currentTickWork
) {
}
