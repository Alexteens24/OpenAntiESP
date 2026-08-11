package dev.openantiesp.paper.visibility;

import dev.openantiesp.core.scheduler.WorkLimits;
import java.util.Objects;

/** Hard bounds for the asynchronous proof scheduler. */
public record VisibilityCoordinatorSettings(
        int workerThreads,
        int pendingCapacity,
        int workerQueueCapacity,
        int completedCapacity,
        int maximumDispatchPerTick,
        int maximumCompletedPerTick,
        double maximumDistance,
        int maximumSamplesPerBlock,
        int maximumVoxelOperationsPerRay,
        WorkLimits workLimits
) {
    public VisibilityCoordinatorSettings {
        if (workerThreads <= 0 || pendingCapacity <= 0 || workerQueueCapacity <= 0
                || completedCapacity <= 0 || maximumDispatchPerTick <= 0
                || maximumCompletedPerTick <= 0 || maximumSamplesPerBlock <= 0
                || maximumSamplesPerBlock > 1024 || maximumVoxelOperationsPerRay <= 0) {
            throw new IllegalArgumentException("coordinator limits must be positive and samples at most 1024");
        }
        if (!Double.isFinite(maximumDistance) || maximumDistance <= 0.0) {
            throw new IllegalArgumentException("maximumDistance must be finite and positive");
        }
        workLimits = Objects.requireNonNull(workLimits, "workLimits");

        // A cell job reserves its worst case before it enters a worker. Validate
        // that the integer accounting cannot wrap and weaken a hard limit.
        Math.multiplyExact(64, maximumSamplesPerBlock);
        Math.multiplyExact(
                Math.multiplyExact(64, maximumSamplesPerBlock),
                maximumVoxelOperationsPerRay
        );
    }

    public static VisibilityCoordinatorSettings v1Defaults() {
        int processors = Runtime.getRuntime().availableProcessors();
        return new VisibilityCoordinatorSettings(
                Math.max(1, Math.min(4, processors - 1)),
                16_384,
                256,
                2_048,
                16,
                512,
                192.0,
                4,
                1_024,
                WorkLimits.v1Defaults()
        );
    }

    int maximumRaysPerCell() {
        return Math.multiplyExact(64, maximumSamplesPerBlock);
    }

    int maximumVoxelsPerCell() {
        return Math.multiplyExact(maximumRaysPerCell(), maximumVoxelOperationsPerRay);
    }
}
