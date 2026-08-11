package dev.openantiesp.core.visibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.geometry.Aabb;
import dev.openantiesp.core.geometry.BlockShape;
import dev.openantiesp.core.geometry.OcclusionWorldSnapshot;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.geometry.ShapeTable;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import org.junit.jupiter.api.Test;

class HierarchicalDdaTest {
    private static final long STAMP = 4L;
    private static final long GENERATION = 9L;

    @Test
    void protectedAirIsAVisibleDisclosureTargetInACompleteEmptyWorld() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        OcclusionWorldSnapshot world = world(section(0, 0, 0, air));

        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(0.5, 1.62, 0.5, 10, 1, 0, 16)
        );

        assertEquals(VisibilityResult.PROVEN_VISIBLE, proof.result());
        assertTrue(proof.permitsDisclosure());
        assertEquals(1, proof.readSet().size());
        assertTrue(proof.readSet().isCurrent(world));
    }

    @Test
    void opaqueTargetIsHandledAsTargetBeforeItsOwnOccluder() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry.Builder builder = SectionGeometry.builder(table).fillAir();
        builder.setFullCube(BlockIndex.of(2, 0, 0));
        OcclusionWorldSnapshot world = world(section(0, 0, 0, builder.build()));

        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.5, 0.5, 2, 0, 0, 1)
        );
        assertEquals(VisibilityResult.PROVEN_VISIBLE, proof.result());
    }

    @Test
    void failedFiniteRaysRemainUnknownInsteadOfClaimingBlocked() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry.Builder builder = SectionGeometry.builder(table).fillAir();
        builder.setFullCube(BlockIndex.of(5, 1, 0));
        OcclusionWorldSnapshot world = world(section(0, 0, 0, builder.build()));

        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(0.5, 1.5, 0.5, 10, 1, 0, 1)
        );

        assertEquals(VisibilityResult.UNKNOWN, proof.result());
        assertEquals(VisibilityProof.UnknownReason.NO_CLEAR_SAMPLE, proof.unknownReason());
        assertFalse(proof.permitsDisclosure());
    }

    @Test
    void exactComplexShapeAllowsRayAboveSlabButBlocksRayThroughIt() {
        ShapeTable.Builder shapeBuilder = ShapeTable.builder();
        int slabId = shapeBuilder.intern(BlockShape.of(new Aabb(0, 0, 0, 1, 0.5, 1)));
        ShapeTable table = shapeBuilder.build();
        SectionGeometry.Builder section = SectionGeometry.builder(table).fillAir();
        section.set(BlockIndex.of(2, 0, 0), slabId, slabId);
        OcclusionWorldSnapshot world = world(section(0, 0, 0, section.build()));

        VisibilityProof above = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.75, 0.5, 4, 0, 0, 1)
        );
        VisibilityProof through = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.25, 0.5, 4, 0, 0, 1)
        );

        assertEquals(VisibilityResult.PROVEN_VISIBLE, above.result());
        assertEquals(VisibilityResult.UNKNOWN, through.result());
    }

    @Test
    void missingOrDirtyIntermediateSectionFailsClosed() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        long start = CoordinatePacker.sectionKey(0, 0, 0);
        long middle = CoordinatePacker.sectionKey(1, 0, 0);
        long target = CoordinatePacker.sectionKey(2, 0, 0);

        OcclusionWorldSnapshot missingWorld = OcclusionWorldSnapshot.builder(2)
            .put(start, SectionSlot.clean(STAMP, GENERATION, air))
            .put(target, SectionSlot.clean(STAMP, GENERATION, air))
            .build();
        VisibilityProof missing = new HierarchicalDda().evaluate(
            missingWorld,
            query(0.5, 0.5, 0.5, 33, 0, 0, 1)
        );
        assertEquals(VisibilityResult.UNKNOWN, missing.result());
        assertEquals(VisibilityProof.UnknownReason.MISSING_OR_DIRTY_GEOMETRY, missing.unknownReason());

        OcclusionWorldSnapshot dirtyWorld = OcclusionWorldSnapshot.builder(3)
            .put(start, SectionSlot.clean(STAMP, GENERATION, air))
            .put(middle, SectionSlot.dirty(STAMP + 1, GENERATION))
            .put(target, SectionSlot.clean(STAMP, GENERATION, air))
            .build();
        VisibilityProof dirty = new HierarchicalDda().evaluate(
            dirtyWorld,
            query(0.5, 0.5, 0.5, 33, 0, 0, 1)
        );
        assertEquals(VisibilityResult.UNKNOWN, dirty.result());
        assertEquals(VisibilityProof.UnknownReason.MISSING_OR_DIRTY_GEOMETRY, dirty.unknownReason());
    }

    @Test
    void emptySectionAndCellHierarchySkipsWithoutDroppingDependencies() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        OcclusionWorldSnapshot world = world(
            section(0, 0, 0, air),
            section(1, 0, 0, air),
            section(2, 0, 0, air)
        );

        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.5, 0.5, 40, 0, 0, 1)
        );

        assertEquals(VisibilityResult.PROVEN_VISIBLE, proof.result());
        assertEquals(3, proof.readSet().size());
        assertTrue(proof.voxelsTraversed() < 20, "empty hierarchy should avoid per-block traversal");
    }

    @Test
    void conservativeSupercoverMakesSideBlockerWinAtTargetTie() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry.Builder blockedBuilder = SectionGeometry.builder(table).fillAir();
        blockedBuilder.setFullCube(BlockIndex.of(1, 0, 0));
        OcclusionWorldSnapshot blockedWorld = world(section(0, 0, 0, blockedBuilder.build()));

        VisibilityQuery diagonal = query(0.5, 0.5, 0.5, 1, 1, 0, 1);
        VisibilityProof blocked = new HierarchicalDda().evaluate(blockedWorld, diagonal);
        assertEquals(VisibilityResult.UNKNOWN, blocked.result());

        OcclusionWorldSnapshot openWorld = world(section(0, 0, 0, air(table)));
        VisibilityProof open = new HierarchicalDda().evaluate(openWorld, diagonal);
        assertEquals(VisibilityResult.PROVEN_VISIBLE, open.result());
    }

    @Test
    void negativeDirectionStartingOnIntegerBoundaryTraversesCorrectVoxel() {
        ShapeTable table = ShapeTable.basic();
        OcclusionWorldSnapshot world = world(section(0, 0, 0, air(table)));
        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(2.0, 0.5, 0.5, 0, 0, 0, 1)
        );
        assertEquals(VisibilityResult.PROVEN_VISIBLE, proof.result());
    }

    @Test
    void negativeSectionsAndSectionBorderTraversalRemainVisible() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        OcclusionWorldSnapshot world = world(
            section(-1, -1, -1, air),
            section(-2, -1, -1, air)
        );
        VisibilityProof proof = new HierarchicalDda().evaluate(
            world,
            query(-0.5, -0.5, -0.5, -20, -1, -1, 1)
        );
        assertEquals(VisibilityResult.PROVEN_VISIBLE, proof.result());
        assertEquals(2, proof.readSet().size());
    }

    @Test
    void emptyDisclosureTargetAndDistanceLimitFailClosed() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry unknown = SectionGeometry.builder(table).build();
        OcclusionWorldSnapshot unknownWorld = world(section(0, 0, 0, unknown));
        VisibilityProof emptyTarget = new HierarchicalDda().evaluate(
            unknownWorld,
            query(0.5, 0.5, 0.5, 2, 0, 0, 1)
        );
        assertEquals(VisibilityProof.UnknownReason.EMPTY_DISCLOSURE_TARGET, emptyTarget.unknownReason());

        SectionGeometry air = air(table);
        OcclusionWorldSnapshot distanceWorld = world(
            section(0, 0, 0, air),
            section(1, 0, 0, air)
        );
        VisibilityQuery shortRange = new VisibilityQuery(0.5, 0.5, 0.5, 20, 0, 0, 5.0, 1);
        VisibilityProof outOfRange = new HierarchicalDda().evaluate(distanceWorld, shortRange);
        assertEquals(VisibilityProof.UnknownReason.OUT_OF_RANGE, outOfRange.unknownReason());

        VisibilityQuery invalidEye = new VisibilityQuery(
            Double.MAX_VALUE, 0.5, 0.5, 1, 0, 0, 256.0, 1
        );
        VisibilityProof invalidEyeProof = new HierarchicalDda().evaluate(
            world(section(0, 0, 0, air)), invalidEye
        );
        assertEquals(VisibilityProof.UnknownReason.OUT_OF_RANGE, invalidEyeProof.unknownReason());
    }

    @Test
    void workLimitCannotBecomeDisclosure() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        OcclusionWorldSnapshot world = world(
            section(0, 0, 0, air),
            section(1, 0, 0, air),
            section(2, 0, 0, air)
        );
        VisibilityProof proof = new HierarchicalDda(1).evaluate(
            world,
            query(0.5, 0.5, 0.5, 40, 0, 0, 1)
        );
        assertEquals(VisibilityResult.UNKNOWN, proof.result());
        assertEquals(VisibilityProof.UnknownReason.WORK_LIMIT_REACHED, proof.unknownReason());
    }

    @Test
    void grantIsBlockExactAndInvalidatesOnEveryFreshnessDimension() {
        ShapeTable table = ShapeTable.basic();
        SectionGeometry air = air(table);
        long sectionKey = CoordinatePacker.sectionKey(0, 0, 0);
        OcclusionWorldSnapshot world = world(section(0, 0, 0, air));
        VisibilityProof first = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.5, 0.5, 5, 0, 0, 1)
        );
        VisibilityProof second = new HierarchicalDda().evaluate(
            world,
            query(0.5, 0.5, 0.5, 6, 0, 0, 1)
        );
        int cell = CellIndex.fromBlockIndex(BlockIndex.of(5, 0, 0));
        CellDisclosureGrant grant = CellDisclosureGrant.builder(sectionKey, cell, 10, 20, 30, 99)
            .add(first)
            .add(second)
            .build();

        assertTrue(grant.permits(BlockIndex.of(5, 0, 0)));
        assertTrue(grant.permits(BlockIndex.of(6, 0, 0)));
        assertFalse(grant.permits(BlockIndex.of(7, 0, 0)));
        assertEquals(99, grant.chunkGeneration());
        assertTrue(grant.isCurrent(10, 20, 30, world));
        assertFalse(grant.isCurrent(10, 21, 30, world));

        OcclusionWorldSnapshot changed = OcclusionWorldSnapshot.builder(1)
            .put(sectionKey, SectionSlot.clean(STAMP + 1, GENERATION, air))
            .build();
        assertFalse(grant.isCurrent(10, 20, 30, changed));

        OcclusionWorldSnapshot reloaded = OcclusionWorldSnapshot.builder(1)
            .put(sectionKey, SectionSlot.clean(STAMP, GENERATION + 1, air))
            .build();
        assertFalse(grant.isCurrent(10, 20, 30, reloaded));
        assertThrows(
            IllegalArgumentException.class,
            () -> CellDisclosureGrant.builder(sectionKey, cell, 1, 1, 1, 1)
                .add(new HierarchicalDda().evaluate(world, query(0.5, 0.5, 0.5, 15, 15, 15, 1)))
        );
    }

    private static VisibilityQuery query(
        double eyeX,
        double eyeY,
        double eyeZ,
        int targetX,
        int targetY,
        int targetZ,
        int samples
    ) {
        return new VisibilityQuery(eyeX, eyeY, eyeZ, targetX, targetY, targetZ, 256.0, samples);
    }

    private static SectionGeometry air(ShapeTable table) {
        return SectionGeometry.builder(table).fillAir().build();
    }

    private static SectionEntry section(int sectionX, int sectionY, int sectionZ, SectionGeometry geometry) {
        return new SectionEntry(
            CoordinatePacker.sectionKey(sectionX, sectionY, sectionZ),
            SectionSlot.clean(STAMP, GENERATION, geometry)
        );
    }

    private static OcclusionWorldSnapshot world(SectionEntry... entries) {
        OcclusionWorldSnapshot.Builder builder = OcclusionWorldSnapshot.builder(entries.length);
        for (SectionEntry entry : entries) {
            builder.put(entry.key, entry.slot);
        }
        return builder.build();
    }

    private record SectionEntry(long key, SectionSlot slot) {
    }
}
