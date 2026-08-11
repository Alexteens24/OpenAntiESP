package dev.openantiesp.paper.transition;

import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.presentation.UpstreamSectionPresentation;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.ViewerChunkState;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import dev.openantiesp.core.viewer.ViewerSectionState;
import dev.openantiesp.core.visibility.CellDisclosureGrant;
import dev.openantiesp.paper.nativebridge.DisclosureValidationRequest;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import dev.openantiesp.paper.viewer.ViewerRegistry;
import dev.openantiesp.paper.viewer.ViewerSession;
import dev.openantiesp.paper.visibility.VisibilityCoordinator;
import dev.openantiesp.paper.visibility.VisibilityTransition;
import dev.openantiesp.paper.visibility.VisibilityTransitionSink;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Applies proof-backed dynamic reveal/hide transitions at the final packet boundary.
 *
 * <p>Real block IDs come only from the viewer's {@code UpstreamPresentationStore}. PacketEvents
 * block-entity type/NBT comes only from the separate deep-copied map in {@link ViewerSession}; that
 * map is the PacketEvents-native block-entity component of the same per-viewer upstream
 * presentation. No block or block-entity data is read from Bukkit/NMS. NMS is consulted solely by
 * {@link NativeAdapter#validateGrant} to compare immutable source IDs with the live target state.</p>
 *
 * <p>Block changes are sent before optional block-entity packets. Hides use the deterministic fake
 * IDs retained by the block baseline. V1 keeps protected light canonical-zero, so transitions never
 * emit light repair packets.</p>
 */
public final class PacketTransitionGateway implements VisibilityTransitionSink {
    private final Function<UUID, Optional<ViewerSession>> sessionLookup;
    private final NativeAdapter nativeAdapter;
    private final TransitionSectionLookup sectionLookups;
    private final TransitionPacketSink packetSink;
    private final Function<UUID, Player> playerLookup;
    private final TransitionThreadGuard threadGuard;
    private final TransitionFailureHandler failureHandler;
    private final AtomicReference<TransitionAcknowledger> acknowledger = new AtomicReference<>();

    public PacketTransitionGateway(
            ViewerRegistry viewers,
            NativeAdapter nativeAdapter,
            TransitionSectionLookup sectionLookups) {
        this(viewers, nativeAdapter, sectionLookups, new PacketEventsTransitionSink());
    }

    public PacketTransitionGateway(
            ViewerRegistry viewers,
            NativeAdapter nativeAdapter,
            TransitionSectionLookup sectionLookups,
            TransitionPacketSink packetSink) {
        this(
                viewers,
                nativeAdapter,
                sectionLookups,
                packetSink,
                Bukkit::getPlayer,
                (world, chunkX, chunkZ) -> Bukkit.isPrimaryThread()
                        && Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ),
                (player, reason, failure) -> PacketEventsTransitionSink.closeConnection(player));
    }

    public PacketTransitionGateway(
            ViewerRegistry viewers,
            NativeAdapter nativeAdapter,
            TransitionSectionLookup sectionLookups,
            TransitionPacketSink packetSink,
            Function<UUID, Player> playerLookup,
            TransitionThreadGuard threadGuard,
            TransitionFailureHandler failureHandler) {
        this(
                requireSessionLookup(viewers),
                nativeAdapter,
                sectionLookups,
                packetSink,
                playerLookup,
                threadGuard,
                failureHandler);
    }

    PacketTransitionGateway(
            Function<UUID, Optional<ViewerSession>> sessionLookup,
            NativeAdapter nativeAdapter,
            TransitionSectionLookup sectionLookups,
            TransitionPacketSink packetSink,
            Function<UUID, Player> playerLookup,
            TransitionThreadGuard threadGuard,
            TransitionFailureHandler failureHandler) {
        this.sessionLookup = Objects.requireNonNull(sessionLookup, "sessionLookup");
        this.nativeAdapter = Objects.requireNonNull(nativeAdapter, "nativeAdapter");
        this.sectionLookups = Objects.requireNonNull(sectionLookups, "sectionLookups");
        this.packetSink = Objects.requireNonNull(packetSink, "packetSink");
        this.playerLookup = Objects.requireNonNull(playerLookup, "playerLookup");
        this.threadGuard = Objects.requireNonNull(threadGuard, "threadGuard");
        this.failureHandler = Objects.requireNonNull(failureHandler, "failureHandler");
    }

    /** One-time wiring hook which resolves the coordinator/sink construction cycle. */
    public void bindCoordinator(VisibilityCoordinator coordinator) {
        Objects.requireNonNull(coordinator, "coordinator");
        bindAcknowledger(new TransitionAcknowledger() {
            @Override
            public <T> T linearizeCommit(java.util.function.Supplier<? extends T> operation) {
                return coordinator.linearizeTransitionCommit(operation);
            }

            @Override
            public boolean acknowledge(VisibilityTransition transition, long actualDeliveredMask) {
                return coordinator.acknowledgeDelivered(transition, actualDeliveredMask);
            }
        });
    }

    /** One-time test/integration hook equivalent to {@link #bindCoordinator}. */
    public void bindAcknowledger(TransitionAcknowledger transitionAcknowledger) {
        Objects.requireNonNull(transitionAcknowledger, "transitionAcknowledger");
        if (!acknowledger.compareAndSet(null, transitionAcknowledger)) {
            throw new IllegalStateException("transition acknowledger is already bound");
        }
    }

    @Override
    public void requestTransition(VisibilityTransition transition) {
        Objects.requireNonNull(transition, "transition");
        TransitionAcknowledger transitionAcknowledger = acknowledger.get();
        if (transitionAcknowledger == null) {
            throw new IllegalStateException("transition gateway is not bound to a coordinator");
        }

        int chunkX = CoordinatePacker.chunkX(transition.chunkKey());
        int chunkZ = CoordinatePacker.chunkZ(transition.chunkKey());
        Player player = playerLookup.apply(transition.viewerId());
        if (player == null || !player.isOnline()) {
            return;
        }
        World world = player.getWorld();
        if (!threadGuard.isOwnerThread(world, chunkX, chunkZ)) {
            throw new IllegalStateException("dynamic transition must run on the owning primary thread");
        }

        CurrentTransition current = resolveCurrent(transition, player, world);
        if (current == null) {
            return;
        }
        try {
            packetSink.requireCompatible(player);
        } catch (RuntimeException incompatible) {
            revokeDesired(current, transition);
            failureHandler.failClosed(player, "unsupported dynamic transition protocol", incompatible);
            return;
        }

        Optional<UpstreamSectionPresentation> foundPresentation = current.session().state()
                .presentationStore().get(transition.chunkKey(), transition.sectionY());
        if (foundPresentation.isEmpty()) {
            revokeDesired(current, transition);
            if (transition.deliveredMask() != 0L) {
                failureHandler.failClosed(
                        player,
                        "missing per-viewer section presentation",
                        new IllegalStateException("cannot re-mask delivered data without its fake baseline"));
            }
            return;
        }
        UpstreamSectionBaseline baseline = foundPresentation.get().blocks();
        if (transition.revealMask() != 0L && !baseline.known()) {
            revokeAndMask(current, transition, baseline, transitionAcknowledger);
            return;
        }

        TransitionBlockPlan plan = TransitionBlockPlan.compose(
                baseline,
                transition.cellIndex(),
                transition.revealMask(),
                transition.hideMask());
        if (transition.desiredMask() != 0L) {
            TransitionSectionLookup.BarrierResult validation;
            try {
                validation = sectionLookups.linearize(
                        transition.worldKey(),
                        lookup -> validateDisclosure(
                                current, transition, baseline, plan, world, lookup)
                                ? TransitionSectionLookup.BarrierResult.VALIDATED
                                : TransitionSectionLookup.BarrierResult.INVALID);
            } catch (RuntimeException validationFailure) {
                validation = TransitionSectionLookup.BarrierResult.INVALID;
            }
            if (validation != TransitionSectionLookup.BarrierResult.VALIDATED) {
                revokeAndMask(current, transition, baseline, transitionAcknowledger);
                return;
            }
        }

        try {
            packetSink.executeOnChannel(player, () -> commitOnChannel(
                    transition,
                    baseline,
                    plan,
                    player,
                    transitionAcknowledger,
                    chunkX,
                    chunkZ));
        } catch (RuntimeException schedulingFailure) {
            revokeAndMask(current, transition, baseline, transitionAcknowledger);
        }
    }

    /**
     * Final connection-ordered commit. No Bukkit or NMS state is read here: the native target check
     * already ran on the owner thread. A mutation callback ahead of this task dirties the complete
     * read-set first, while a mutation behind it observes the delivered acknowledgement after the
     * silent writes. This relies on the version-pinned dirty-before-mutation packet observer.
     */
    private void commitOnChannel(
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionBlockPlan plan,
            Player player,
            TransitionAcknowledger transitionAcknowledger,
            int chunkX,
            int chunkZ) {
        try {
            transitionAcknowledger.linearizeCommit(() -> {
                Optional<ViewerSession> foundSession = sessionLookup.apply(transition.viewerId());
                if (foundSession.isEmpty()) {
                    return TransitionSectionLookup.BarrierResult.STALE;
                }
                ViewerSession session = foundSession.get();
                // Lock order is coordinator -> ViewerState -> repository. Viewer lifecycle methods
                // synchronize on this same state object, so an epoch/chunk mutation cannot fit
                // between the final check, event-loop writes, and delivered acknowledgement.
                synchronized (session.state()) {
                    return commitViewerStateLocked(
                            transition,
                            baseline,
                            plan,
                            player,
                            session,
                            transitionAcknowledger,
                            chunkX,
                            chunkZ);
                }
            });
        } catch (RuntimeException commitFailure) {
            CurrentTransition refreshed = resolveCurrentState(transition, player);
            if (refreshed != null) {
                revokeAndMask(refreshed, transition, baseline, transitionAcknowledger);
            }
        }
    }

    private TransitionSectionLookup.BarrierResult commitViewerStateLocked(
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionBlockPlan plan,
            Player player,
            ViewerSession session,
            TransitionAcknowledger transitionAcknowledger,
            int chunkX,
            int chunkZ) {
        CurrentTransition refreshed = resolveCurrentState(transition, player, session);
        if (refreshed == null) {
            return TransitionSectionLookup.BarrierResult.STALE;
        }
        if (transition.desiredMask() == 0L) {
            return sendAndAcknowledge(
                    refreshed,
                    transition,
                    baseline,
                    plan,
                    transitionAcknowledger,
                    chunkX,
                    chunkZ);
        }

        return sectionLookups.linearize(transition.worldKey(), lookup -> {
            CurrentTransition repositoryRefreshed =
                    resolveCurrentState(transition, player, session);
            if (repositoryRefreshed == null) {
                return TransitionSectionLookup.BarrierResult.STALE;
            }
            if (!validateProofSnapshot(transition, lookup)) {
                revokeAndMask(
                        repositoryRefreshed,
                        transition,
                        baseline,
                        transitionAcknowledger);
                return TransitionSectionLookup.BarrierResult.FAILURE_HANDLED;
            }
            return sendAndAcknowledge(
                    repositoryRefreshed,
                    transition,
                    baseline,
                    plan,
                    transitionAcknowledger,
                    chunkX,
                    chunkZ);
        });
    }

    private TransitionSectionLookup.BarrierResult sendAndAcknowledge(
            CurrentTransition current,
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionBlockPlan plan,
            TransitionAcknowledger transitionAcknowledger,
            int chunkX,
            int chunkZ) {
        try {
            packetSink.sendBlockChangesSilently(current.player(), new SectionBlockDelta(
                    chunkX, transition.sectionY(), chunkZ, plan.deltas()));
            sendRevealedBlockEntities(
                    current.player(), current.session(), transition, plan, chunkX, chunkZ);
            boolean acknowledged = transitionAcknowledger.acknowledge(
                    transition, transition.desiredMask());
            if (!acknowledged && transition.revealMask() != 0L) {
                emergencyMask(
                        current,
                        transition,
                        baseline,
                        transitionAcknowledger,
                        new IllegalStateException(
                                "coordinator rejected delivered transition acknowledgement"));
                return TransitionSectionLookup.BarrierResult.FAILURE_HANDLED;
            }
            return TransitionSectionLookup.BarrierResult.ENQUEUED;
        } catch (RuntimeException sendFailure) {
            emergencyMask(current, transition, baseline, transitionAcknowledger, sendFailure);
            return TransitionSectionLookup.BarrierResult.FAILURE_HANDLED;
        }
    }

    /**
     * Revalidates the complete proof for every non-zero desired state. A partial hide can leave
     * blocks disclosed without revealing a new bit, so checking the read-set only on reveals would
     * allow stale proof state to remain delivered. Exact native reads are still needed only for the
     * blocks this packet newly reveals.
     */
    private boolean validateDisclosure(
            CurrentTransition current,
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionBlockPlan plan,
            World world,
            SectionLookup lookup) {
        CellDisclosureGrant grant = transition.grant();
        if (grant == null || grant.visibleBlocks() != transition.desiredMask()) {
            return false;
        }
        int chunkX = CoordinatePacker.chunkX(transition.chunkKey());
        int chunkZ = CoordinatePacker.chunkZ(transition.chunkKey());
        long targetSectionKey;
        try {
            targetSectionKey = CoordinatePacker.sectionKey(chunkX, transition.sectionY(), chunkZ);
        } catch (IllegalArgumentException invalidCoordinates) {
            return false;
        }
        if (grant.targetSectionKey() != targetSectionKey
                || !grant.epochsMatch(transition.epochs(), transition.chunkGeneration())) {
            return false;
        }

        if (lookup == null || !grant.readSet().isCurrent(lookup)) {
            return false;
        }

        TargetRevision target = targetRevision(grant.readSet(), targetSectionKey, lookup);
        if (target == null || !target.geometry().hasCompleteSourceSnapshot()) {
            return false;
        }
        for (int index = 0; index < plan.revealCount(); index++) {
            int blockIndex = plan.revealedBlockIndex(index);
            int expectedNativeStateId = target.geometry().sourceStateId(blockIndex);
            if (expectedNativeStateId < 0) {
                return false;
            }

            SectionSlot liveTarget = lookup.section(targetSectionKey);
            if (liveTarget == null
                    || !liveTarget.matches(target.expectedStamp(), target.expectedChunkGeneration())) {
                return false;
            }
            DisclosureValidationRequest validation = new DisclosureValidationRequest(
                    world,
                    CoordinatePacker.sectionX(targetSectionKey),
                    CoordinatePacker.sectionY(targetSectionKey),
                    CoordinatePacker.sectionZ(targetSectionKey),
                    blockIndex,
                    expectedNativeStateId,
                    target.expectedStamp(),
                    liveTarget.stamp());
            int presentationStateId = baseline.upstreamStateIdAtKnown(blockIndex);
            if (!PresentationNativeBoundary.validate(
                    presentationStateId,
                    expectedNativeStateId,
                    ignored -> nativeAdapter.validateGrant(validation).isValid())) {
                return false;
            }
        }

        if (!grant.readSet().isCurrent(lookup)) {
            return false;
        }
        CurrentTransition refreshed = resolveCurrent(transition, current.player(), world);
        return refreshed != null;
    }

    private static boolean validateProofSnapshot(
            VisibilityTransition transition,
            SectionLookup lookup) {
        CellDisclosureGrant grant = transition.grant();
        if (lookup == null
                || grant == null
                || grant.visibleBlocks() != transition.desiredMask()
                || !grant.epochsMatch(transition.epochs(), transition.chunkGeneration())) {
            return false;
        }
        int chunkX = CoordinatePacker.chunkX(transition.chunkKey());
        int chunkZ = CoordinatePacker.chunkZ(transition.chunkKey());
        long targetSectionKey;
        try {
            targetSectionKey = CoordinatePacker.sectionKey(chunkX, transition.sectionY(), chunkZ);
        } catch (IllegalArgumentException invalidCoordinates) {
            return false;
        }
        return grant.targetSectionKey() == targetSectionKey
                && grant.readSet().isCurrent(lookup);
    }

    private void sendRevealedBlockEntities(
            Player player,
            ViewerSession session,
            VisibilityTransition transition,
            TransitionBlockPlan plan,
            int chunkX,
            int chunkZ) {
        int baseX = Math.multiplyExact(chunkX, BlockIndex.SECTION_EDGE);
        int baseY = Math.multiplyExact(transition.sectionY(), BlockIndex.SECTION_EDGE);
        int baseZ = Math.multiplyExact(chunkZ, BlockIndex.SECTION_EDGE);
        for (int index = 0; index < plan.revealCount(); index++) {
            int blockIndex = plan.revealedBlockIndex(index);
            int blockX = Math.addExact(baseX, BlockIndex.x(blockIndex));
            int blockY = Math.addExact(baseY, BlockIndex.y(blockIndex));
            int blockZ = Math.addExact(baseZ, BlockIndex.z(blockIndex));
            Optional<PaperBlockEntityPresentation> blockEntity =
                    session.blockEntity(transition.chunkKey(), blockX, blockY, blockZ);
            if (blockEntity.isPresent()) {
                packetSink.sendBlockEntitySilently(player, blockEntity.get());
            }
        }
    }

    private void revokeAndMask(
            CurrentTransition current,
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionAcknowledger transitionAcknowledger) {
        revokeDesired(current, transition);
        long delivered = current.section().delivered().disclosedMask(transition.cellIndex());
        if (delivered == 0L) {
            return;
        }
        try {
            sendMask(current.player(), transition, baseline, delivered);
            acknowledgeMasked(current, transition, delivered, transitionAcknowledger);
        } catch (RuntimeException maskFailure) {
            failureHandler.failClosed(current.player(), "failed to re-mask an invalid transition", maskFailure);
        }
    }

    private void emergencyMask(
            CurrentTransition current,
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            TransitionAcknowledger transitionAcknowledger,
            RuntimeException originalFailure) {
        revokeDesired(current, transition);
        long possiblyDelivered = transition.desiredMask() | transition.deliveredMask();
        try {
            sendMask(current.player(), transition, baseline, possiblyDelivered);
            long tracked = current.section().delivered().disclosedMask(transition.cellIndex());
            if (tracked != 0L) {
                acknowledgeMasked(current, transition, tracked, transitionAcknowledger);
            }
        } catch (RuntimeException maskFailure) {
            originalFailure.addSuppressed(maskFailure);
        }
        failureHandler.failClosed(current.player(), "dynamic transition delivery failed", originalFailure);
    }

    private void sendMask(
            Player player,
            VisibilityTransition transition,
            UpstreamSectionBaseline baseline,
            long mask) {
        if (mask == 0L) {
            return;
        }
        TransitionBlockPlan maskPlan = TransitionBlockPlan.compose(
                baseline, transition.cellIndex(), 0L, mask);
        packetSink.sendBlockChangesSilently(player, new SectionBlockDelta(
                CoordinatePacker.chunkX(transition.chunkKey()),
                transition.sectionY(),
                CoordinatePacker.chunkZ(transition.chunkKey()),
                maskPlan.deltas()));
    }

    private static void acknowledgeMasked(
            CurrentTransition current,
            VisibilityTransition original,
            long trackedDelivered,
            TransitionAcknowledger transitionAcknowledger) {
        VisibilityTransition masked = new VisibilityTransition(
                original.viewerId(),
                original.worldKey(),
                original.chunkKey(),
                current.chunk().generation(),
                original.sectionY(),
                original.cellIndex(),
                0L,
                trackedDelivered,
                current.epochs(),
                null);
        transitionAcknowledger.acknowledge(masked, 0L);
    }

    private static TargetRevision targetRevision(
            GeometryReadSet readSet,
            long targetSectionKey,
            SectionLookup lookup) {
        for (int index = 0; index < readSet.size(); index++) {
            if (readSet.sectionKey(index) != targetSectionKey) {
                continue;
            }
            long expectedStamp = readSet.stamp(index);
            long expectedGeneration = readSet.chunkGeneration(index);
            SectionSlot slot = lookup.section(targetSectionKey);
            if (slot == null || !slot.matches(expectedStamp, expectedGeneration)) {
                return null;
            }
            SectionGeometry geometry = slot.geometry();
            return new TargetRevision(expectedStamp, expectedGeneration, geometry);
        }
        return null;
    }

    private CurrentTransition resolveCurrent(
            VisibilityTransition transition,
            Player player,
            World world) {
        if (!player.getUniqueId().equals(transition.viewerId())
                || !world.getKey().asString().equals(transition.worldKey())) {
            return null;
        }
        return resolveCurrentState(transition, player);
    }

    /** Connection-thread-safe state check; deliberately performs no Bukkit/NMS access. */
    private CurrentTransition resolveCurrentState(
            VisibilityTransition transition,
            Player player) {
        Optional<ViewerSession> foundSession = sessionLookup.apply(transition.viewerId());
        if (foundSession.isEmpty()) {
            return null;
        }
        return resolveCurrentState(transition, player, foundSession.get());
    }

    /** Caller may hold {@code session.state()} to make this complete check indivisible. */
    private static CurrentTransition resolveCurrentState(
            VisibilityTransition transition,
            Player player,
            ViewerSession session) {
        ViewerEpochSnapshot epochs = session.state().epochs();
        if (!epochs.active()
                || !epochs.equals(transition.epochs())
                || !session.state().worldKey().equals(transition.worldKey())) {
            return null;
        }
        Optional<ViewerChunkState> foundChunk = session.state().chunk(transition.chunkKey());
        if (foundChunk.isEmpty() || foundChunk.get().generation() != transition.chunkGeneration()) {
            return null;
        }
        ViewerSectionState section;
        try {
            section = foundChunk.get().section(transition.sectionY());
        } catch (IndexOutOfBoundsException outsideProtection) {
            return null;
        }
        if (section.delivered().disclosedMask(transition.cellIndex()) != transition.deliveredMask()) {
            return null;
        }
        DisclosureGrant currentGrant = section.desired().grant(transition.cellIndex());
        if (transition.desiredMask() == 0L) {
            if (currentGrant != null) {
                return null;
            }
        } else if (!(currentGrant instanceof CellDisclosureGrant cellGrant)
                || !cellGrant.equals(transition.grant())) {
            return null;
        }
        return new CurrentTransition(player, session, foundChunk.get(), section, epochs);
    }

    private static void revokeDesired(CurrentTransition current, VisibilityTransition transition) {
        DisclosureGrant desired = current.section().desired().grant(transition.cellIndex());
        if (transition.grant() != null && transition.grant().equals(desired)) {
            current.section().desired().revokeCell(transition.cellIndex());
        }
    }

    private static Function<UUID, Optional<ViewerSession>> requireSessionLookup(ViewerRegistry viewers) {
        return Objects.requireNonNull(viewers, "viewers")::session;
    }

    private record CurrentTransition(
            Player player,
            ViewerSession session,
            ViewerChunkState chunk,
            ViewerSectionState section,
            ViewerEpochSnapshot epochs) {
    }

    private record TargetRevision(
            long expectedStamp,
            long expectedChunkGeneration,
            SectionGeometry geometry) {
    }
}
