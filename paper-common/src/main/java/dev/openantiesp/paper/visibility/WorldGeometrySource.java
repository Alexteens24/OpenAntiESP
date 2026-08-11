package dev.openantiesp.paper.visibility;

import dev.openantiesp.core.geometry.SectionLookup;

/** Supplies an immutable authoritative geometry view for one configured world. */
@FunctionalInterface
public interface WorldGeometrySource {
    SectionLookup snapshot(String worldKey);
}
