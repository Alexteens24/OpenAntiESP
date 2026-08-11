package dev.openantiesp.core.visibility;

import dev.openantiesp.core.geometry.GeometryReadSet;
import java.util.Objects;

/** Immutable result and dependency set produced by the visibility engine. */
public final class VisibilityProof {
    public enum UnknownReason {
        NONE,
        NO_CLEAR_SAMPLE,
        MISSING_OR_DIRTY_GEOMETRY,
        EMPTY_DISCLOSURE_TARGET,
        OUT_OF_RANGE,
        REVISION_CONFLICT,
        WORK_LIMIT_REACHED
    }

    private final VisibilityResult result;
    private final UnknownReason unknownReason;
    private final VisibilityQuery query;
    private final GeometryReadSet readSet;
    private final double sampleX;
    private final double sampleY;
    private final double sampleZ;
    private final int raysTested;
    private final long voxelsTraversed;

    private VisibilityProof(
        VisibilityResult result,
        UnknownReason unknownReason,
        VisibilityQuery query,
        GeometryReadSet readSet,
        double sampleX,
        double sampleY,
        double sampleZ,
        int raysTested,
        long voxelsTraversed
    ) {
        this.result = Objects.requireNonNull(result, "result");
        this.unknownReason = Objects.requireNonNull(unknownReason, "unknownReason");
        this.query = Objects.requireNonNull(query, "query");
        this.readSet = Objects.requireNonNull(readSet, "readSet");
        this.sampleX = sampleX;
        this.sampleY = sampleY;
        this.sampleZ = sampleZ;
        this.raysTested = raysTested;
        this.voxelsTraversed = voxelsTraversed;
        if (result == VisibilityResult.PROVEN_VISIBLE && unknownReason != UnknownReason.NONE) {
            throw new IllegalArgumentException("visible proof cannot have an unknown reason");
        }
        if (result != VisibilityResult.PROVEN_VISIBLE && unknownReason == UnknownReason.NONE) {
            throw new IllegalArgumentException("non-visible result requires a reason");
        }
    }

    static VisibilityProof visible(
        VisibilityQuery query,
        GeometryReadSet readSet,
        double sampleX,
        double sampleY,
        double sampleZ,
        int raysTested,
        long voxelsTraversed
    ) {
        return new VisibilityProof(
            VisibilityResult.PROVEN_VISIBLE,
            UnknownReason.NONE,
            query,
            readSet,
            sampleX,
            sampleY,
            sampleZ,
            raysTested,
            voxelsTraversed
        );
    }

    static VisibilityProof unknown(
        VisibilityQuery query,
        UnknownReason reason,
        int raysTested,
        long voxelsTraversed
    ) {
        return new VisibilityProof(
            VisibilityResult.UNKNOWN,
            reason,
            query,
            GeometryReadSet.empty(),
            Double.NaN,
            Double.NaN,
            Double.NaN,
            raysTested,
            voxelsTraversed
        );
    }

    public VisibilityResult result() {
        return result;
    }

    public UnknownReason unknownReason() {
        return unknownReason;
    }

    public VisibilityQuery query() {
        return query;
    }

    public GeometryReadSet readSet() {
        return readSet;
    }

    public double sampleX() {
        return sampleX;
    }

    public double sampleY() {
        return sampleY;
    }

    public double sampleZ() {
        return sampleZ;
    }

    public int raysTested() {
        return raysTested;
    }

    public long voxelsTraversed() {
        return voxelsTraversed;
    }

    public boolean permitsDisclosure() {
        return result.permitsDisclosure();
    }
}
