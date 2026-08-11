package dev.openantiesp.paper.nativebridge;

/** Outcome of an owner-thread, non-loading native section capture. */
public enum SectionCaptureStatus {
    AVAILABLE,
    UNLOADED,
    WRONG_THREAD,
    OUT_OF_WORLD,
    FAILED
}
