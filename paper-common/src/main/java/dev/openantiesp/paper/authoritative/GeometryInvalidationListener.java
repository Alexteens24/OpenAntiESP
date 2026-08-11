package dev.openantiesp.paper.authoritative;

/**
 * Non-blocking hook used to revoke viewer grants when geometry becomes dirty and
 * retry proof work when an immutable snapshot becomes available.
 * Implementations must not read Bukkit state or wait for visibility workers.
 */
@FunctionalInterface
public interface GeometryInvalidationListener {
    void onSectionInvalidated(long sectionKey, long geometryEpoch);

    /** A formerly unavailable section is now an immutable CLEAN snapshot. */
    default void onSectionPublished(long sectionKey, long geometryEpoch) {
    }

    default void onWorldInvalidated(long geometryEpoch) {
    }
}
