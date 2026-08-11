package dev.openantiesp.paper.authoritative;

import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.spatial.CoordinatePacker;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

/**
 * Live authoritative section table for one world.
 *
 * <p>The public lookup is primitive-keyed even though {@link ConcurrentHashMap} boxes its keys
 * internally. Every value is immutable, so visibility workers never observe a partially-built
 * section. A dirty or generation-mismatched slot is deliberately non-readable.</p>
 */
public final class AuthoritativeGeometryRepository implements SectionLookup {
    private final ConcurrentHashMap<Long, SectionSlot> sections = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> chunkGenerations = new ConcurrentHashMap<>();
    private final AtomicLong geometryEpoch = new AtomicLong();
    private final AtomicLong stampSequence = new AtomicLong();
    private final ReentrantReadWriteLock transitionBarrier = new ReentrantReadWriteLock(true);

    @Override
    public SectionSlot section(long sectionKey) {
        SectionSlot slot = sections.get(sectionKey);
        if (slot == null) {
            return SectionSlot.ABSENT;
        }
        long currentGeneration = chunkGeneration(
                CoordinatePacker.sectionX(sectionKey), CoordinatePacker.sectionZ(sectionKey));
        if (slot.chunkGeneration() != currentGeneration) {
            // Lifecycle generation changes take effect before a bulk slot rewrite completes.
            // Never expose an old CLEAN section in that small window.
            return SectionSlot.missing(slot.stamp(), currentGeneration);
        }
        return slot;
    }

    public long geometryEpoch() {
        return geometryEpoch.get();
    }

    public int sectionCount() {
        return sections.size();
    }

    /**
     * Runs one validation-and-enqueue operation against a linearized repository view.
     *
     * <p>All repository invalidations take the corresponding write lock. Therefore an invalidation
     * which wins first is visible to {@code operation}, while an operation which wins first keeps
     * every proof dependency stable until its packet enqueue and acknowledgement have completed.
     * The callback must be synchronous and must not attempt a repository mutation.</p>
     */
    public <T> T linearizedRead(Function<? super SectionLookup, ? extends T> operation) {
        Objects.requireNonNull(operation, "operation");
        Lock read = transitionBarrier.readLock();
        read.lock();
        try {
            return operation.apply(this);
        } finally {
            read.unlock();
        }
    }

