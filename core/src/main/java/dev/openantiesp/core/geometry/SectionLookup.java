package dev.openantiesp.core.geometry;

/** Read-only primitive lookup used by visibility workers and freshness validation. */
@FunctionalInterface
public interface SectionLookup {
    /** Must return a non-null slot; absent sections should return {@link SectionSlot#ABSENT}. */
    SectionSlot section(long sectionKey);
}
