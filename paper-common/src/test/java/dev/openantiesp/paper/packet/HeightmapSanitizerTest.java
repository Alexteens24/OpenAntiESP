package dev.openantiesp.paper.packet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.retrooper.packetevents.protocol.world.chunk.HeightmapType;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class HeightmapSanitizerTest {
    @Test
    void clampsOnlyValuesBelowExclusiveProtectionMaximum() {
        int bits = 9;
        long[] packed = new long[(256 + (64 / bits) - 1) / (64 / bits)];
        for (int index = 0; index < 256; index++) {
            HeightmapSanitizer.write(packed, bits, index, index % 2 == 0 ? 40 : 120);
        }

        long[] result = HeightmapSanitizer.clamp(
                Map.of(HeightmapType.WORLD_SURFACE, packed), -64, 320, 16)
                .get(HeightmapType.WORLD_SURFACE);

        for (int index = 0; index < 256; index++) {
            assertEquals(index % 2 == 0 ? 80 : 120, HeightmapSanitizer.read(result, bits, index));
        }
    }
}
