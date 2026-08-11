package dev.openantiesp.paper.nativebridge;

import dev.openantiesp.core.geometry.SectionGeometry;
import java.util.Objects;

/** Version-neutral result which never exposes or retains a Bukkit/NMS world object. */
public record SectionCaptureResult(
        SectionCaptureStatus status,
        long sectionRevision,
        SectionGeometry geometry) {
    public SectionCaptureResult {
        Objects.requireNonNull(status, "status");
        if (status == SectionCaptureStatus.AVAILABLE) {
            if (sectionRevision < 0L) {
                throw new IllegalArgumentException("available capture revision must be non-negative");
            }
            Objects.requireNonNull(geometry, "geometry");
            if (!geometry.hasCompleteSourceSnapshot()) {
                throw new IllegalArgumentException("available capture requires a complete native source snapshot");
            }
        } else if (sectionRevision != -1L || geometry != null) {
            throw new IllegalArgumentException("unavailable captures cannot contain a revision or geometry");
        }
    }

    public static SectionCaptureResult available(long sectionRevision, SectionGeometry geometry) {
        return new SectionCaptureResult(SectionCaptureStatus.AVAILABLE, sectionRevision, geometry);
    }

    public static SectionCaptureResult unavailable(SectionCaptureStatus status) {
        if (status == SectionCaptureStatus.AVAILABLE) {
            throw new IllegalArgumentException("AVAILABLE requires geometry");
        }
        return new SectionCaptureResult(status, -1L, null);
    }

    public boolean isAvailable() {
        return status == SectionCaptureStatus.AVAILABLE;
    }
}
