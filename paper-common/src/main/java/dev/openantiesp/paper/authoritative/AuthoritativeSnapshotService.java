package dev.openantiesp.paper.authoritative;

import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.nativebridge.SectionCaptureResult;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.LongAdder;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Owns the main-thread, non-loading authoritative snapshot pipeline for one classic Paper world.
 */
public final class AuthoritativeSnapshotService implements AutoCloseable {
    private final Plugin plugin;
    private final World world;
    private final UUID worldId;
    private final NativeAdapter nativeAdapter;
    private final SnapshotBudget budget;
    private final AuthoritativeGeometryRepository repository;
    private final DirtySectionQueue dirtyQueue = new DirtySectionQueue();
    private final WorldMutationObserver mutationObserver;
    private final int minimumBlockY;
    private final int maximumBlockYExclusive;
    private final int minimumSectionY;
    private final int maximumSectionYExclusive;
    private final LongAdder capturesAttempted = new LongAdder();
    private final LongAdder capturesPublished = new LongAdder();
    private final LongAdder capturesUnavailable = new LongAdder();
    private final LongAdder invalidationCallbackFailures = new LongAdder();
    private final CopyOnWriteArrayList<GeometryInvalidationListener> invalidationListeners =
            new CopyOnWriteArrayList<>();

    private BukkitTask task;
    private volatile boolean started;
    private volatile boolean worldAvailable = true;

    public AuthoritativeSnapshotService(
            Plugin plugin,
            World world,
            NativeAdapter nativeAdapter,
            SnapshotBudget budget) {
        this(plugin, world, nativeAdapter, budget, new AuthoritativeGeometryRepository());
    }

