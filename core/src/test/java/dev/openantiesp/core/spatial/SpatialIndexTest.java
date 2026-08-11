package dev.openantiesp.core.spatial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Random;
import org.junit.jupiter.api.Test;

class SpatialIndexTest {
    @Test
    void blockAndCellIndicesRoundTripEveryLocalCoordinate() {
        boolean[] blockIndices = new boolean[BlockIndex.BLOCK_COUNT];
        boolean[] cellBits = new boolean[BlockIndex.BLOCK_COUNT];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int blockIndex = BlockIndex.of(x, y, z);
                    assertEquals(x, BlockIndex.x(blockIndex));
                    assertEquals(y, BlockIndex.y(blockIndex));
                    assertEquals(z, BlockIndex.z(blockIndex));
                    blockIndices[blockIndex] = true;

                    int cellIndex = CellIndex.fromBlockIndex(blockIndex);
                    int cellBit = CellIndex.blockBit(blockIndex);
                    assertEquals(blockIndex, CellIndex.blockIndex(cellIndex, cellBit));
                    cellBits[cellIndex * 64 + cellBit] = true;
                }
            }
        }
        for (boolean seen : blockIndices) {
            assertEquals(true, seen);
        }
        for (boolean seen : cellBits) {
            assertEquals(true, seen);
        }
    }

    @Test
    void negativeWorldCoordinatesUseFloorSectionsAndPositiveLocals() {
        assertEquals(-1, CoordinatePacker.sectionCoordinate(-1));
        assertEquals(15, CoordinatePacker.localCoordinate(-1));
        assertEquals(-1, CoordinatePacker.sectionCoordinate(-16));
        assertEquals(0, CoordinatePacker.localCoordinate(-16));
        assertEquals(-2, CoordinatePacker.sectionCoordinate(-17));
        assertEquals(15, CoordinatePacker.localCoordinate(-17));
        assertEquals(BlockIndex.of(15, 15, 15), BlockIndex.fromWorld(-1, -1, -1));
    }

    @Test
    void chunkAndSectionPackingRoundTripsSignedCoordinates() {
        int[] values = {Integer.MIN_VALUE, -1_875_000, -1, 0, 1, 1_875_000, Integer.MAX_VALUE};
        for (int x : values) {
            for (int z : values) {
                long chunkKey = CoordinatePacker.chunkKey(x, z);
                assertEquals(x, CoordinatePacker.chunkX(chunkKey));
                assertEquals(z, CoordinatePacker.chunkZ(chunkKey));
            }
        }

        Random random = new Random(0x5eedL);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            int sectionX = random.nextInt(-2_097_152, 2_097_152);
            int sectionY = random.nextInt(-524_288, 524_288);
            int sectionZ = random.nextInt(-2_097_152, 2_097_152);
            long key = CoordinatePacker.sectionKey(sectionX, sectionY, sectionZ);
            assertEquals(sectionX, CoordinatePacker.sectionX(key));
            assertEquals(sectionY, CoordinatePacker.sectionY(key));
            assertEquals(sectionZ, CoordinatePacker.sectionZ(key));
        }
    }

    @Test
    void sectionPackingRejectsOutOfRangeCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> CoordinatePacker.sectionKey(2_097_152, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CoordinatePacker.sectionKey(0, -524_289, 0));
    }
}
