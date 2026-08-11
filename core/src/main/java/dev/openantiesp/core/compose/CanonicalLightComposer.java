package dev.openantiesp.core.compose;

import dev.openantiesp.core.presentation.UpstreamLightState;

/** V1 light policy: protected light volume is always canonical zero, including after disclosure. */
public final class CanonicalLightComposer {
    public UpstreamLightState composeProtected() {
        return UpstreamLightState.canonicalZero();
    }
}
