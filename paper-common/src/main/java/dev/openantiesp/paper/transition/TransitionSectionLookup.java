package dev.openantiesp.paper.transition;

import dev.openantiesp.core.geometry.SectionLookup;

/**
 * Runs a transition against a linearized authoritative geometry view for one Bukkit world key.
 *
 * <p>The implementation must invoke the operation synchronously while preventing geometry
 * invalidation through its return. The owner-thread phase uses it for the complete proof and native
 * target validation. The connection-thread phase uses it for a final immutable proof check, direct
 * silent writes, and delivered-state acknowledgement; no Bukkit/NMS access is permitted there.</p>
 */
@FunctionalInterface
public interface TransitionSectionLookup {
    BarrierResult linearize(String worldKey, BarrierOperation operation);

    @FunctionalInterface
    interface BarrierOperation {
        BarrierResult execute(SectionLookup lookup);
    }

    enum BarrierResult {
        VALIDATED,
        ENQUEUED,
        INVALID,
        STALE,
        FAILURE_HANDLED
    }

}