    /** Holds the invalidation side of the transition barrier for one complete mutation batch. */
    void linearizedWrite(Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            operation.run();
        } finally {
            write.unlock();
        }
    }

    public long chunkGeneration(int chunkX, int chunkZ) {
        return chunkGenerations.getOrDefault(CoordinatePacker.chunkKey(chunkX, chunkZ), 0L);
    }

    /** Starts a new incarnation of a loaded chunk. */
    public long bumpChunkGeneration(int chunkX, int chunkZ) {
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            long generation = chunkGenerations.merge(
                    CoordinatePacker.chunkKey(chunkX, chunkZ),
                    1L,
                    AuthoritativeGeometryRepository::incrementExact);
            advanceEpoch();
            return generation;
        } finally {
            write.unlock();
        }
    }

    /**
     * Replaces a section with a fresh DIRTY slot and returns its new monotonic stamp.
     * This operation must happen before work is put on the snapshot queue.
     */
    public long markDirty(long sectionKey) {
        return markDirtyIfNeeded(sectionKey).stamp();
    }

    /** Atomically avoids revision churn when many viewer packets signal the same dirty section. */
    public DirtyMark markDirtyIfNeeded(long sectionKey) {
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            int chunkX = CoordinatePacker.sectionX(sectionKey);
            int chunkZ = CoordinatePacker.sectionZ(sectionKey);
            long generation = chunkGeneration(chunkX, chunkZ);
            AtomicBoolean changed = new AtomicBoolean();
            SectionSlot dirty = sections.compute(sectionKey, (ignored, current) -> {
                if (current != null
                        && current.state() == SectionSlot.State.DIRTY
                        && current.chunkGeneration() == generation) {
                    return current;
                }
                changed.set(true);
                return SectionSlot.dirty(nextStamp(), generation);
            });
            if (changed.get()) {
                advanceEpoch();
            }
            return new DirtyMark(dirty.stamp(), changed.get());
        } finally {
            write.unlock();
        }
    }

    /** Invalidates one section and removes all readable geometry from it. */
    public long markMissing(long sectionKey, long chunkGeneration) {
        if (chunkGeneration < 0L) {
            throw new IllegalArgumentException("chunkGeneration must be non-negative");
        }
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            SectionSlot missing = sections.compute(sectionKey,
                    (ignored, current) -> SectionSlot.missing(nextStamp(), chunkGeneration));
            advanceEpoch();
            return missing.stamp();
        } finally {
            write.unlock();
        }
    }

    /**
     * Publishes a completed immutable capture only if no mutation or chunk lifecycle transition
     * happened since capture began.
     */
    public boolean publishClean(
            long sectionKey,
            long expectedStamp,
            long expectedChunkGeneration,
            SectionGeometry geometry) {
        Objects.requireNonNull(geometry, "geometry");
        if (!geometry.hasCompleteSourceSnapshot()) {
            throw new IllegalArgumentException("authoritative geometry requires a complete source halo");
        }
        if (expectedStamp < 0L || expectedChunkGeneration < 0L) {
            throw new IllegalArgumentException("expected revisions must be non-negative");
        }
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            if (chunkGeneration(CoordinatePacker.sectionX(sectionKey), CoordinatePacker.sectionZ(sectionKey))
                    != expectedChunkGeneration) {
                return false;
            }

            SectionSlot current = sections.get(sectionKey);
            if (current == null
                    || current.state() != SectionSlot.State.DIRTY
                    || current.stamp() != expectedStamp
                    || current.chunkGeneration() != expectedChunkGeneration) {
                return false;
            }
            SectionSlot clean = SectionSlot.clean(expectedStamp, expectedChunkGeneration, geometry);
            if (!sections.replace(sectionKey, current, clean)) {
                return false;
            }

            advanceEpoch();
            return true;
        } finally {
            write.unlock();
        }
    }

    /** Marks every section in a chunk missing under a newly bumped chunk generation. */
    public long invalidateChunk(int chunkX, int chunkZ, int minimumSectionY, int maximumSectionYExclusive) {
        requireSectionRange(minimumSectionY, maximumSectionYExclusive);
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            long generation = bumpChunkGeneration(chunkX, chunkZ);
            for (int sectionY = minimumSectionY; sectionY < maximumSectionYExclusive; sectionY++) {
                markMissing(CoordinatePacker.sectionKey(chunkX, sectionY, chunkZ), generation);
            }
            return generation;
        } finally {
            write.unlock();
        }
    }

    /** Drops all world-specific state. Existing proof read-sets immediately become stale. */
    public void clear() {
        Lock write = transitionBarrier.writeLock();
        write.lock();
        try {
            chunkGenerations.replaceAll((ignored, generation) -> incrementExact(generation, 1L));
            sections.clear();
            advanceEpoch();
        } finally {
            write.unlock();
        }
    }

    private long nextStamp() {
        return stampSequence.updateAndGet(AuthoritativeGeometryRepository::incrementExact);
    }

    private void advanceEpoch() {
        geometryEpoch.updateAndGet(AuthoritativeGeometryRepository::incrementExact);
    }

    private static long incrementExact(long value) {
        return Math.incrementExact(value);
    }

    private static long incrementExact(long left, long right) {
        return Math.addExact(left, right);
    }

    private static void requireSectionRange(int minimumSectionY, int maximumSectionYExclusive) {
        if (minimumSectionY >= maximumSectionYExclusive) {
            throw new IllegalArgumentException("empty section range");
        }
    }

    public record DirtyMark(long stamp, boolean changed) {
    }
}
