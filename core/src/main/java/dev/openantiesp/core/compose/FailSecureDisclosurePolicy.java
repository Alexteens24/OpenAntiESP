package dev.openantiesp.core.compose;

import dev.openantiesp.core.viewer.DesiredVisibilityState;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.DisclosureGrantValidator;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;

/** Absence, mismatch, or failed validation of positive proof always resolves to MASK. */
public final class FailSecureDisclosurePolicy implements DisclosurePolicy {
    public static final FailSecureDisclosurePolicy INSTANCE = new FailSecureDisclosurePolicy();

    private FailSecureDisclosurePolicy() {
    }

    @Override
    public long disclosableMask(
            boolean upstreamPresentationKnown,
            int sectionY,
            int cellIndex,
            DesiredVisibilityState desired,
            ViewerEpochSnapshot currentEpochs,
            long currentChunkGeneration,
            DisclosureGrantValidator validator
    ) {
        if (!upstreamPresentationKnown || desired == null || currentEpochs == null || validator == null) {
            return 0L;
        }
        try {
            DisclosureGrant grant = desired.grant(cellIndex);
            if (grant == null || grant.sectionY() != sectionY) {
                return 0L;
            }
            return desired.validatedMask(cellIndex, currentEpochs, currentChunkGeneration, validator);
        } catch (RuntimeException validationFailure) {
            // Packet paths must never turn a validator/lookup failure into upstream disclosure.
            return 0L;
        }
    }
}
