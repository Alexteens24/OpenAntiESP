package dev.openantiesp.core.visibility;

import dev.openantiesp.core.geometry.SectionLookup;

/** Stable proof-engine boundary consumed by schedulers and bounded near-player checks. */
@FunctionalInterface
public interface VisibilityEngine {
    VisibilityProof evaluate(SectionLookup world, VisibilityQuery query);
}
