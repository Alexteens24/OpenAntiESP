package dev.openantiesp.core.presentation;

/** Independent block-light and sky-light upstream baselines for a section. */
public record UpstreamLightState(LightNibbleArray blockLight, LightNibbleArray skyLight) {
    public UpstreamLightState {
        if (blockLight == null || skyLight == null) {
            throw new NullPointerException("light channels");
        }
    }

    public static UpstreamLightState unknown() {
        return new UpstreamLightState(LightNibbleArray.unknown(), LightNibbleArray.unknown());
    }

    public static UpstreamLightState canonicalZero() {
        return new UpstreamLightState(LightNibbleArray.zero(), LightNibbleArray.zero());
    }

    public boolean known() {
        return blockLight.known() && skyLight.known();
    }

    public long estimatedBytes() {
        return 16L + blockLight.estimatedBytes() + skyLight.estimatedBytes();
    }
}
