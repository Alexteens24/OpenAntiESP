package dev.openantiesp.paper.config;

import java.util.Objects;

/**
 * Immutable, validated configuration shared by the packet and geometry layers.
 * The protection interval is half open: {@code [minY, maxY)}.
 */
public record ProtectionSettings(
        String worldName,
        int minY,
        int maxY,
        String belowZeroReplacement,
        String aboveZeroReplacement,
        int nearPlayerRadius,
        int perViewerCacheMiB,
        boolean metricsEnabled
) {
    public ProtectionSettings {
        worldName = requireText(worldName, "worldName");
        belowZeroReplacement = requireText(belowZeroReplacement, "belowZeroReplacement");
        aboveZeroReplacement = requireText(aboveZeroReplacement, "aboveZeroReplacement");
        if (minY >= maxY) {
            throw new IllegalArgumentException("protection.min-y must be lower than protection.max-y");
        }
        if (Math.floorMod(minY, 16) != 0 || Math.floorMod(maxY, 16) != 0) {
            throw new IllegalArgumentException("protection bounds must be aligned to 16-block sections");
        }
        if (nearPlayerRadius < 0) {
            throw new IllegalArgumentException("near-player-radius must not be negative");
        }
        if (perViewerCacheMiB < 1) {
            throw new IllegalArgumentException("per-viewer cache limit must be positive");
        }
    }

    public int firstProtectedSectionY() {
        return Math.floorDiv(minY, 16);
    }

    public int protectedSectionCount() {
        return (maxY - minY) / 16;
    }

    public boolean protectsY(int blockY) {
        return blockY >= minY && blockY < maxY;
    }

    public int lightMinY(int worldMinY) {
        return Math.max(worldMinY, minY - 15);
    }

    public int lightMaxYExclusive(int worldMaxY) {
        return Math.min(worldMaxY, maxY + 15);
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return trimmed;
    }
}
