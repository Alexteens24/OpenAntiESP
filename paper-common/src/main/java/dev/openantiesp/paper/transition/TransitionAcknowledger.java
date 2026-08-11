package dev.openantiesp.paper.transition;

import dev.openantiesp.paper.visibility.VisibilityTransition;
import java.util.function.Supplier;

/**
 * Linearizes a connection-thread transition with the coordinator and commits its delivered mask.
 *
 * <p>The gateway's final lock order is coordinator, viewer state, then authoritative repository.
 * Implementations must not acquire any of those locks in reverse order.</p>
 */
public interface TransitionAcknowledger {
    /** Runs the complete final commit while excluding coordinator-side desired-state changes. */
    <T> T linearizeCommit(Supplier<? extends T> operation);

    /** Records a mask only after its packet writes have succeeded. */
    boolean acknowledge(VisibilityTransition transition, long actualDeliveredMask);
}
