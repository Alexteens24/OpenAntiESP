package dev.openantiesp.paper.nativebridge;

/** Fail-closed outcome of the last-moment native disclosure check. */
public enum DisclosureValidationStatus {
    VALID,
    UNLOADED,
    WRONG_THREAD,
    OUT_OF_WORLD,
    REVISION_MISMATCH,
    STATE_MISMATCH,
    FAILED
}
