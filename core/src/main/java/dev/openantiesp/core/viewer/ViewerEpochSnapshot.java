package dev.openantiesp.core.viewer;

/** Immutable identity/freshness snapshot captured when visibility work starts. */
public record ViewerEpochSnapshot(
        long viewerEpoch,
        long eyeEpoch,
        long protectionConfigEpoch,
        boolean active
) {
    public ViewerEpochSnapshot {
        if (viewerEpoch < 0 || eyeEpoch < 0 || protectionConfigEpoch < 0) {
            throw new IllegalArgumentException("epochs must be non-negative");
        }
    }
}
