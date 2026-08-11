package dev.openantiesp.paper.authoritative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.geometry.ShapeTable;
import dev.openantiesp.core.spatial.CoordinatePacker;
import org.junit.jupiter.api.Test;

class AuthoritativeGeometryRepositoryTest {
    @Test
    void dirtyStatePrecedesPublicationAndRejectsStaleCapture() {
        AuthoritativeGeometryRepository repository = new AuthoritativeGeometryRepository();
        long key = CoordinatePacker.sectionKey(-3, -2, 7);
        long generation = repository.bumpChunkGeneration(-3, 7);
        long firstStamp = repository.markDirty(key);
        long epochAfterDirty = repository.geometryEpoch();

        assertEquals(SectionSlot.State.DIRTY, repository.section(key).state());
        assertTrue(repository.publishClean(key, firstStamp, generation, completeGeometry()));
        SectionSlot firstClean = repository.section(key);
        assertTrue(firstClean.isClean());
        assertNotNull(firstClean.geometry());
        assertTrue(repository.geometryEpoch() > epochAfterDirty);

        GeometryReadSet.Builder readSetBuilder = GeometryReadSet.builder();
        assertTrue(readSetBuilder.add(key, firstClean));
        GeometryReadSet proofDependency = readSetBuilder.build();
        assertTrue(proofDependency.isCurrent(repository));

        long secondStamp = repository.markDirty(key);
        assertTrue(secondStamp > firstStamp);
        assertFalse(proofDependency.isCurrent(repository));
        assertFalse(repository.publishClean(key, firstStamp, generation, completeGeometry()));
        assertEquals(SectionSlot.State.DIRTY, repository.section(key).state());
    }

    @Test
    void chunkGenerationMakesOldGeometryUnreadableAndUnloadMarksEverySectionMissing() {
        AuthoritativeGeometryRepository repository = new AuthoritativeGeometryRepository();
        long key = CoordinatePacker.sectionKey(2, 0, -4);
        long generation = repository.bumpChunkGeneration(2, -4);
        long stamp = repository.markDirty(key);
        assertTrue(repository.publishClean(key, stamp, generation, completeGeometry()));

        long nextGeneration = repository.bumpChunkGeneration(2, -4);
        assertEquals(generation + 1L, nextGeneration);
        assertEquals(SectionSlot.State.MISSING, repository.section(key).state());

        long unloadGeneration = repository.invalidateChunk(2, -4, -4, 20);
        assertTrue(unloadGeneration > nextGeneration);
        for (int sectionY = -4; sectionY < 20; sectionY++) {
            SectionSlot slot = repository.section(CoordinatePacker.sectionKey(2, sectionY, -4));
            assertEquals(SectionSlot.State.MISSING, slot.state());
            assertEquals(unloadGeneration, slot.chunkGeneration());
        }
    }

    @Test
    void clearInvalidatesEveryExistingReadSet() {
        AuthoritativeGeometryRepository repository = new AuthoritativeGeometryRepository();
        long key = CoordinatePacker.sectionKey(0, 0, 0);
        long generation = repository.bumpChunkGeneration(0, 0);
        long stamp = repository.markDirty(key);
        assertTrue(repository.publishClean(key, stamp, generation, completeGeometry()));
        SectionSlot clean = repository.section(key);
        GeometryReadSet.Builder builder = GeometryReadSet.builder();
        assertTrue(builder.add(key, clean));
        GeometryReadSet dependency = builder.build();

        long epoch = repository.geometryEpoch();
        repository.clear();

        assertTrue(repository.geometryEpoch() > epoch);
        assertFalse(dependency.isCurrent(repository));
        assertEquals(0, repository.sectionCount());
    }

    @Test
    void repeatedDirtySignalsShareOneRevisionUntilPublication() {
        AuthoritativeGeometryRepository repository = new AuthoritativeGeometryRepository();
        long key = CoordinatePacker.sectionKey(4, -2, -7);
        repository.bumpChunkGeneration(4, -7);

        AuthoritativeGeometryRepository.DirtyMark first = repository.markDirtyIfNeeded(key);
        long epoch = repository.geometryEpoch();
        AuthoritativeGeometryRepository.DirtyMark duplicate = repository.markDirtyIfNeeded(key);

        assertTrue(first.changed());
        assertFalse(duplicate.changed());
        assertEquals(first.stamp(), duplicate.stamp());
        assertEquals(epoch, repository.geometryEpoch());
    }

    private static SectionGeometry completeGeometry() {
        SectionGeometry.Builder builder = SectionGeometry.builder(ShapeTable.basic()).fillFullCube();
        for (int y = -1; y <= 16; y++) {
            for (int z = -1; z <= 16; z++) {
                for (int x = -1; x <= 16; x++) {
                    builder.setHaloSourceStateId(x, y, z, 1);
                }
            }
        }
        return builder.build();
    }
}
