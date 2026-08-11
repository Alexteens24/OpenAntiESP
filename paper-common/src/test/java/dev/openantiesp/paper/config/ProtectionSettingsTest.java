package dev.openantiesp.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProtectionSettingsTest {
    @Test
    void defaultRangeIsFiveAlignedSections() {
        ProtectionSettings settings = defaults(-64, 16);
        assertEquals(-4, settings.firstProtectedSectionY());
        assertEquals(5, settings.protectedSectionCount());
        assertTrue(settings.protectsY(-64));
        assertTrue(settings.protectsY(15));
        assertFalse(settings.protectsY(16));
    }

    @Test
    void lightRangeIncludesPropagationHalo() {
        ProtectionSettings settings = defaults(-64, 16);
        assertEquals(-64, settings.lightMinY(-64));
        assertEquals(31, settings.lightMaxYExclusive(320));
    }

    @Test
    void rejectsUnalignedBounds() {
        assertThrows(IllegalArgumentException.class, () -> defaults(-64, 20));
    }

    private static ProtectionSettings defaults(int minY, int maxY) {
        return new ProtectionSettings(
                "world", minY, maxY, "DEEPSLATE", "STONE",
                4, 32, false);
    }
}
