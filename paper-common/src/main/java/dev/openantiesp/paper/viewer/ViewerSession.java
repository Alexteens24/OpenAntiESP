package dev.openantiesp.paper.viewer;

import dev.openantiesp.core.viewer.ViewerState;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Immutable world metadata plus mutable, per-viewer client state. */
public final class ViewerSession {
    private final ViewerState state;
    private final ProtectionSettings protection;
    private final int worldMinY;
    private final int worldMaxY;
    private final AtomicLong chunkGeneration = new AtomicLong();
    private final ConcurrentHashMap<Long, ConcurrentHashMap<Integer, PaperBlockEntityPresentation>>
            blockEntities = new ConcurrentHashMap<>();
    private final AtomicLong blockEntityCount = new AtomicLong();
    private final java.util.Set<Integer> deniedNbtTransactions = ConcurrentHashMap.newKeySet();
    private volatile boolean denyAllNbtResponses;
    private static final long MAX_BLOCK_ENTITIES = 16_384L;

    public ViewerSession(
            ViewerState state,
            ProtectionSettings protection,
            int worldMinY,
            int worldMaxY
    ) {
        this.state = Objects.requireNonNull(state, "state");
        this.protection = Objects.requireNonNull(protection, "protection");
        if (worldMinY >= worldMaxY) {
            throw new IllegalArgumentException("invalid world height interval");
        }
        this.worldMinY = worldMinY;
        this.worldMaxY = worldMaxY;
    }

    public ViewerState state() {
        return state;
    }

    public ProtectionSettings protection() {
        return protection;
    }

    public int worldMinY() {
        return worldMinY;
    }

    public int worldMaxY() {
        return worldMaxY;
    }

    public long nextChunkGeneration() {
        return chunkGeneration.incrementAndGet();
    }

    public boolean putBlockEntity(long chunkKey, PaperBlockEntityPresentation presentation) {
        com.github.retrooper.packetevents.util.Vector3i position = presentation.position();
        int positionKey = blockEntityPositionKey(position.getX(), position.getY(), position.getZ());
        ConcurrentHashMap<Integer, PaperBlockEntityPresentation> section =
                blockEntities.computeIfAbsent(chunkKey, ignored -> new ConcurrentHashMap<>());
        PaperBlockEntityPresentation previous = section.put(positionKey, presentation.copy());
        if (previous == null && blockEntityCount.incrementAndGet() > MAX_BLOCK_ENTITIES) {
            section.remove(positionKey);
            blockEntityCount.decrementAndGet();
            return false;
        }
        return true;
    }

    public Optional<PaperBlockEntityPresentation> blockEntity(long chunkKey, int blockX, int blockY, int blockZ) {
        Map<Integer, PaperBlockEntityPresentation> section = blockEntities.get(chunkKey);
        if (section == null) {
            return Optional.empty();
        }
        PaperBlockEntityPresentation value = section.get(blockEntityPositionKey(blockX, blockY, blockZ));
        return value == null ? Optional.empty() : Optional.of(value.copy());
    }

    public void removeBlockEntity(long chunkKey, int blockX, int blockY, int blockZ) {
        ConcurrentHashMap<Integer, PaperBlockEntityPresentation> section = blockEntities.get(chunkKey);
        if (section != null && section.remove(blockEntityPositionKey(blockX, blockY, blockZ)) != null) {
            blockEntityCount.decrementAndGet();
        }
    }

    public void clearChunkPresentation(long chunkKey) {
        Map<Integer, PaperBlockEntityPresentation> removed = blockEntities.remove(chunkKey);
        if (removed != null) {
            blockEntityCount.addAndGet(-removed.size());
        }
    }

    public void clearPresentation() {
        blockEntities.clear();
        blockEntityCount.set(0L);
        deniedNbtTransactions.clear();
        denyAllNbtResponses = false;
    }

    public void denyNbtTransaction(int transactionId) {
        if (deniedNbtTransactions.size() >= 256) {
            denyAllNbtResponses = true;
            return;
        }
        deniedNbtTransactions.add(transactionId);
    }

    public boolean consumeDeniedNbtTransaction(int transactionId) {
        return denyAllNbtResponses || deniedNbtTransactions.remove(transactionId);
    }

    public void allowNbtTransaction(int transactionId) {
        if (!denyAllNbtResponses) {
            deniedNbtTransactions.remove(transactionId);
        }
    }

    private static int blockEntityPositionKey(int blockX, int blockY, int blockZ) {
        int sectionY = Math.floorDiv(blockY, 16);
        return Math.addExact(
                Math.multiplyExact(sectionY, BlockIndex.BLOCK_COUNT),
                BlockIndex.fromWorld(blockX, blockY, blockZ));
    }
}
