package dev.openantiesp.paper.visibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.geometry.OcclusionWorldSnapshot;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.geometry.ShapeTable;
import dev.openantiesp.core.scheduler.WorkLimits;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.ViewerChunkState;
import dev.openantiesp.core.viewer.ViewerState;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.viewer.ViewerSession;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

final class VisibilityCoordinatorTest {
    private static final String WORLD_KEY = "minecraft:overworld";
    private static final long CLIENT_CHUNK_GENERATION = 41L;
    private static final long GEOMETRY_CHUNK_GENERATION = 9L;
    private static final long CHUNK_KEY = CoordinatePacker.chunkKey(0, 0);

    @Test
    void provenVisibleCellCreatesExactGrantAndAcknowledgedTransition() throws Exception {
        Harness harness = harness(cleanAirWorld(1L));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            assertEquals(64, coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye
            ));

            driveUntil(coordinator, harness.tick, () -> !harness.transitions.isEmpty());

            VisibilityTransition transition = harness.transitions.getFirst();
            assertTrue(transition.desiredMask() != 0L);
            assertNotNull(transition.grant());
            assertEquals(transition.desiredMask(), transition.grant().visibleBlocks());
            assertEquals(CLIENT_CHUNK_GENERATION, transition.grant().chunkGeneration());
            assertEquals(transition.desiredMask(), harness.chunk
                    .section(transition.sectionY())
                    .delivered()
                    .disclosedMask(transition.cellIndex()));
            assertTrue(coordinator.stats().visibleProofs() > 0L);
        }
    }

    @Test
    void unknownGeometryNeverCreatesGrantOrReveal() throws Exception {
        Harness harness = harness(OcclusionWorldSnapshot.empty());
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);

            driveUntil(coordinator, harness.tick, () -> coordinator.stats().unknownProofs() >= 64L);
            coordinator.tick(harness.tick.incrementAndGet());

            assertTrue(harness.transitions.isEmpty());
            assertEquals(0L, harness.chunk.section(0).desired().desiredMask(0));
            assertEquals(0L, harness.chunk.section(0).delivered().disclosedMask(0));
        }
    }

    @Test
    void staleEyeResultIsDiscardedBeforeApply() throws Exception {
        Harness harness = harness(cleanAirWorld(1L));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);
            coordinator.tick(harness.tick.incrementAndGet());
            await(() -> coordinator.stats().completedResults() > 0);

            harness.session.state().eyeMoved();
            coordinator.viewerMoved(harness.viewerId, new ViewerEye(WORLD_KEY, 0.6, 0.5, 0.5));
            coordinator.tick(harness.tick.incrementAndGet());

            assertTrue(coordinator.stats().staleResults() > 0L);
            assertTrue(harness.transitions.isEmpty());
        }
    }

    @Test
    void subCellMovementRevocationRequestsImmediateRehide() throws Exception {
        Harness harness = harness(cleanAirWorld(1L));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);
            driveUntil(coordinator, harness.tick, () -> !harness.transitions.isEmpty());
            harness.transitions.clear();

            harness.session.state().eyeMoved();
            // Both origins are inside the same 4x4x4 broad-cache cell. Exact
            // disclosure still has to be revoked because the new eye may have
            // moved behind a wall.
            coordinator.viewerMoved(harness.viewerId, new ViewerEye(WORLD_KEY, 0.6, 0.5, 0.5));
            coordinator.tick(harness.tick.incrementAndGet());

            assertFalse(harness.transitions.isEmpty());
            VisibilityTransition hide = harness.transitions.getFirst();
            assertEquals(0L, hide.desiredMask());
            assertTrue(hide.hideMask() != 0L);
            assertFalse(hide.requiresNativeValidation());
            assertEquals(0L, harness.chunk.section(hide.sectionY())
                    .delivered().disclosedMask(hide.cellIndex()));
        }
    }

    @Test
    void changedGeometryReadSetRevokesDeliveredGrant() throws Exception {
        Harness harness = harness(cleanAirWorld(1L));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);
            driveUntil(coordinator, harness.tick, () -> !harness.transitions.isEmpty());
            harness.transitions.clear();

            long sectionKey = CoordinatePacker.sectionKey(0, 0, 0);
            harness.geometry.set(OcclusionWorldSnapshot.builder(1)
                    .put(sectionKey, SectionSlot.dirty(2L, GEOMETRY_CHUNK_GENERATION))
                    .build());
            coordinator.geometryDirty(sectionKey);
            coordinator.tick(harness.tick.incrementAndGet());

            assertFalse(harness.transitions.isEmpty());
            assertEquals(0L, harness.transitions.getFirst().desiredMask());
        }
    }

    @Test
    void admissionAndWorkerWorkAreHardBounded() {
        Harness harness = harness(cleanAirWorld(1L), settings(4));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            int admittedDuringPriorityReplacement = coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye
            );
            assertTrue(admittedDuringPriorityReplacement >= 4);
            assertEquals(4, coordinator.stats().pendingJobs());
            assertTrue(coordinator.stats().rejectedJobs() >= 60L);

            coordinator.tick(harness.tick.incrementAndGet());
            assertTrue(coordinator.stats().currentTickWork().candidateCells() <= 1);
            assertTrue(coordinator.stats().currentTickWork().rayStarts() <= 64);
            assertTrue(coordinator.stats().currentTickWork().traversedVoxels() <= 32_768);
        }
    }

    @Test
    void queueSaturationRetriesEveryCellWithoutAnotherExternalTrigger() throws Exception {
        Harness harness = harness(cleanAirWorld(1L), settings(4));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);

            driveUntil(coordinator, harness.tick,
                    () -> coordinator.stats().visibleProofs() >= 64L * 64L);

            assertTrue(coordinator.stats().acceptedJobs() >= 64L);
            assertTrue(coordinator.stats().rejectedJobs() > 0L);
            for (int cellIndex = 0; cellIndex < 64; cellIndex++) {
                assertEquals(-1L, harness.chunk.section(0)
                        .delivered().disclosedMask(cellIndex));
            }
        }
    }

    @Test
    void preciseInteractionRequestsAreAsynchronousAndRateLimited() {
        Harness harness = harness(cleanAirWorld(1L), new VisibilityCoordinatorSettings(
                1,
                256,
                2,
                8,
                1,
                8,
                64.0,
                1,
                512,
                new WorkLimits(64, 32_768, 1, 64, 1, 1_000_000L)
        ));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);

            int accepted = 0;
            for (int index = 0; index < 32; index++) {
                int x = index & 15;
                int z = index >>> 4;
                if (coordinator.requestPreciseBlock(harness.viewerId, harness.eye, x, 0, z)) {
                    accepted++;
                }
            }

            assertEquals(32, accepted);
            assertFalse(coordinator.requestPreciseBlock(harness.viewerId, harness.eye, 0, 1, 0));
            assertTrue(harness.transitions.isEmpty(), "interaction path must not disclose synchronously");
            assertTrue(coordinator.stats().pendingJobs() <= 256);
        }
    }

    @Test
    void preciseRequestProducesOnlyItsProvenBlockBitWithClientGeneration() throws Exception {
        ShapeTable shapes = ShapeTable.basic();
        SectionGeometry air = SectionGeometry.builder(shapes).fillAir().build();
        SectionLookup geometry = OcclusionWorldSnapshot.builder(2)
                .put(CoordinatePacker.sectionKey(-1, 0, 0),
                        SectionSlot.clean(1L, GEOMETRY_CHUNK_GENERATION, air))
                .put(CoordinatePacker.sectionKey(0, 0, 0),
                        SectionSlot.clean(1L, GEOMETRY_CHUNK_GENERATION, air))
                .build();
        ViewerEye outsideChunkEye = new ViewerEye(WORLD_KEY, -4.5, 0.5, 0.5);
        Harness harness = harness(geometry, settings(1), outsideChunkEye);
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, outsideChunkEye
            );
            assertTrue(coordinator.requestPreciseBlock(
                    harness.viewerId, outsideChunkEye, 0, 0, 0
            ));
            assertTrue(harness.transitions.isEmpty());

            driveUntil(coordinator, harness.tick, () -> !harness.transitions.isEmpty());

            VisibilityTransition transition = harness.transitions.getFirst();
            assertEquals(1L, transition.desiredMask());
            assertEquals(1L, transition.grant().visibleBlocks());
            assertEquals(CLIENT_CHUNK_GENERATION, transition.grant().chunkGeneration());
        }
    }

    @Test
    void interactionProofDisplacesSaturatedNearPlayerCellWork() throws Exception {
        Harness harness = harness(cleanAirWorld(1L), settings(1));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);

            assertTrue(coordinator.requestPreciseBlock(
                    harness.viewerId, harness.eye, 15, 15, 15));
            driveUntil(coordinator, harness.tick, () -> !harness.transitions.isEmpty());

            VisibilityTransition first = harness.transitions.getFirst();
            int expectedCell = dev.openantiesp.core.spatial.CellIndex.fromBlockIndex(
                    dev.openantiesp.core.spatial.BlockIndex.fromWorld(15, 15, 15));
            assertEquals(expectedCell, first.cellIndex());
            assertEquals(1, Long.bitCount(first.desiredMask()));
        }
    }

    @Test
    void lifecycleRejectsUseBeforeStartAndDropsStateOnStop() {
        Harness harness = harness(cleanAirWorld(1L));
        VisibilityCoordinator coordinator = harness.coordinator;
        assertThrows(IllegalStateException.class, () -> coordinator.tick(1L));
        coordinator.start();
        coordinator.stop();
        assertFalse(coordinator.stats().running());
        assertEquals(0, coordinator.stats().pendingJobs());
        assertThrows(IllegalStateException.class, () -> coordinator.chunkPresented(
                harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye
        ));
    }

    @Test
    void cleanPublicationRetriesAJobThatWasStillInFlight() throws Exception {
        CountDownLatch workerEntered = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        SectionLookup initiallyMissing = ignored -> {
            workerEntered.countDown();
            try {
                if (!releaseWorker.await(5, TimeUnit.SECONDS)) {
                    return SectionSlot.ABSENT;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return SectionSlot.ABSENT;
        };
        Harness harness = harness(initiallyMissing, settings(1));
        try (VisibilityCoordinator coordinator = harness.coordinator) {
            coordinator.start();
            coordinator.chunkPresented(
                    harness.viewerId, 0, 0, CLIENT_CHUNK_GENERATION, harness.eye);
            coordinator.tick(harness.tick.incrementAndGet());
            assertTrue(workerEntered.await(5, TimeUnit.SECONDS));

            harness.geometry.set(cleanAirWorld(2L));
            coordinator.geometryAvailable(WORLD_KEY, CoordinatePacker.sectionKey(0, 0, 0));
            releaseWorker.countDown();

            driveUntil(coordinator, harness.tick, () -> harness.transitions.stream()
                    .anyMatch(transition -> transition.cellIndex() == 0));
            assertTrue(harness.transitions.stream()
                    .anyMatch(transition -> transition.cellIndex() == 0
                            && transition.desiredMask() != 0L));
        } finally {
            releaseWorker.countDown();
        }
    }

    private static Harness harness(SectionLookup initialGeometry) {
        return harness(initialGeometry, settings(64));
    }

    private static Harness harness(SectionLookup initialGeometry, VisibilityCoordinatorSettings settings) {
        return harness(initialGeometry, settings, new ViewerEye(WORLD_KEY, 0.5, 0.5, 0.5));
    }

    private static Harness harness(
            SectionLookup initialGeometry,
            VisibilityCoordinatorSettings settings,
            ViewerEye eye
    ) {
        UUID viewerId = UUID.randomUUID();
        ProtectionSettings protection = new ProtectionSettings(
                "world", 0, 16, "DEEPSLATE", "STONE", 4, 16, false
        );
        ViewerState state = new ViewerState(viewerId, WORLD_KEY, 16L * 1024L * 1024L);
        ViewerChunkState chunk = state.loadChunk(CHUNK_KEY, CLIENT_CHUNK_GENERATION, 0, 1);
        ViewerSession session = new ViewerSession(state, protection, -64, 320);
        AtomicReference<SectionLookup> geometry = new AtomicReference<>(initialGeometry);
        List<VisibilityTransition> transitions = new ArrayList<>();
        AtomicReference<VisibilityCoordinator> self = new AtomicReference<>();
        VisibilityCoordinator coordinator = new VisibilityCoordinator(
                candidate -> candidate.equals(viewerId) ? Optional.of(session) : Optional.empty(),
                geometry::get,
                transition -> {
                    transitions.add(transition);
                    assertTrue(self.get().acknowledgeDelivered(transition, transition.desiredMask()));
                },
                settings
        );
        self.set(coordinator);
        return new Harness(
                viewerId,
                session,
                chunk,
                geometry,
                transitions,
                coordinator,
                eye,
                new java.util.concurrent.atomic.AtomicLong()
        );
    }

    private static VisibilityCoordinatorSettings settings(int pendingCapacity) {
        return new VisibilityCoordinatorSettings(
                1,
                pendingCapacity,
                2,
                8,
                1,
                8,
                64.0,
                1,
                512,
                new WorkLimits(64, 32_768, 1, 64, 64, 1_000_000L)
        );
    }

    private static SectionLookup cleanAirWorld(long stamp) {
        ShapeTable shapes = ShapeTable.basic();
        SectionGeometry air = SectionGeometry.builder(shapes).fillAir().build();
        long sectionKey = CoordinatePacker.sectionKey(0, 0, 0);
        return OcclusionWorldSnapshot.builder(1)
                .put(sectionKey, SectionSlot.clean(stamp, GEOMETRY_CHUNK_GENERATION, air))
                .build();
    }

    private static void driveUntil(
            VisibilityCoordinator coordinator,
            java.util.concurrent.atomic.AtomicLong tick,
            BooleanSupplier condition
    ) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            coordinator.tick(tick.incrementAndGet());
            Thread.sleep(5L);
        }
        assertTrue(condition.getAsBoolean(), "condition was not reached before timeout");
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(5L);
        }
        assertTrue(condition.getAsBoolean(), "condition was not reached before timeout");
    }

    private record Harness(
            UUID viewerId,
            ViewerSession session,
            ViewerChunkState chunk,
            AtomicReference<SectionLookup> geometry,
            List<VisibilityTransition> transitions,
            VisibilityCoordinator coordinator,
            ViewerEye eye,
            java.util.concurrent.atomic.AtomicLong tick
    ) {
    }
}
