package dev.openantiesp.paper.packet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.protocol.world.chunk.LightData;
import dev.openantiesp.paper.config.ProtectionSettings;
import java.util.BitSet;
import org.junit.jupiter.api.Test;

final class CanonicalLightMaskerTest {
    @Test
    void zerosProtectedDependencyHaloWithoutMutatingUpstream() {
        BitSet data = new BitSet();
        data.set(0, 26);
        byte[][] arrays = new byte[26][];
        for (int index = 0; index < arrays.length; index++) {
            arrays[index] = new byte[2048];
            arrays[index][0] = (byte) index;
        }
        LightData upstream = new LightData(
                true, data, data, new BitSet(), new BitSet(),
                26, 26, arrays, arrays);
        ProtectionSettings protection = new ProtectionSettings(
                "world", -64, 16, "DEEPSLATE", "STONE", 4, 32, false);

        LightData masked = CanonicalLightMasker.mask(upstream, protection, -64, 320);

        // Light index 0 is section -5; protected+halo sections -4..1 map to indices 1..6.
        for (int index = 1; index <= 6; index++) {
            assertFalse(masked.getBlockLightMask().get(index));
            assertTrue(masked.getEmptyBlockLightMask().get(index));
        }
        assertEquals(20, masked.getBlockLightArray().length);
        byte[] originalSecondSection = new byte[2048];
        originalSecondSection[0] = 1;
        assertArrayEquals(originalSecondSection, upstream.getBlockLightArray()[1]);
        assertEquals(26, upstream.getBlockLightMask().cardinality());
    }
}
