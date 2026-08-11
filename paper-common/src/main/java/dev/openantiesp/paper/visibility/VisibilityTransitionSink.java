package dev.openantiesp.paper.visibility;

/** Receives owner-thread transition candidates; it must never source reveals from the live world. */
@FunctionalInterface
public interface VisibilityTransitionSink {
    void requestTransition(VisibilityTransition transition);
}
