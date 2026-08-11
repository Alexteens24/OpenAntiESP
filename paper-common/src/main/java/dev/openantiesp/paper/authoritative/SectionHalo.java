package dev.openantiesp.paper.authoritative;

import dev.openantiesp.core.spatial.CoordinatePacker;
import java.util.Objects;
import java.util.function.LongConsumer;

/** Plans which 18-cubed section snapshots depend on a changed block or section. */
final class SectionHalo {
    private SectionHalo() {
    }

    /** Emits the owning section plus only the neighboring snapshots whose one-block halo contains it. */
    static void forChangedBlock(
            int blockX,
            int blockY,
            int blockZ,
            int minimumSectionY,
            int maximumSectionYExclusive,
            LongConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        int sectionX = CoordinatePacker.sectionCoordinate(blockX);
        int sectionY = CoordinatePacker.sectionCoordinate(blockY);
        int sectionZ = CoordinatePacker.sectionCoordinate(blockZ);
        int localX = CoordinatePacker.localCoordinate(blockX);
        int localY = CoordinatePacker.localCoordinate(blockY);
        int localZ = CoordinatePacker.localCoordinate(blockZ);

        int minimumXOffset = localX == 0 ? -1 : 0;
        int maximumXOffset = localX == 15 ? 1 : 0;
        int minimumYOffset = localY == 0 ? -1 : 0;
        int maximumYOffset = localY == 15 ? 1 : 0;
        int minimumZOffset = localZ == 0 ? -1 : 0;
        int maximumZOffset = localZ == 15 ? 1 : 0;

        for (int yOffset = minimumYOffset; yOffset <= maximumYOffset; yOffset++) {
            int dependentSectionY = sectionY + yOffset;
            if (dependentSectionY < minimumSectionY || dependentSectionY >= maximumSectionYExclusive) {
                continue;
            }
            for (int zOffset = minimumZOffset; zOffset <= maximumZOffset; zOffset++) {
                for (int xOffset = minimumXOffset; xOffset <= maximumXOffset; xOffset++) {
                    consumer.accept(CoordinatePacker.sectionKey(
                            sectionX + xOffset, dependentSectionY, sectionZ + zOffset));
                }
            }
        }
    }

    /** Emits every snapshot that can depend on an arbitrary mutation inside the section. */
    static void forChangedSection(
            int chunkX,
            int sectionY,
            int chunkZ,
            int minimumSectionY,
            int maximumSectionYExclusive,
            LongConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        for (int yOffset = -1; yOffset <= 1; yOffset++) {
            int dependentSectionY = sectionY + yOffset;
            if (dependentSectionY < minimumSectionY || dependentSectionY >= maximumSectionYExclusive) {
                continue;
            }
            for (int zOffset = -1; zOffset <= 1; zOffset++) {
                for (int xOffset = -1; xOffset <= 1; xOffset++) {
                    consumer.accept(CoordinatePacker.sectionKey(
                            chunkX + xOffset, dependentSectionY, chunkZ + zOffset));
                }
            }
        }
    }
}
