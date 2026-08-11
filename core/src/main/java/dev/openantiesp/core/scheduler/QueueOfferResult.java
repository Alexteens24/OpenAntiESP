package dev.openantiesp.core.scheduler;

import java.util.Optional;

/** Result of bounded admission. A present displaced item must be cancelled/released by the caller. */
public record QueueOfferResult<T>(boolean accepted, QueuedWork<T> displaced) {
    public Optional<QueuedWork<T>> displacedWork() {
        return Optional.ofNullable(displaced);
    }
}
