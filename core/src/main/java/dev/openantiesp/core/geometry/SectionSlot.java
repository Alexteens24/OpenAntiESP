package dev.openantiesp.core.geometry;

import java.util.Objects;

/** Immutable state of one atomically replaceable authoritative section slot. */
public record SectionSlot(State state, long stamp, long chunkGeneration, SectionGeometry geometry) {
    public enum State {
        MISSING,
        DIRTY,
        CLEAN
    }

    public static final SectionSlot ABSENT = new SectionSlot(State.MISSING, 0L, 0L, null);

    public SectionSlot {
        Objects.requireNonNull(state, "state");
        if (stamp < 0L || chunkGeneration < 0L) {
            throw new IllegalArgumentException("stamp and chunkGeneration must be non-negative");
        }
        if ((state == State.CLEAN) != (geometry != null)) {
            throw new IllegalArgumentException("only CLEAN slots contain geometry");
        }
    }

    public static SectionSlot missing(long stamp, long chunkGeneration) {
        return new SectionSlot(State.MISSING, stamp, chunkGeneration, null);
    }

    public static SectionSlot dirty(long stamp, long chunkGeneration) {
        return new SectionSlot(State.DIRTY, stamp, chunkGeneration, null);
    }

    public static SectionSlot clean(long stamp, long chunkGeneration, SectionGeometry geometry) {
        return new SectionSlot(State.CLEAN, stamp, chunkGeneration, Objects.requireNonNull(geometry, "geometry"));
    }

    public boolean isClean() {
        return state == State.CLEAN;
    }

    public boolean matches(long expectedStamp, long expectedChunkGeneration) {
        return isClean() && stamp == expectedStamp && chunkGeneration == expectedChunkGeneration;
    }
}
