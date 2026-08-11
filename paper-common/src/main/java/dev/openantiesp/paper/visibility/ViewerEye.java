package dev.openantiesp.paper.visibility;

import java.util.Objects;

/** Immutable, server-authoritative player eye position captured on an owning thread. */
public record ViewerEye(String worldKey, double x, double y, double z) {
    public ViewerEye {
        worldKey = Objects.requireNonNull(worldKey, "worldKey");
        if (worldKey.isBlank()) {
            throw new IllegalArgumentException("worldKey must not be blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("eye coordinates must be finite");
        }
    }
}
