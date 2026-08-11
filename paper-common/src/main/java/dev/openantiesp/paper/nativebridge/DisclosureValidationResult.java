package dev.openantiesp.paper.nativebridge;

import java.util.Objects;

/** Result of exact native state/revision validation; {@code -1} means no state was read. */
public record DisclosureValidationResult(
        DisclosureValidationStatus status,
        int observedNativeStateId) {
    public DisclosureValidationResult {
        Objects.requireNonNull(status, "status");
        boolean stateObserved = status == DisclosureValidationStatus.VALID
                || status == DisclosureValidationStatus.STATE_MISMATCH;
        if (stateObserved && observedNativeStateId < 0) {
            throw new IllegalArgumentException("observed state presence does not match validation status");
        }
        if (!stateObserved && observedNativeStateId != -1) {
            throw new IllegalArgumentException("unobserved native state ID must be -1");
        }
    }

    public static DisclosureValidationResult valid(int observedNativeStateId) {
        return new DisclosureValidationResult(DisclosureValidationStatus.VALID, observedNativeStateId);
    }

    public static DisclosureValidationResult stateMismatch(int observedNativeStateId) {
        return new DisclosureValidationResult(DisclosureValidationStatus.STATE_MISMATCH, observedNativeStateId);
    }

    public static DisclosureValidationResult rejected(DisclosureValidationStatus status) {
        if (status == DisclosureValidationStatus.VALID
                || status == DisclosureValidationStatus.STATE_MISMATCH) {
            throw new IllegalArgumentException(status + " requires an observed state");
        }
        return new DisclosureValidationResult(status, -1);
    }

    public boolean isValid() {
        return status == DisclosureValidationStatus.VALID;
    }
}
