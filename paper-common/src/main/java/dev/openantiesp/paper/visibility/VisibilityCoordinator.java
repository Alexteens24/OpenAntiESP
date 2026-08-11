package dev.openantiesp.paper.visibility;

import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.scheduler.BoundedWorkQueue;
import dev.openantiesp.core.scheduler.InteractionTokenBucket;
import dev.openantiesp.core.scheduler.QueueOfferResult;
import dev.openantiesp.core.scheduler.QueuedWork;
import dev.openantiesp.core.scheduler.WorkBudget;
import dev.openantiesp.core.scheduler.WorkCost;
import dev.openantiesp.core.scheduler.WorkPriority;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.ViewerChunkState;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import dev.openantiesp.core.viewer.ViewerSectionState;
import dev.openantiesp.core.visibility.CellDisclosureGrant;
import dev.openantiesp.core.visibility.HierarchicalDda;
import dev.openantiesp.core.visibility.VisibilityProof;
import dev.openantiesp.core.visibility.VisibilityQuery;
import dev.openantiesp.paper.viewer.ViewerRegistry;
import dev.openantiesp.paper.viewer.ViewerSession;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Bridges immutable authoritative geometry to per-viewer positive disclosure grants.
 *
 * <p>Public event methods only enqueue bounded primitive-coordinate jobs. Expensive
 * DDA runs on a bounded daemon pool. {@link #tick(long)} applies completed work and
 * calls the transition sink on the owning server thread. UNKNOWN and every stale,
 * rejected, failed, or missing result leave the client masked.</p>
 */
public final class VisibilityCoordinator implements AutoCloseable {
    private final Function<UUID, Optional<ViewerSession>> sessionLookup;
    private final WorldGeometrySource geometrySource;
    private final VisibilityTransitionSink transitionSink;
    private final VisibilityCoordinatorSettings settings;
    private final HierarchicalDda raycaster;
    private final WorkBudget workBudget;
    private final BoundedWorkQueue<CellJob> pending;
    private final ArrayBlockingQueue<CellResult> completed;
    private final ConcurrentHashMap<JobKey, Boolean> scheduled = new ConcurrentHashMap<>();
    private final Map<UUID, ViewerContext> viewerContexts = new HashMap<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final LongAdder acceptedJobs = new LongAdder();
    private final LongAdder rejectedJobs = new LongAdder();
    private final LongAdder visibleProofs = new LongAdder();
    private final LongAdder unknownProofs = new LongAdder();
    private final LongAdder raysCast = new LongAdder();
    private final LongAdder rayVoxelsTraversed = new LongAdder();
    private final LongAdder staleResults = new LongAdder();
    private final LongAdder droppedResults = new LongAdder();
    private final LongAdder transitionRequests = new LongAdder();
    private final LongAdder transitionSinkFailures = new LongAdder();

    private ThreadPoolExecutor workers;
    private volatile boolean running;
    private volatile long lifecycleGeneration;
    private int retryViewerCursor;

    public VisibilityCoordinator(
            ViewerRegistry viewerRegistry,
            Supplier<? extends SectionLookup> geometrySource,
            VisibilityTransitionSink transitionSink,
            VisibilityCoordinatorSettings settings
    ) {
        this(viewerRegistry::session, ignored -> geometrySource.get(), transitionSink, settings);
    }

    public VisibilityCoordinator(
            ViewerRegistry viewerRegistry,
            WorldGeometrySource geometrySource,
            VisibilityTransitionSink transitionSink,
            VisibilityCoordinatorSettings settings
    ) {
        this(viewerRegistry::session, geometrySource, transitionSink, settings);
    }

    VisibilityCoordinator(
            Function<UUID, Optional<ViewerSession>> sessionLookup,
            Supplier<? extends SectionLookup> geometrySource,
            VisibilityTransitionSink transitionSink,
            VisibilityCoordinatorSettings settings
    ) {
        this(sessionLookup, ignored -> geometrySource.get(), transitionSink, settings);
    }

    VisibilityCoordinator(
            Function<UUID, Optional<ViewerSession>> sessionLookup,
            WorldGeometrySource geometrySource,
            VisibilityTransitionSink transitionSink,
            VisibilityCoordinatorSettings settings
    ) {
        this.sessionLookup = Objects.requireNonNull(sessionLookup, "sessionLookup");
        this.geometrySource = Objects.requireNonNull(geometrySource, "geometrySource");
        this.transitionSink = Objects.requireNonNull(transitionSink, "transitionSink");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.raycaster = new HierarchicalDda(settings.maximumVoxelOperationsPerRay());
        this.workBudget = new WorkBudget(settings.workLimits());
        this.pending = new BoundedWorkQueue<>(settings.pendingCapacity());
        this.completed = new ArrayBlockingQueue<>(settings.completedCapacity());
    }

    public synchronized void start() {
        if (running) {
            throw new IllegalStateException("visibility coordinator is already running");
        }
        AtomicInteger threadNumber = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable,
                    "openantiesp-visibility-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        workers = new ThreadPoolExecutor(
                settings.workerThreads(),
                settings.workerThreads(),
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(settings.workerQueueCapacity()),
                factory,
                new ThreadPoolExecutor.AbortPolicy()
        );
        lifecycleGeneration = Math.incrementExact(lifecycleGeneration);
        running = true;
    }

    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        lifecycleGeneration = Math.incrementExact(lifecycleGeneration);
        pending.clear();
        completed.clear();
        scheduled.clear();
        viewerContexts.clear();
        ThreadPoolExecutor executor = workers;
        workers = null;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /**
     * Registers an already-loaded viewer chunk and enqueues all protected cells.
     * The packet layer must call {@link dev.openantiesp.core.viewer.ViewerState#loadChunk}
     * first so presentation capture is not accidentally erased here.
     */
    public synchronized int chunkPresented(
            UUID viewerId,
            int chunkX,
            int chunkZ,
            long chunkGeneration,
            ViewerEye eye
    ) {
        requireRunning();
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(eye, "eye");
        Optional<ViewerSession> found = sessionLookup.apply(viewerId);
        if (found.isEmpty()) {
            return 0;
        }
        ViewerSession session = found.get();
        if (!session.state().worldKey().equals(eye.worldKey())) {
            return 0;
        }
        long chunkKey = CoordinatePacker.chunkKey(chunkX, chunkZ);
        Optional<ViewerChunkState> chunk = session.state().chunk(chunkKey);
        if (chunk.isEmpty() || chunk.get().generation() != chunkGeneration) {
            return 0;
        }

        ViewerContext context = viewerContexts.computeIfAbsent(viewerId, ignored -> new ViewerContext());
        dropChunkTransitions(context, chunkKey);
        if (context.eye != null && !context.eye.worldKey().equals(eye.worldKey())) {
            purgePending(job -> job.viewerId.equals(viewerId));
            context.chunks.clear();
            clearTransitionTracking(context);
            context.geometryRequestEpoch = Math.incrementExact(context.geometryRequestEpoch);
        } else {
            purgePending(job -> job.viewerId.equals(viewerId) && job.chunkKey == chunkKey);
        }
        context.eye = eye;
        context.chunks.put(chunkKey, chunkGeneration);
        return enqueueChunk(session, context, chunkKey, chunkGeneration, WorkPriority.NEW_CHUNK);
    }

    /** Called after ViewerRegistry has advanced the eye/viewer epoch. */
    public synchronized int viewerMoved(UUID viewerId, ViewerEye eye) {
        requireRunning();
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(eye, "eye");
        Optional<ViewerSession> found = sessionLookup.apply(viewerId);
        ViewerContext context = viewerContexts.get(viewerId);
        if (found.isEmpty() || context == null || !found.get().state().worldKey().equals(eye.worldKey())) {
            return 0;
        }
        purgePending(job -> job.viewerId.equals(viewerId));
        context.proofRetryCells.clear();
        context.proofRetryPriorities.clear();
        markDisclosedTransitionsDirty(context, true);
        if (context.eye != null && !context.eye.worldKey().equals(eye.worldKey())) {
            context.chunks.clear();
            clearTransitionTracking(context);
        }
        context.eye = eye;
        return scheduleAllProofRetries(found.get(), context, WorkPriority.DISTANT);
    }

    public synchronized int viewerMoved(UUID viewerId, double eyeX, double eyeY, double eyeZ) {
        Optional<ViewerSession> found = sessionLookup.apply(Objects.requireNonNull(viewerId, "viewerId"));
        if (found.isEmpty()) {
            return 0;
        }
        return viewerMoved(viewerId, new ViewerEye(found.get().state().worldKey(), eyeX, eyeY, eyeZ));
    }

    /**
     * Queues one denied interaction target at near-player priority. This method
     * never raycasts or discloses synchronously on the inbound packet path.
     */
    public synchronized boolean requestPreciseBlock(
            UUID viewerId,
            ViewerEye eye,
            int blockX,
            int blockY,
            int blockZ
    ) {
        requireRunning();
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(eye, "eye");
        Optional<ViewerSession> found = sessionLookup.apply(viewerId);
        ViewerContext context = viewerContexts.get(viewerId);
        if (found.isEmpty() || context == null) {
            return false;
        }
        ViewerSession session = found.get();
        ViewerEpochSnapshot epochs = session.state().epochs();
        if (!epochs.active()
                || !session.state().worldKey().equals(eye.worldKey())
                || !session.protection().protectsY(blockY)
                || !context.interactionTokens.tryConsume(1)) {
            return false;
        }
        long chunkKey = CoordinatePacker.chunkKey(
                CoordinatePacker.sectionCoordinate(blockX),
                CoordinatePacker.sectionCoordinate(blockZ)
        );
        Optional<ViewerChunkState> foundChunk = session.state().chunk(chunkKey);
        if (foundChunk.isEmpty()
                || !Objects.equals(context.chunks.get(chunkKey), foundChunk.get().generation())) {
            return false;
        }
        context.eye = eye;
        int blockIndex = BlockIndex.fromWorld(blockX, blockY, blockZ);
        int cellIndex = CellIndex.fromBlockIndex(blockIndex);
        long sectionKey = CoordinatePacker.sectionKeyForBlock(blockX, blockY, blockZ);
        double distanceSquared = distanceSquared(eye, sectionKey, cellIndex);
        long candidateMask = 1L << CellIndex.blockBit(blockIndex);
        return enqueue(new CellJob(
                viewerId,
                session.state().worldKey(),
                chunkKey,
                foundChunk.get().generation(),
                sectionKey,
                cellIndex,
                candidateMask,
                eye,
                epochs,
                lifecycleGeneration,
                context.geometryRequestEpoch,
                WorkPriority.INTERACTION,
                distanceSquared
        ));
    }

    /**
     * Conservatively rechecks every tracked target: a changed section may have
     * opened or closed a ray to a target in any other section.
     */
    public synchronized int geometryDirty(long sectionKey) {
        return geometryDirtyForWorld(null, sectionKey);
    }

    public synchronized int geometryDirty(String worldKey, long sectionKey) {
        Objects.requireNonNull(worldKey, "worldKey");
        if (worldKey.isBlank()) {
            throw new IllegalArgumentException("worldKey must not be blank");
        }
        return geometryDirtyForWorld(worldKey, sectionKey);
    }

    /**
     * Retries previously masked work after a CLEAN snapshot is published.
     * Publication cannot make an existing proof unsafe, so unlike invalidation
     * this path neither purges jobs nor advances their request epoch.
     */
    public synchronized int geometryAvailable(String worldKey, long sectionKey) {
        requireRunning();
        Objects.requireNonNull(worldKey, "worldKey");
        if (worldKey.isBlank()) {
            throw new IllegalArgumentException("worldKey must not be blank");
        }
        CoordinatePacker.sectionX(sectionKey);
        CoordinatePacker.sectionY(sectionKey);
        CoordinatePacker.sectionZ(sectionKey);
        int accepted = 0;
        for (Map.Entry<UUID, ViewerContext> entry : viewerContexts.entrySet()) {
            Optional<ViewerSession> session = sessionLookup.apply(entry.getKey());
            if (session.isPresent() && session.get().state().worldKey().equals(worldKey)) {
                accepted += scheduleAllProofRetries(
                        session.get(), entry.getValue(), WorkPriority.RECENT_MUTATION);
            }
        }
        return accepted;
    }

    private int geometryDirtyForWorld(String worldKey, long sectionKey) {
        requireRunning();
        // Decode now so an invalid/unpackable key cannot silently poison queue ordering.
        CoordinatePacker.sectionX(sectionKey);
        CoordinatePacker.sectionY(sectionKey);
        CoordinatePacker.sectionZ(sectionKey);
        purgePending(job -> worldKey == null || job.worldKey.equals(worldKey));
        int accepted = 0;
        for (Map.Entry<UUID, ViewerContext> entry : viewerContexts.entrySet()) {
            Optional<ViewerSession> session = sessionLookup.apply(entry.getKey());
            if (session.isPresent()
                    && (worldKey == null || session.get().state().worldKey().equals(worldKey))) {
                ViewerContext context = entry.getValue();
                context.proofRetryCells.clear();
                context.proofRetryPriorities.clear();
                context.geometryRequestEpoch = Math.incrementExact(context.geometryRequestEpoch);
                markDisclosedTransitionsDirty(context, true);
                accepted += scheduleAllProofRetries(
                        session.get(), context, WorkPriority.RECENT_MUTATION);
            }
        }
        return accepted;
    }

    public synchronized void chunkForgotten(UUID viewerId, long chunkKey) {
        purgePending(job -> job.viewerId.equals(viewerId) && job.chunkKey == chunkKey);
        ViewerContext context = viewerContexts.get(viewerId);
        if (context != null) {
            context.chunks.remove(chunkKey);
            dropChunkTransitions(context, chunkKey);
        }
    }

    public synchronized void viewerForgotten(UUID viewerId) {
        purgePending(job -> job.viewerId.equals(viewerId));
        viewerContexts.remove(viewerId);
    }

    /**
     * Owner-thread pump. Re-hides and completed results are handled before new
     * ray work so overload cannot prioritize disclosure over repair.
     */
    public synchronized void tick(long serverTick) {
        requireRunning();
        workBudget.beginTick(serverTick);
        for (ViewerContext context : viewerContexts.values()) {
            context.interactionTokens.refillThrough(serverTick);
        }
        applyCompleted();
        reconcileDirtyTransitions();
        dispatchWorkers();
        drainProofRetries();
    }

    /**
     * Runs a connection-event-loop commit while excluding every coordinator operation which can
     * replace or revoke its desired grant. The callback must acquire locks only in the documented
     * coordinator -&gt; viewer state -&gt; authoritative repository order.
     */
    public synchronized <T> T linearizeTransitionCommit(Supplier<? extends T> operation) {
        return Objects.requireNonNull(operation, "operation").get();
    }

    /**
     * Commits what was actually sent. Call only after native validation,
     * upstream-based composition, and successful packet delivery.
     */
    public synchronized boolean acknowledgeDelivered(VisibilityTransition transition, long deliveredMask) {
        requireRunning();
        Objects.requireNonNull(transition, "transition");
        Optional<ViewerSession> found = sessionLookup.apply(transition.viewerId());
        if (found.isEmpty()) {
            return false;
        }
        ViewerSession session = found.get();
        ViewerEpochSnapshot currentEpochs = session.state().epochs();
        if (!currentEpochs.equals(transition.epochs())
                || !session.state().worldKey().equals(transition.worldKey())) {
            return false;
        }
        Optional<ViewerChunkState> foundChunk = session.state().chunk(transition.chunkKey());
        if (foundChunk.isEmpty() || foundChunk.get().generation() != transition.chunkGeneration()) {
            return false;
        }
        ViewerSectionState section;
        try {
            section = foundChunk.get().section(transition.sectionY());
        } catch (IndexOutOfBoundsException outsideProtection) {
            return false;
        }
        SectionLookup geometry = currentGeometry(transition.worldKey());
        ValidatedDesired current = validatedDesired(
                section,
                transition.cellIndex(),
                currentEpochs,
                foundChunk.get().generation(),
                geometry
        );
        if (current.mask != transition.desiredMask() || (deliveredMask & ~current.mask) != 0L) {
            return false;
        }
        section.delivered().commitExact(transition.cellIndex(), deliveredMask);
        ViewerContext context = viewerContexts.get(transition.viewerId());
        if (context != null) {
            TransitionRef reference = new TransitionRef(
                    transition.chunkKey(),
                    transition.chunkGeneration(),
                    transition.sectionY(),
                    transition.cellIndex());
            if (deliveredMask == 0L) {
                context.disclosedCells.remove(reference);
            } else {
                context.disclosedCells.add(reference);
            }
        }
        return true;
    }

    public synchronized VisibilityCoordinatorStats stats() {
        ThreadPoolExecutor executor = workers;
        return new VisibilityCoordinatorStats(
                running,
                pending.size(),
                executor == null ? 0 : executor.getQueue().size(),
                inFlight.get(),
                completed.size(),
                acceptedJobs.sum(),
                rejectedJobs.sum(),
                visibleProofs.sum(),
                unknownProofs.sum(),
                raysCast.sum(),
                rayVoxelsTraversed.sum(),
                staleResults.sum(),
                droppedResults.sum(),
                transitionRequests.sum(),
                transitionSinkFailures.sum(),
                workBudget.consumed()
        );
    }

    @Override
    public void close() {
        stop();
    }

    /** Stores one 64-bit retry mask per protected section instead of allocating one job per cell. */
    private int scheduleAllProofRetries(
            ViewerSession session,
            ViewerContext context,
            WorkPriority priority) {
        int scheduledCells = 0;
        for (Map.Entry<Long, Long> tracked : new ArrayList<>(context.chunks.entrySet())) {
            Optional<ViewerChunkState> live = session.state().chunk(tracked.getKey());
            if (live.isEmpty() || live.get().generation() != tracked.getValue()) {
                context.chunks.remove(tracked.getKey());
                dropChunkTransitions(context, tracked.getKey());
                continue;
            }
            int chunkX = CoordinatePacker.chunkX(tracked.getKey());
            int chunkZ = CoordinatePacker.chunkZ(tracked.getKey());
            for (int sectionOffset = 0;
                 sectionOffset < session.protection().protectedSectionCount();
                 sectionOffset++) {
                int sectionY = session.protection().firstProtectedSectionY() + sectionOffset;
                long sectionKey = CoordinatePacker.sectionKey(chunkX, sectionY, chunkZ);
                context.proofRetryCells.put(sectionKey, -1L);
                context.proofRetryPriorities.merge(
                        sectionKey,
                        priority,
                        (left, right) -> left.rank() <= right.rank() ? left : right);
                scheduledCells = Math.addExact(scheduledCells, CellIndex.CELL_COUNT);
            }
        }
        return scheduledCells;
    }

    private int enqueueChunk(
            ViewerSession session,
            ViewerContext context,
            long chunkKey,
            long chunkGeneration,
            WorkPriority basePriority
    ) {
        ViewerEye eye = context.eye;
        if (eye == null) {
            return 0;
        }
        ViewerEpochSnapshot epochs = session.state().epochs();
        if (!epochs.active()) {
            return 0;
        }
        int accepted = 0;
        int chunkX = CoordinatePacker.chunkX(chunkKey);
        int chunkZ = CoordinatePacker.chunkZ(chunkKey);
        int minimumSection = session.protection().firstProtectedSectionY();
        int sectionCount = session.protection().protectedSectionCount();
        for (int sectionOffset = 0; sectionOffset < sectionCount; sectionOffset++) {
            int sectionY = minimumSection + sectionOffset;
            long sectionKey = CoordinatePacker.sectionKey(chunkX, sectionY, chunkZ);
            for (int cellIndex = 0; cellIndex < CellIndex.CELL_COUNT; cellIndex++) {
                double distanceSquared = distanceSquared(eye, sectionKey, cellIndex);
                WorkPriority priority = priorityFor(session, distanceSquared, basePriority);
                CellJob job = new CellJob(
                        session.state().viewerId(),
                        session.state().worldKey(),
                        chunkKey,
                        chunkGeneration,
                        sectionKey,
                        cellIndex,
                        -1L,
                        eye,
                        epochs,
                        lifecycleGeneration,
                        context.geometryRequestEpoch,
                        priority,
                        distanceSquared
                );
                if (enqueue(job)) {
                    accepted++;
                } else if (!scheduled.containsKey(job.key())) {
                    deferProofCell(context, job);
                }
            }
        }
        return accepted;
    }

    private boolean enqueue(CellJob job) {
        if (scheduled.putIfAbsent(job.key(), Boolean.TRUE) != null) {
            return false;
        }
        QueueOfferResult<CellJob> result = pending.offer(job.priority, job.distanceSquared, job);
        result.displacedWork().ifPresent(displaced -> {
            scheduled.remove(displaced.payload().key());
            ViewerContext displacedContext = viewerContexts.get(displaced.payload().viewerId);
            if (displacedContext != null) {
                deferProofCell(displacedContext, displaced.payload());
            }
            rejectedJobs.increment();
        });
        if (!result.accepted()) {
            scheduled.remove(job.key());
            rejectedJobs.increment();
            return false;
        }
        acceptedJobs.increment();
        return true;
    }

    private void purgePending(Predicate<CellJob> discard) {
        List<CellJob> retained = new ArrayList<>(pending.size());
        Optional<QueuedWork<CellJob>> next;
        while ((next = pending.poll()).isPresent()) {
            CellJob job = next.get().payload();
            if (discard.test(job)) {
                scheduled.remove(job.key());
            } else {
                retained.add(job);
            }
        }
        for (CellJob job : retained) {
            QueueOfferResult<CellJob> restored = pending.offer(job.priority, job.distanceSquared, job);
            if (!restored.accepted() || restored.displaced() != null) {
                throw new IllegalStateException("bounded queue changed capacity while restoring jobs");
            }
        }
    }

    private void applyCompleted() {
        for (int count = 0; count < settings.maximumCompletedPerTick(); count++) {
            CellResult result = completed.poll();
            if (result == null) {
                return;
            }
            scheduled.remove(result.job.key());
            Optional<CurrentCell> current = currentCell(result.job);
            if (current.isEmpty()) {
                staleResults.increment();
                continue;
            }
            SectionLookup geometry = currentGeometry(result.job.worldKey);
            CellDisclosureGrant grant = mergeResult(result, current.get(), geometry);
            if (grant == null) {
                current.get().section.desired().revokeCell(result.job.cellIndex);
            } else {
                current.get().section.desired().install(grant);
            }
            ViewerContext context = viewerContexts.get(result.job.viewerId);
            if (context != null) {
                markTransitionDirty(context, new TransitionRef(
                        result.job.chunkKey,
                        result.job.chunkGeneration,
                        current.get().section.sectionY(),
                        result.job.cellIndex), false);
            }
        }
    }

    private CellDisclosureGrant mergeResult(
            CellResult result,
            CurrentCell current,
            SectionLookup geometry
    ) {
        CellDisclosureGrant evaluated = result.grant;
        boolean evaluatedCurrent = evaluated != null
                && evaluated.epochsMatch(current.epochs, current.chunk.generation())
                && evaluated.readSet().isCurrent(geometry);
        if (evaluated != null && !evaluatedCurrent) {
            staleResults.increment();
        }
        if (result.job.candidateMask == -1L) {
            return evaluatedCurrent ? evaluated : null;
        }

        DisclosureGrant priorRaw = current.section.desired().grant(result.job.cellIndex);
        CellDisclosureGrant prior = priorRaw instanceof CellDisclosureGrant cellGrant
                && cellGrant.epochsMatch(current.epochs, current.chunk.generation())
                && cellGrant.readSet().isCurrent(geometry)
                ? cellGrant
                : null;
        long retained = prior == null ? 0L : prior.visibleBlocks() & ~result.job.candidateMask;
        long added = evaluatedCurrent ? evaluated.visibleBlocks() & result.job.candidateMask : 0L;
        long combinedMask = retained | added;
        if (combinedMask == 0L) {
            return null;
        }

        GeometryReadSet.Builder combinedReadSet = GeometryReadSet.builder();
        if (retained != 0L && !combinedReadSet.addAll(prior.readSet())) {
            return null;
        }
        if (added != 0L && !combinedReadSet.addAll(evaluated.readSet())) {
            return null;
        }
        try {
            return new CellDisclosureGrant(
                    result.job.sectionKey,
                    result.job.cellIndex,
                    combinedMask,
                    current.epochs.viewerEpoch(),
                    current.epochs.eyeEpoch(),
                    current.epochs.protectionConfigEpoch(),
                    current.chunk.generation(),
                    combinedReadSet.build()
            );
        } catch (IllegalStateException conflictingRevisions) {
            return null;
        }
    }

    /**
     * Processes only cells whose desired or delivered state changed. The old
     * implementation scanned every protected cell of every loaded viewer chunk
     * every tick, making runtime cost proportional to view distance even when
     * nothing changed.
     */
    private void reconcileDirtyTransitions() {
        boolean progressed;
        do {
            progressed = false;
            for (Map.Entry<UUID, ViewerContext> viewerEntry : viewerContexts.entrySet()) {
                ViewerContext context = viewerEntry.getValue();
                TransitionRef reference = context.dirtyTransitions.pollFirst();
                if (reference == null) {
                    continue;
                }
                context.dirtyTransitionSet.remove(reference);
                Optional<CurrentCell> found = currentCell(viewerEntry.getKey(), context, reference);
                if (found.isEmpty()) {
                    context.disclosedCells.remove(reference);
                    progressed = true;
                    continue;
                }
                CurrentCell current = found.get();
                SectionLookup geometry = currentGeometry(current.session.state().worldKey());
                if (!emitTransition(current, reference.cellIndex, geometry)) {
                    markTransitionDirty(context, reference, true);
                    return;
                }
                long delivered = current.section.delivered().disclosedMask(reference.cellIndex);
                if (delivered == 0L) {
                    context.disclosedCells.remove(reference);
                } else {
                    context.disclosedCells.add(reference);
                }
                progressed = true;
            }
        } while (progressed);
    }

    private boolean emitTransition(CurrentCell current, int cellIndex, SectionLookup geometry) {
        ValidatedDesired desired = validatedDesired(
                current.section,
                cellIndex,
                current.epochs,
                current.chunk.generation(),
                geometry
        );
        long delivered = current.section.delivered().disclosedMask(cellIndex);
        int intrinsicValidationSections = desired.grant == null
                ? 0
                : desired.grant.readSet().size();
        int intrinsicRevealBlocks = Long.bitCount(desired.mask & ~delivered);
        if (intrinsicValidationSections > workBudget.limits().validationSections()
                || intrinsicRevealBlocks > workBudget.limits().transitionBlocks()) {
            // A job that can never fit the configured hard limits must not
            // remain permanently at the head of the dirty queue. Revoke the
            // disclosure request; absence of budget remains MASKED.
            current.section.desired().revokeCell(cellIndex);
            desired = ValidatedDesired.MASKED;
        }
        if (desired.mask == delivered) {
            return true;
        }
        int transitionBlocks = Long.bitCount(desired.mask ^ delivered);
        int validationSections = desired.mask == 0L || desired.grant == null
                ? 0
                : desired.grant.readSet().size();
        long validationReservation = desired.mask == 0L ? 0L : 1L;
        if (!workBudget.tryConsume(new WorkCost(
                0, 0, 0, transitionBlocks, validationSections, validationReservation))) {
            return false;
        }
        VisibilityTransition transition = new VisibilityTransition(
                current.session.state().viewerId(),
                current.session.state().worldKey(),
                current.chunk.chunkKey(),
                current.chunk.generation(),
                current.section.sectionY(),
                cellIndex,
                desired.mask,
                delivered,
                current.epochs,
                desired.grant
        );
        long validationStarted = validationReservation == 0L ? 0L : System.nanoTime();
        try {
            transitionSink.requestTransition(transition);
            transitionRequests.increment();
        } catch (RuntimeException sinkFailure) {
            transitionSinkFailures.increment();
            // No delivered-state acknowledgement means this request will be retried.
            return false;
        } finally {
            if (validationReservation != 0L) {
                workBudget.chargeMeasuredValidationNanos(
                        validationReservation,
                        Math.max(1L, System.nanoTime() - validationStarted));
            }
        }
        return true;
    }

    private ValidatedDesired validatedDesired(
            ViewerSectionState section,
            int cellIndex,
            ViewerEpochSnapshot epochs,
            long chunkGeneration,
            SectionLookup geometry
    ) {
        DisclosureGrant raw = section.desired().grant(cellIndex);
        if (!(raw instanceof CellDisclosureGrant grant)
                || grant.sectionY() != section.sectionY()
                || !grant.epochsMatch(epochs, chunkGeneration)
                || !grant.readSet().isCurrent(geometry)) {
            if (raw != null) {
                section.desired().revokeCell(cellIndex);
            }
            return ValidatedDesired.MASKED;
        }
        return new ValidatedDesired(grant.visibleBlocks(), grant);
    }

    private Optional<CurrentCell> currentCell(CellJob job) {
        Optional<ViewerSession> found = sessionLookup.apply(job.viewerId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ViewerSession session = found.get();
        ViewerEpochSnapshot epochs = session.state().epochs();
        ViewerContext context = viewerContexts.get(job.viewerId);
        if (job.lifecycleGeneration != lifecycleGeneration
                || context == null
                || job.geometryRequestEpoch != context.geometryRequestEpoch
                || !epochs.equals(job.epochs)
                || !session.state().worldKey().equals(job.worldKey)) {
            return Optional.empty();
        }
        Optional<ViewerChunkState> chunk = session.state().chunk(job.chunkKey);
        if (chunk.isEmpty() || chunk.get().generation() != job.chunkGeneration) {
            return Optional.empty();
        }
        if (!Objects.equals(context.chunks.get(job.chunkKey), job.chunkGeneration)) {
            return Optional.empty();
        }
        ViewerSectionState section;
        try {
            section = chunk.get().section(CoordinatePacker.sectionY(job.sectionKey));
        } catch (IndexOutOfBoundsException outsideProtection) {
            return Optional.empty();
        }
        return Optional.of(new CurrentCell(session, chunk.get(), section, epochs));
    }

    private Optional<CurrentCell> currentCell(
            UUID viewerId,
            ViewerContext context,
            TransitionRef reference) {
        Optional<ViewerSession> found = sessionLookup.apply(viewerId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ViewerSession session = found.get();
        ViewerEpochSnapshot epochs = session.state().epochs();
        if (!epochs.active()
                || !Objects.equals(context.chunks.get(reference.chunkKey), reference.chunkGeneration)) {
            return Optional.empty();
        }
        Optional<ViewerChunkState> chunk = session.state().chunk(reference.chunkKey);
        if (chunk.isEmpty() || chunk.get().generation() != reference.chunkGeneration) {
            return Optional.empty();
        }
        try {
            return Optional.of(new CurrentCell(
                    session,
                    chunk.get(),
                    chunk.get().section(reference.sectionY),
                    epochs));
        } catch (IndexOutOfBoundsException outsideProtection) {
            return Optional.empty();
        }
    }

    private static void markTransitionDirty(
            ViewerContext context,
            TransitionRef reference,
            boolean urgent) {
        if (!context.dirtyTransitionSet.add(reference)) {
            if (urgent && context.dirtyTransitions.remove(reference)) {
                context.dirtyTransitions.addFirst(reference);
            }
            return;
        }
        if (urgent) {
            context.dirtyTransitions.addFirst(reference);
        } else {
            context.dirtyTransitions.addLast(reference);
        }
    }

    private static void markDisclosedTransitionsDirty(ViewerContext context, boolean urgent) {
        for (TransitionRef reference : List.copyOf(context.disclosedCells)) {
            markTransitionDirty(context, reference, urgent);
        }
    }

    private static void dropChunkTransitions(ViewerContext context, long chunkKey) {
        context.disclosedCells.removeIf(reference -> reference.chunkKey == chunkKey);
        context.dirtyTransitionSet.removeIf(reference -> reference.chunkKey == chunkKey);
        context.dirtyTransitions.removeIf(reference -> reference.chunkKey == chunkKey);
        context.proofRetryCells.keySet().removeIf(sectionKey ->
                CoordinatePacker.chunkKey(
                        CoordinatePacker.sectionX(sectionKey),
                        CoordinatePacker.sectionZ(sectionKey)) == chunkKey);
    }

    private static void clearTransitionTracking(ViewerContext context) {
        context.disclosedCells.clear();
        context.dirtyTransitionSet.clear();
        context.dirtyTransitions.clear();
        context.proofRetryCells.clear();
    }

    private static void deferProofCell(ViewerContext context, CellJob job) {
        if (job.candidateMask != -1L) {
            return;
        }
        long cellBit = 1L << job.cellIndex;
        context.proofRetryCells.merge(job.sectionKey, cellBit, (left, right) -> left | right);
    }

    /**
     * Refills bounded pending work from compact section masks. Queue saturation
     * therefore delays disclosure but never permanently loses a loaded cell.
     */
    private void drainProofRetries() {
        int attemptsRemaining = Math.max(1, settings.maximumDispatchPerTick() * 4);
        for (Map.Entry<UUID, ViewerContext> viewerEntry : viewerContexts.entrySet()) {
            if (attemptsRemaining == 0) {
                return;
            }
            ViewerContext context = viewerEntry.getValue();
            if (context.eye == null || context.proofRetryCells.isEmpty()) {
                continue;
            }
            Optional<ViewerSession> found = sessionLookup.apply(viewerEntry.getKey());
            if (found.isEmpty()) {
                context.proofRetryCells.clear();
                continue;
            }
            ViewerSession session = found.get();
            for (Map.Entry<Long, Long> retry : new ArrayList<>(context.proofRetryCells.entrySet())) {
                long sectionKey = retry.getKey();
                while (attemptsRemaining-- > 0) {
                    // Re-read on every iteration. enqueue() may displace a
                    // different cell and OR that bit back into this same
                    // section mask; writing a stale local remainder afterward
                    // would permanently lose the displaced work.
                    long currentMask = context.proofRetryCells.getOrDefault(sectionKey, 0L);
                    if (currentMask == 0L) {
                        break;
                    }
                    int cellIndex = Long.numberOfTrailingZeros(currentMask);
                    long afterPop = currentMask & (currentMask - 1L);
                    if (afterPop == 0L) {
                        context.proofRetryCells.remove(sectionKey);
                    } else {
                        context.proofRetryCells.put(sectionKey, afterPop);
                    }
                    long chunkKey = CoordinatePacker.chunkKey(
                            CoordinatePacker.sectionX(sectionKey),
                            CoordinatePacker.sectionZ(sectionKey));
                    Long chunkGeneration = context.chunks.get(chunkKey);
                    Optional<ViewerChunkState> liveChunk = session.state().chunk(chunkKey);
                    if (chunkGeneration == null
                            || liveChunk.isEmpty()
                            || liveChunk.get().generation() != chunkGeneration) {
                        continue;
                    }
                    ViewerEpochSnapshot epochs = session.state().epochs();
                    double distanceSquared = distanceSquared(context.eye, sectionKey, cellIndex);
                    CellJob job = new CellJob(
                            viewerEntry.getKey(),
                            session.state().worldKey(),
                            chunkKey,
                            chunkGeneration,
                            sectionKey,
                            cellIndex,
                            -1L,
                            context.eye,
                            epochs,
                            lifecycleGeneration,
                            context.geometryRequestEpoch,
                            priorityFor(session, distanceSquared, WorkPriority.DISTANT),
                            distanceSquared);
                    if (!enqueue(job) && !scheduled.containsKey(job.key())) {
                        deferProofCell(context, job);
                    }
                }
                if (attemptsRemaining <= 0) {
                    return;
                }
            }
        }
    }

    private void dispatchWorkers() {
        ThreadPoolExecutor executor = workers;
        if (executor == null) {
            return;
        }
        for (int count = 0; count < settings.maximumDispatchPerTick(); count++) {
            Optional<QueuedWork<CellJob>> peeked = pending.peek();
            if (peeked.isEmpty()) {
                return;
            }
            CellJob job = peeked.get().payload();
            if (currentCell(job).isEmpty()) {
                pending.poll();
                scheduled.remove(job.key());
                staleResults.increment();
                continue;
            }
            int candidateBlocks = Long.bitCount(job.candidateMask);
            WorkCost worstCase = new WorkCost(
                    Math.multiplyExact(candidateBlocks, settings.maximumSamplesPerBlock()),
                    Math.multiplyExact(
                            Math.multiplyExact(candidateBlocks, settings.maximumSamplesPerBlock()),
                            settings.maximumVoxelOperationsPerRay()
                    ),
                    1,
                    0,
                    0,
                    0L
            );
            if (!workBudget.tryConsume(worstCase)) {
                return;
            }
            pending.poll();
            try {
                inFlight.incrementAndGet();
                executor.execute(() -> compute(job));
            } catch (RejectedExecutionException saturated) {
                inFlight.decrementAndGet();
                requeueScheduled(job);
                return;
            }
        }
    }

    private void compute(CellJob job) {
        try {
            SectionLookup geometry = currentGeometry(job.worldKey);
            CellDisclosureGrant.Builder grantBuilder = CellDisclosureGrant.builder(
                    job.sectionKey,
                    job.cellIndex,
                    job.epochs.viewerEpoch(),
                    job.epochs.eyeEpoch(),
                    job.epochs.protectionConfigEpoch(),
                    job.chunkGeneration
            );
            boolean visible = false;
            boolean conflict = false;
            int rays = 0;
            long voxels = 0L;
            long remainingCandidates = job.candidateMask;
            while (remainingCandidates != 0L) {
                int blockBit = Long.numberOfTrailingZeros(remainingCandidates);
                remainingCandidates &= remainingCandidates - 1L;
                int blockIndex = CellIndex.blockIndex(job.cellIndex, blockBit);
                VisibilityQuery query = new VisibilityQuery(
                        job.eye.x(),
                        job.eye.y(),
                        job.eye.z(),
                        (CoordinatePacker.sectionX(job.sectionKey) << 4) + BlockIndex.x(blockIndex),
                        (CoordinatePacker.sectionY(job.sectionKey) << 4) + BlockIndex.y(blockIndex),
                        (CoordinatePacker.sectionZ(job.sectionKey) << 4) + BlockIndex.z(blockIndex),
                        settings.maximumDistance(),
                        settings.maximumSamplesPerBlock()
                );
                VisibilityProof proof = raycaster.evaluate(geometry, query);
                rays = Math.addExact(rays, proof.raysTested());
                voxels = Math.addExact(voxels, proof.voxelsTraversed());
                if (proof.permitsDisclosure()) {
                    try {
                        grantBuilder.add(proof);
                        visible = true;
                        visibleProofs.increment();
                    } catch (IllegalArgumentException revisionConflict) {
                        conflict = true;
                        break;
                    }
                } else {
                    unknownProofs.increment();
                }
            }
            CellDisclosureGrant grant = visible && !conflict ? grantBuilder.build() : null;
            raysCast.add(rays);
            rayVoxelsTraversed.add(voxels);
            offerCompleted(new CellResult(job, grant, rays, voxels));
        } catch (RuntimeException failClosed) {
            offerCompleted(new CellResult(job, null, 0, 0L));
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private void offerCompleted(CellResult result) {
        if (!running || result.job.lifecycleGeneration != lifecycleGeneration || !completed.offer(result)) {
            scheduled.remove(result.job.key());
            droppedResults.increment();
        }
    }

    private void requeueScheduled(CellJob job) {
        QueueOfferResult<CellJob> offered = pending.offer(job.priority, job.distanceSquared, job);
        offered.displacedWork().ifPresent(displaced -> {
            scheduled.remove(displaced.payload().key());
            ViewerContext displacedContext = viewerContexts.get(displaced.payload().viewerId);
            if (displacedContext != null) {
                deferProofCell(displacedContext, displaced.payload());
            }
            rejectedJobs.increment();
        });
        if (!offered.accepted()) {
            scheduled.remove(job.key());
            ViewerContext context = viewerContexts.get(job.viewerId);
            if (context != null) {
                deferProofCell(context, job);
            }
            rejectedJobs.increment();
        }
    }

    private WorkPriority priorityFor(
            ViewerSession session,
            double distanceSquared,
            WorkPriority basePriority
    ) {
        double near = session.protection().nearPlayerRadius();
        if (distanceSquared <= near * near) {
            return WorkPriority.NEAR_PLAYER;
        }
        return basePriority;
    }

    private static double distanceSquared(ViewerEye eye, long sectionKey, int cellIndex) {
        double centerX = (CoordinatePacker.sectionX(sectionKey) << 4) + (CellIndex.x(cellIndex) << 2) + 2.0;
        double centerY = (CoordinatePacker.sectionY(sectionKey) << 4) + (CellIndex.y(cellIndex) << 2) + 2.0;
        double centerZ = (CoordinatePacker.sectionZ(sectionKey) << 4) + (CellIndex.z(cellIndex) << 2) + 2.0;
        double dx = centerX - eye.x();
        double dy = centerY - eye.y();
        double dz = centerZ - eye.z();
        return dx * dx + dy * dy + dz * dz;
    }

    private SectionLookup currentGeometry(String worldKey) {
        SectionLookup geometry = geometrySource.snapshot(worldKey);
        return geometry == null ? ignored -> dev.openantiesp.core.geometry.SectionSlot.ABSENT : geometry;
    }

    private void requireRunning() {
        if (!running) {
            throw new IllegalStateException("visibility coordinator is not running");
        }
    }

    private static final class ViewerContext {
        private ViewerEye eye;
        private long geometryRequestEpoch = 1L;
        private final InteractionTokenBucket interactionTokens = new InteractionTokenBucket(32, 8);
        private final Map<Long, Long> chunks = new HashMap<>();
        private final java.util.Set<AvailabilityRetry> deferredAvailability = new java.util.HashSet<>();
        private final java.util.Set<TransitionRef> disclosedCells = new HashSet<>();
        private final java.util.Set<TransitionRef> dirtyTransitionSet = new HashSet<>();
        private final ArrayDeque<TransitionRef> dirtyTransitions = new ArrayDeque<>();
        /** sectionKey -> pending full-cell bit mask, compact under queue saturation. */
        private final Map<Long, Long> proofRetryCells = new HashMap<>();
    }

    private record AvailabilityRetry(
            long chunkKey,
            long chunkGeneration,
            long sectionKey,
            int cellIndex) {
    }

    private record TransitionRef(
            long chunkKey,
            long chunkGeneration,
            int sectionY,
            int cellIndex) {
    }

    private record JobKey(
            UUID viewerId,
            long viewerEpoch,
            long eyeEpoch,
            long protectionConfigEpoch,
            long chunkKey,
            long chunkGeneration,
            long sectionKey,
            int cellIndex,
            long candidateMask,
            long lifecycleGeneration,
            long geometryRequestEpoch
    ) {
    }

    private record CellJob(
            UUID viewerId,
            String worldKey,
            long chunkKey,
            long chunkGeneration,
            long sectionKey,
            int cellIndex,
            long candidateMask,
            ViewerEye eye,
            ViewerEpochSnapshot epochs,
            long lifecycleGeneration,
            long geometryRequestEpoch,
            WorkPriority priority,
            double distanceSquared
    ) {
        private JobKey key() {
            return new JobKey(
                    viewerId,
                    epochs.viewerEpoch(),
                    epochs.eyeEpoch(),
                    epochs.protectionConfigEpoch(),
                    chunkKey,
                    chunkGeneration,
                    sectionKey,
                    cellIndex,
                    candidateMask,
                    lifecycleGeneration,
                    geometryRequestEpoch
            );
        }
    }

    private record CellResult(CellJob job, CellDisclosureGrant grant, int rays, long voxels) {
    }

    private record CurrentCell(
            ViewerSession session,
            ViewerChunkState chunk,
            ViewerSectionState section,
            ViewerEpochSnapshot epochs
    ) {
    }

    private record ValidatedDesired(long mask, CellDisclosureGrant grant) {
        private static final ValidatedDesired MASKED = new ValidatedDesired(0L, null);
    }
}
