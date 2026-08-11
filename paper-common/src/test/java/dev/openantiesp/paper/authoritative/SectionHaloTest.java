package dev.openantiesp.paper.authoritative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.spatial.CoordinatePacker;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SectionHaloTest {
    @Test
    void interiorBlockOnlyInvalidatesItsOwningSection() {
        Set<Long> keys = new HashSet<>();
        SectionHalo.forChangedBlock(-31, -38, 20, -4, 20, keys::add);

        assertEquals(Set.of(CoordinatePacker.sectionKey(-2, -3, 1)), keys);
    }

    @Test
    void cornerBlockInvalidatesEightHaloDependantsAcrossNegativeCoordinates() {
        Set<Long> keys = new HashSet<>();
        SectionHalo.forChangedBlock(-32, -48, -16, -4, 20, keys::add);

        assertEquals(8, keys.size());
        for (int sectionY : new int[] {-4, -3}) {
            for (int sectionZ : new int[] {-2, -1}) {
                for (int sectionX : new int[] {-3, -2}) {
                    assertTrue(keys.contains(CoordinatePacker.sectionKey(sectionX, sectionY, sectionZ)));
                }
            }
        }
    }

    @Test
    void sectionSignalInvalidatesTwentySevenSectionsAwayFromWorldBoundary() {
        Set<Long> keys = new HashSet<>();
        SectionHalo.forChangedSection(10, 3, -8, -4, 20, keys::add);

        assertEquals(27, keys.size());
        assertTrue(keys.contains(CoordinatePacker.sectionKey(9, 2, -9)));
        assertTrue(keys.contains(CoordinatePacker.sectionKey(10, 3, -8)));
        assertTrue(keys.contains(CoordinatePacker.sectionKey(11, 4, -7)));
    }

    @Test
    void sectionHaloIsClippedToWorldHeight() {
        Set<Long> keys = new HashSet<>();
        SectionHalo.forChangedSection(0, -4, 0, -4, 20, keys::add);

        assertEquals(18, keys.size());
        assertTrue(keys.stream().allMatch(key -> CoordinatePacker.sectionY(key) >= -4));
    }
}
