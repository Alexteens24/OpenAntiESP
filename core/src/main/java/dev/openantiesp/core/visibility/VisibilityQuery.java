package dev.openantiesp.core.visibility;

/** A proof request from a server-authoritative eye position to one protected block. */
public record VisibilityQuery(
    double eyeX,
    double eyeY,
    double eyeZ,
    int targetBlockX,
    int targetBlockY,
    int targetBlockZ,
    double maximumDistance,
    int maximumSamples
) {
    public static final double DEFAULT_MAXIMUM_DISTANCE = 256.0;
    public static final int DEFAULT_MAXIMUM_SAMPLES = 32;

    public VisibilityQuery {
        if (!Double.isFinite(eyeX) || !Double.isFinite(eyeY) || !Double.isFinite(eyeZ)) {
            throw new IllegalArgumentException("eye position must be finite");
        }
        if (!Double.isFinite(maximumDistance) || maximumDistance <= 0.0) {
            throw new IllegalArgumentException("maximumDistance must be finite and positive");
        }
        if (maximumSamples <= 0 || maximumSamples > 1024) {
            throw new IllegalArgumentException("maximumSamples must be in [1, 1024]");
        }
    }

    public static VisibilityQuery of(
        double eyeX,
        double eyeY,
        double eyeZ,
        int targetBlockX,
        int targetBlockY,
        int targetBlockZ
    ) {
        return new VisibilityQuery(
            eyeX, eyeY, eyeZ,
            targetBlockX, targetBlockY, targetBlockZ,
            DEFAULT_MAXIMUM_DISTANCE,
            DEFAULT_MAXIMUM_SAMPLES
        );
    }
}
