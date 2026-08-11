package dev.openantiesp.core.viewer;

/** Desired versus delivered disclosure state for one protected chunk section. */
public final class ViewerSectionState {
    private final int sectionY;
    private final DesiredVisibilityState desired = new DesiredVisibilityState();
    private final DeliveredClientState delivered = new DeliveredClientState();

    public ViewerSectionState(int sectionY) {
        this.sectionY = sectionY;
    }

    public int sectionY() {
        return sectionY;
    }

    public DesiredVisibilityState desired() {
        return desired;
    }

    public DeliveredClientState delivered() {
        return delivered;
    }

    public void revokeDesired() {
        desired.revokeAll();
    }
}
