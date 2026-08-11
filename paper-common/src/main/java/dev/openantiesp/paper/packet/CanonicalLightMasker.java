package dev.openantiesp.paper.packet;

import com.github.retrooper.packetevents.protocol.world.chunk.LightData;
import dev.openantiesp.paper.config.ProtectionSettings;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Produces canonical-zero block and sky light in every section intersecting the
 * configured dependency halo. It never mutates PacketEvents-owned arrays.
 */
public final class CanonicalLightMasker {
    private CanonicalLightMasker() {
    }

    public static LightData mask(
            LightData upstream,
            ProtectionSettings protection,
            int worldMinY,
            int worldMaxY
    ) {
        if (upstream == null) {
            throw new IllegalArgumentException("chunk/update packet is missing light data");
        }
        int worldMinSection = Math.floorDiv(worldMinY, 16);
        int worldSectionCount = Math.subtractExact(worldMaxY, worldMinY) / 16;
        int lightSectionCount = Math.addExact(worldSectionCount, 2);

        int firstZeroSection = Math.floorDiv(protection.lightMinY(worldMinY), 16);
        int lastZeroSection = Math.floorDiv(protection.lightMaxYExclusive(worldMaxY) - 1, 16);
        int firstZeroIndex = firstZeroSection - worldMinSection + 1;
        int lastZeroIndex = lastZeroSection - worldMinSection + 1;

        Channel block = maskChannel(
                upstream.getBlockLightMask(), upstream.getEmptyBlockLightMask(),
                upstream.getBlockLightArray(), lightSectionCount, firstZeroIndex, lastZeroIndex);
        Channel sky = maskChannel(
                upstream.getSkyLightMask(), upstream.getEmptySkyLightMask(),
                upstream.getSkyLightArray(), lightSectionCount, firstZeroIndex, lastZeroIndex);

        return new LightData(
                upstream.isTrustEdges(),
                sky.dataMask(),
                block.dataMask(),
                sky.emptyMask(),
                block.emptyMask(),
                sky.arrays().length,
                block.arrays().length,
                sky.arrays(),
                block.arrays());
    }

    private static Channel maskChannel(
            BitSet upstreamDataMask,
            BitSet upstreamEmptyMask,
            byte[][] upstreamArrays,
            int sectionCount,
            int firstZeroIndex,
            int lastZeroIndex
    ) {
        BitSet dataMask = cloneMask(upstreamDataMask);
        BitSet emptyMask = cloneMask(upstreamEmptyMask);
        byte[][] arrays = upstreamArrays == null ? new byte[0][] : upstreamArrays;
        if (dataMask.nextSetBit(sectionCount) >= 0 || emptyMask.nextSetBit(sectionCount) >= 0) {
            throw new IllegalArgumentException("light mask contains an out-of-world section");
        }
        if (dataMask.cardinality() != arrays.length) {
            throw new IllegalArgumentException("light array count does not match its data mask");
        }

        List<byte[]> kept = new ArrayList<>(arrays.length);
        int arrayIndex = 0;
        for (int sectionIndex = dataMask.nextSetBit(0);
             sectionIndex >= 0;
             sectionIndex = dataMask.nextSetBit(sectionIndex + 1)) {
            byte[] array = arrays[arrayIndex++];
            if (array == null || array.length != 2048) {
                throw new IllegalArgumentException("light nibble array must contain exactly 2048 bytes");
            }
            if (sectionIndex < firstZeroIndex || sectionIndex > lastZeroIndex) {
                kept.add(array.clone());
            }
        }
        dataMask.clear(firstZeroIndex, lastZeroIndex + 1);
        emptyMask.set(firstZeroIndex, lastZeroIndex + 1);
        emptyMask.andNot(dataMask);
        return new Channel(dataMask, emptyMask, kept.toArray(byte[][]::new));
    }

    private static BitSet cloneMask(BitSet mask) {
        return mask == null ? new BitSet() : (BitSet) mask.clone();
    }

    private record Channel(BitSet dataMask, BitSet emptyMask, byte[][] arrays) {
    }
}
