package dev.openantiesp.core.visibility;

/** Proof state. Only {@link #PROVEN_VISIBLE} permits disclosure. */
public enum VisibilityResult {
    PROVEN_VISIBLE,
    PROVEN_BLOCKED,
    UNKNOWN;

    public boolean permitsDisclosure() {
        return this == PROVEN_VISIBLE;
    }
}
