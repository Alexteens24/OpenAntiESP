package dev.openantiesp.core.viewer;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ViewerStateTest {
    @Test
    void movementRevokesProofButRetainsDeliveredStateForRepair() {
        ViewerState viewer = new ViewerState(UUID.randomUUID(), "world", 1_000_000);
        ViewerChunkState chunk = viewer.loadChunk(44L, 3L, -4, 5);
        ViewerSectionState section = chunk.section(-4);
        section.desired().install(new TestGrant(1, 1, 1, 3, -4, 0, 1L));
        section.delivered().commitReveal(0, 1L);

        viewer.eyeMoved();

        assertEquals(2, viewer.epochs().eyeEpoch());
        assertNotNull(section.desired().grant(0));
        assertNotEquals(viewer.epochs().eyeEpoch(), section.desired().grant(0).eyeEpoch());
        assertEquals(1L, section.delivered().disclosedMask(0));
    }

    @Test
    void teleportRetainsRepairStateWhileWorldChangeDropsWorldState() {
        ViewerState viewer = new ViewerState(UUID.randomUUID(), "world", 1_000_000);
        ViewerChunkState chunk = viewer.loadChunk(44L, 3L, -4, 5);
        chunk.section(-4).delivered().commitReveal(0, 1L);

        viewer.teleported();
        assertEquals("world", viewer.worldKey());
        assertEquals(1, viewer.loadedChunkCount());
        assertEquals(1L, chunk.section(-4).delivered().disclosedMask(0));
        assertEquals(2, viewer.epochs().viewerEpoch());

        viewer.worldChanged("world_nether");
        assertEquals("world_nether", viewer.worldKey());
        assertEquals(0, viewer.loadedChunkCount());

        viewer.disconnect();
        assertFalse(viewer.epochs().active());
        assertThrows(IllegalStateException.class, viewer::eyeMoved);
    }

    private record TestGrant(
            long viewerEpoch,
            long eyeEpoch,
            long protectionConfigEpoch,
            long chunkGeneration,
            int sectionY,
            int cellIndex,
            long visibleBlocks
    ) implements DisclosureGrant {
    }
}