    AuthoritativeSnapshotService(
            Plugin plugin,
            World world,
            NativeAdapter nativeAdapter,
            SnapshotBudget budget,
            AuthoritativeGeometryRepository repository) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.world = Objects.requireNonNull(world, "world");
        this.worldId = world.getUID();
        this.nativeAdapter = Objects.requireNonNull(nativeAdapter, "nativeAdapter");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.repository = Objects.requireNonNull(repository, "repository");
        minimumBlockY = world.getMinHeight();
        maximumBlockYExclusive = world.getMaxHeight();
        minimumSectionY = Math.floorDiv(minimumBlockY, 16);
        maximumSectionYExclusive = Math.floorDiv(maximumBlockYExclusive - 1, 16) + 1;
        mutationObserver = new WorldMutationObserver(this);
    }

    /** Registers mutation signals, then starts one demand-driven bounded tick task. */
    public void start() {
        requirePrimaryThread("start");
        if (started) {
            throw new IllegalStateException("authoritative snapshot service already started");
        }
        started = true;
        worldAvailable = true;
        plugin.getServer().getPluginManager().registerEvents(mutationObserver, plugin);
        // Existing spawn chunks are captured on the first filtered CHUNK_DATA
        // presentation. Scanning every already-loaded chunk here would delay all
        // viewer proofs behind unrelated startup geometry.
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::runSnapshotTick, 1L, 1L);
    }

    /** Stops all future capture and invalidates every proof based on this world. */
    public void stop() {
        requirePrimaryThread("stop");
        if (!started) {
            return;
        }
        started = false;
        if (task != null) {
            task.cancel();
            task = null;
        }
        org.bukkit.event.HandlerList.unregisterAll(mutationObserver);
        dirtyQueue.clear();
        repository.clear();
        notifyWorldInvalidated();
        invalidationListeners.clear();
    }

    @Override
    public void close() {
        stop();
    }

    public AuthoritativeGeometryRepository repository() {
        return repository;
    }

    /** Read-only proof-engine boundary; returned slots and geometries are immutable. */
    public SectionLookup lookup() {
        return repository;
    }

    public long geometryEpoch() {
        return repository.geometryEpoch();
    }

    public int queuedSectionCount() {
        return dirtyQueue.size();
    }

    public SnapshotStatistics statistics() {
        return new SnapshotStatistics(
                capturesAttempted.sum(), capturesPublished.sum(), capturesUnavailable.sum(),
                invalidationCallbackFailures.sum(), dirtyQueue.size());
    }

    public void addInvalidationListener(GeometryInvalidationListener listener) {
        invalidationListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeInvalidationListener(GeometryInvalidationListener listener) {
        invalidationListeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Makes all concrete invalidations emitted by one Bukkit multi-block event
     * atomic with respect to connection-thread disclosure commits. The nested
     * per-block write locks are reentrant; the outer barrier remains held until
     * the event's complete affected set has been marked.
     */
    void runInvalidationBatch(Runnable invalidations) {
        Objects.requireNonNull(invalidations, "invalidations");
        repository.linearizedWrite(invalidations);
    }

    /** Packet-layer fallback for a concrete block mutation signal. Safe to call concurrently. */
    public void markDirtyBlock(int blockX, int blockY, int blockZ) {
        if (!started || !worldAvailable
                || blockY < minimumBlockY || blockY >= maximumBlockYExclusive) {
            return;
        }
        Set<Long> sections = new LinkedHashSet<>();
        SectionHalo.forChangedBlock(
                blockX,
                blockY,
                blockZ,
                minimumSectionY,
                maximumSectionYExclusive,
                sections::add);
        applyDirtyBatch(sections);
    }

    /**
     * Fallback when only a section-level mutation is known. All 26 halo dependants are invalidated.
     */
    public void markDirtySection(int chunkX, int sectionY, int chunkZ) {
        if (!started || !worldAvailable
                || sectionY < minimumSectionY || sectionY >= maximumSectionYExclusive) {
            return;
        }
        Set<Long> sections = new LinkedHashSet<>();
        SectionHalo.forChangedSection(
                chunkX,
                sectionY,
                chunkZ,
                minimumSectionY,
                maximumSectionYExclusive,
                sections::add);
        applyDirtyBatch(sections);
    }

    /**
     * Fail-secure packet fallback for a fresh chunk presentation. This covers
     * mutation paths that supplied no usable Bukkit event by invalidating the
     * chunk and every section whose one-block halo depends on it.
     */
    public void markDirtyChunk(int chunkX, int chunkZ) {
        if (!started || !worldAvailable) {
            return;
        }
        Set<Long> sections = new LinkedHashSet<>();
        for (int sectionY = minimumSectionY; sectionY < maximumSectionYExclusive; sectionY++) {
            SectionHalo.forChangedSection(
                    chunkX,
                    sectionY,
                    chunkZ,
                    minimumSectionY,
                    maximumSectionYExclusive,
                    sections::add);
        }
        applyDirtyBatch(sections);
    }

    boolean isWorld(World candidate) {
        return candidate != null && worldId.equals(candidate.getUID());
    }

    void handleChunkLoad(int chunkX, int chunkZ) {
        Set<Long> sections = new LinkedHashSet<>();
        addChunkSections(sections, chunkX, chunkZ);

        // Loading a chunk completes (or changes) the horizontal halo of already-loaded neighbors.
        for (int zOffset = -1; zOffset <= 1; zOffset++) {
            for (int xOffset = -1; xOffset <= 1; xOffset++) {
                if ((xOffset != 0 || zOffset != 0)
                        && world.isChunkLoaded(chunkX + xOffset, chunkZ + zOffset)) {
                    addChunkSections(sections, chunkX + xOffset, chunkZ + zOffset);
                }
            }
        }
        applyDirtyBatch(sections, () -> repository.bumpChunkGeneration(chunkX, chunkZ));
    }

    void handleChunkUnload(int chunkX, int chunkZ) {
        Set<Long> neighborSections = new LinkedHashSet<>();
        // Neighbor snapshots include a one-block strip from this chunk and are no longer complete.
        for (int zOffset = -1; zOffset <= 1; zOffset++) {
            for (int xOffset = -1; xOffset <= 1; xOffset++) {
                if ((xOffset != 0 || zOffset != 0)
                        && world.isChunkLoaded(chunkX + xOffset, chunkZ + zOffset)) {
                    addChunkSections(neighborSections, chunkX + xOffset, chunkZ + zOffset);
                }
            }
        }

        long[] generation = new long[1];
        List<Long> changedNeighbors = new ArrayList<>();
        repository.linearizedWrite(() -> {
            generation[0] = repository.invalidateChunk(
                    chunkX, chunkZ, minimumSectionY, maximumSectionYExclusive);
            markDirtyLocked(neighborSections, changedNeighbors);
        });
        for (int sectionY = minimumSectionY; sectionY < maximumSectionYExclusive; sectionY++) {
            long sectionKey = CoordinatePacker.sectionKey(chunkX, sectionY, chunkZ);
            dirtyQueue.remove(sectionKey);
            // invalidateChunk already installed MISSING slots. The local keeps the lifecycle
            // generation explicit at this security boundary.
            if (repository.section(sectionKey).chunkGeneration() != generation[0]) {
                throw new IllegalStateException("chunk generation changed during owner-thread unload");
            }
            notifySectionInvalidated(sectionKey);
        }
        finishDirtyBatch(neighborSections, changedNeighbors);
    }

    void handleChunkPopulation(int chunkX, int chunkZ) {
        Set<Long> sections = new LinkedHashSet<>();
        addChunkSections(sections, chunkX, chunkZ);
        applyDirtyBatch(sections);
    }

    void handleWorldUnload() {
        worldAvailable = false;
        dirtyQueue.clear();
        repository.clear();
        notifyWorldInvalidated();
    }

    /** Package-visible for deterministic scheduler tests; production invokes it through Bukkit. */
    void runSnapshotTick() {
        requirePrimaryThread("snapshot tick");
        if (!started || !worldAvailable) {
            return;
        }

        long startedAt = System.nanoTime();
        int processed = 0;
        while (processed < budget.maximumSections()
                && System.nanoTime() - startedAt <= budget.maximumNanos()) {
            long sectionKey = dirtyQueue.poll();
            if (sectionKey == DirtySectionQueue.NONE) {
                return;
            }
            processed++;
            captureOne(sectionKey);
        }
    }

    private void captureOne(long sectionKey) {
        SectionSlot slot = repository.section(sectionKey);
        if (slot.state() != SectionSlot.State.DIRTY) {
            return;
        }
        int chunkX = CoordinatePacker.sectionX(sectionKey);
        int sectionY = CoordinatePacker.sectionY(sectionKey);
        int chunkZ = CoordinatePacker.sectionZ(sectionKey);
        if (!hasLoadedHorizontalHalo(chunkX, chunkZ)) {
            return;
        }

        capturesAttempted.increment();
        SectionCaptureResult capture;
        try {
            capture = nativeAdapter.captureSection(world, chunkX, sectionY, chunkZ, slot.stamp());
        } catch (RuntimeException failure) {
            capturesUnavailable.increment();
            return;
        }

        if (!capture.isAvailable() || capture.sectionRevision() != slot.stamp()) {
            capturesUnavailable.increment();
            requeueIfChanged(sectionKey, slot.stamp());
            return;
        }
        if (repository.publishClean(
                sectionKey, slot.stamp(), slot.chunkGeneration(), capture.geometry())) {
            capturesPublished.increment();
            notifySectionPublished(sectionKey);
        } else {
            requeueIfDirty(sectionKey);
        }
    }

    private boolean hasLoadedHorizontalHalo(int chunkX, int chunkZ) {
        for (int zOffset = -1; zOffset <= 1; zOffset++) {
            for (int xOffset = -1; xOffset <= 1; xOffset++) {
                if (!world.isChunkLoaded(chunkX + xOffset, chunkZ + zOffset)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void addChunkSections(Set<Long> sections, int chunkX, int chunkZ) {
        for (int sectionY = minimumSectionY; sectionY < maximumSectionYExclusive; sectionY++) {
            sections.add(CoordinatePacker.sectionKey(chunkX, sectionY, chunkZ));
        }
    }

    private void applyDirtyBatch(Set<Long> sections) {
        applyDirtyBatch(sections, () -> { });
    }

    private void applyDirtyBatch(Set<Long> sections, Runnable beforeDirty) {
        List<Long> changed = new ArrayList<>();
        repository.linearizedWrite(() -> {
            beforeDirty.run();
            markDirtyLocked(sections, changed);
        });
        finishDirtyBatch(sections, changed);
    }

    /** Called only while the repository's reentrant invalidation write barrier is held. */
    private void markDirtyLocked(Set<Long> sections, List<Long> changed) {
        for (long sectionKey : sections) {
            if (repository.markDirtyIfNeeded(sectionKey).changed()) {
                changed.add(sectionKey);
            }
        }
    }

    /** Listener callbacks and queue publication deliberately happen after the complete write batch. */
    private void finishDirtyBatch(Set<Long> sections, List<Long> changed) {
        for (long sectionKey : changed) {
            notifySectionInvalidated(sectionKey);
        }
        for (long sectionKey : sections) {
            dirtyQueue.offer(sectionKey);
        }
    }

    private void notifySectionInvalidated(long sectionKey) {
        long epoch = repository.geometryEpoch();
        for (GeometryInvalidationListener listener : invalidationListeners) {
            try {
                listener.onSectionInvalidated(sectionKey, epoch);
            } catch (RuntimeException failure) {
                invalidationCallbackFailures.increment();
            }
        }
    }

    private void notifySectionPublished(long sectionKey) {
        long epoch = repository.geometryEpoch();
        for (GeometryInvalidationListener listener : invalidationListeners) {
            try {
                listener.onSectionPublished(sectionKey, epoch);
            } catch (RuntimeException failure) {
                invalidationCallbackFailures.increment();
            }
        }
    }

    private void notifyWorldInvalidated() {
        long epoch = repository.geometryEpoch();
        for (GeometryInvalidationListener listener : invalidationListeners) {
            try {
                listener.onWorldInvalidated(epoch);
            } catch (RuntimeException failure) {
                invalidationCallbackFailures.increment();
            }
        }
    }

    private void requeueIfChanged(long sectionKey, long attemptedStamp) {
        SectionSlot current = repository.section(sectionKey);
        if (current.state() == SectionSlot.State.DIRTY && current.stamp() != attemptedStamp) {
            dirtyQueue.offer(sectionKey);
        }
    }

    private void requeueIfDirty(long sectionKey) {
        if (repository.section(sectionKey).state() == SectionSlot.State.DIRTY) {
            dirtyQueue.offer(sectionKey);
        }
    }

    private static void requirePrimaryThread(String operation) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException(operation + " must run on the classic Paper primary thread");
        }
    }

    public record SnapshotStatistics(
            long capturesAttempted,
            long capturesPublished,
            long capturesUnavailable,
            long invalidationCallbackFailures,
            int queuedSections) {
    }
}
