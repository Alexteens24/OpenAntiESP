package dev.openantiesp.core.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import org.junit.jupiter.api.Test;

class GeometryModelTest {
    @Test
    void aabbIntersectionHandlesAxisAlignedRaysAndOriginsInside() {
        Aabb lowerSlab = new Aabb(0.0, 0.0, 0.0, 1.0, 0.5, 1.0);
        assertEquals(
            0.25,
            lowerSlab.firstIntersection(0.5, -1.0, 0.5, 0.0, 4.0, 0.0, 0, 0, 0, 0.0, 1.0),
            1.0e-12
        );
        assertEquals(
            0.0,
            lowerSlab.firstIntersection(0.5, 0.25, 0.5, 0.0, 1.0, 0.0, 0, 0, 0, 0.0, 1.0),
            1.0e-12
        );
        assertEquals(
            Double.POSITIVE_INFINITY,
            lowerSlab.firstIntersection(1.5, -1.0, 0.5, 0.0, 4.0, 0.0, 0, 0, 0, 0.0, 1.0)
        );
    }

    @Test
    void shapeTableInternsEqualShapesAndBecomesImmutable() {
        ShapeTable.Builder builder = ShapeTable.builder();
        BlockShape slabA = BlockShape.of(new Aabb(0, 0, 0, 1, 0.5, 1));
        BlockShape slabB = BlockShape.of(new Aabb(0, 0, 0, 1, 0.5, 1));
        int first = builder.intern(slabA);
        int second = builder.intern(slabB);
        assertEquals(first, second);
        ShapeTable table = builder.build();
        assertEquals(BlockShape.EMPTY, table.shape(ShapeTable.EMPTY_ID));
        assertEquals(BlockShape.FULL_CUBE, table.shape(ShapeTable.FULL_CUBE_ID));
        assertEquals(slabA, table.shape(first));
        assertThrows(IllegalStateException.class, () -> builder.intern(BlockShape.FULL_CUBE));
    }

    @Test
    void unsetGeometryIsFailClosedWhileAirHasAFullDisclosureTarget() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry.Builder builder = SectionGeometry.builder(table);
        int airIndex = BlockIndex.of(1, 2, 3);
        builder.setAir(airIndex);
        SectionGeometry geometry = builder.build();

        int unsetIndex = BlockIndex.of(0, 0, 0);
        assertTrue(geometry.isFullCubeOccluder(unsetIndex));
        assertTrue(geometry.disclosureTargetShape(unsetIndex).isEmpty());
        assertTrue(geometry.isEmptyOccluder(airIndex));
        assertTrue(geometry.disclosureTargetShape(airIndex).isFullCube());
        assertEquals(SectionGeometry.Classification.MIXED, geometry.classification());
    }

    @Test
    void sectionAndCellClassificationsMatchPrimitiveMasks() {
        ShapeTable.Builder tableBuilder = ShapeTable.builder();
        int slabId = tableBuilder.intern(BlockShape.of(new Aabb(0, 0, 0, 1, 0.5, 1)));
        ShapeTable table = tableBuilder.build();

        SectionGeometry empty = SectionGeometry.builder(table).fillAir().build();
        assertEquals(SectionGeometry.Classification.EMPTY_OCCLUDER, empty.classification());
        assertEquals(-1L, empty.emptyOccluderCells());

        SectionGeometry full = SectionGeometry.builder(table).fillFullCube().build();
        assertEquals(SectionGeometry.Classification.FULL_OCCLUDER, full.classification());
        assertEquals(-1L, full.fullOccluderCells());

        SectionGeometry.Builder mixedBuilder = SectionGeometry.builder(table).fillAir();
        int slab = BlockIndex.of(0, 0, 0);
        mixedBuilder.set(slab, slabId, slabId);
        SectionGeometry mixed = mixedBuilder.build();
        int cell = CellIndex.fromBlockIndex(slab);
        assertEquals(SectionGeometry.CellClassification.MIXED, mixed.cellClassification(cell));
        assertEquals(1L, mixed.complexOccluderMask(cell));
        assertEquals(0L, mixed.fullCubeOccluderMask(cell));
    }

    @Test
    void sourceStateHaloIsDefensivelyCopiedAndTracksCompleteness() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry.Builder builder = SectionGeometry.builder(table).fillAir();
        for (int y = -1; y <= 16; y++) {
            for (int z = -1; z <= 16; z++) {
                for (int x = -1; x <= 16; x++) {
                    builder.setHaloSourceStateId(x, y, z, SectionGeometry.haloIndex(x, y, z));
                }
            }
        }
        SectionGeometry geometry = builder.build();
        assertTrue(geometry.hasCompleteSourceSnapshot());
        assertEquals(SectionGeometry.haloIndex(-1, 16, 7), geometry.sourceStateId(-1, 16, 7));
        int[] copy = geometry.copySourceStateIdsWithHalo();
        copy[0] = 123456;
        assertNotEquals(copy[0], geometry.sourceStateId(-1, -1, -1));

        SectionGeometry incomplete = SectionGeometry.builder(table).fillAir().build();
        assertFalse(incomplete.hasCompleteSourceSnapshot());
    }

    @Test
    void readSetRejectsDirtyChangedAndReloadedSlots() {
        SectionGeometry geometry = SectionGeometry.builder(ShapeTable.basic()).fillAir().build();
        long key = CoordinatePacker.sectionKey(-2, -4, 3);
        GeometryReadSet.Builder readSetBuilder = GeometryReadSet.builder();
        readSetBuilder.add(key, SectionSlot.clean(7, 11, geometry));
        GeometryReadSet readSet = readSetBuilder.build();

        assertTrue(readSet.isCurrent(ignored -> SectionSlot.clean(7, 11, geometry)));
        assertFalse(readSet.isCurrent(ignored -> SectionSlot.dirty(8, 11)));
        assertFalse(readSet.isCurrent(ignored -> SectionSlot.clean(8, 11, geometry)));
        assertFalse(readSet.isCurrent(ignored -> SectionSlot.clean(7, 12, geometry)));
    }

    @Test
    void primitiveWorldSnapshotSupportsZeroKeysCollisionsAndReplacement() {
        SectionGeometry geometry = SectionGeometry.builder(ShapeTable.basic()).fillAir().build();
        OcclusionWorldSnapshot.Builder builder = OcclusionWorldSnapshot.builder(1);
        for (int index = 0; index < 200; index++) {
            builder.put(index * 32L, SectionSlot.clean(index, 1, geometry));
        }
        builder.put(0L, SectionSlot.clean(999, 2, geometry));
        OcclusionWorldSnapshot snapshot = builder.build();
        assertEquals(200, snapshot.size());
        assertEquals(999, snapshot.section(0L).stamp());
        for (int index = 1; index < 200; index++) {
            assertEquals(index, snapshot.section(index * 32L).stamp());
        }
        assertEquals(SectionSlot.ABSENT, snapshot.section(-12345L));
    }
}
