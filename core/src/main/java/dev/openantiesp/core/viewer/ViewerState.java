package dev.openantiesp.core.viewer;

import dev.openantiesp.core.presentation.UpstreamPresentationStore;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Owner-thread lifecycle state for one viewer; worker jobs consume epoch snapshots only. */
public final class ViewerState {
    private final UUID viewerId;
    private final UpstreamPresentationStore presentationStore;
    private final Map<Long, ViewerChunkState> chunks = new HashMap<>();

    private String worldKey;
    private long viewerEpoch = 1L;
    private long eyeEpoch = 1L;
    private long protectionConfigEpoch = 1L;
    private boolean active = true;

    public ViewerState(UUID viewerId, String worldKey, long presentationLimitBytes) {
        this.viewerId = java.util.Objects.requireNonNull(viewerId, "viewerId");
        this.worldKey = java.util.Objects.requireNonNull(worldKey, "worldKey");
        this.presentationStore = new UpstreamPresentationStore(presentationLimitBytes);
    }

    public UUID viewerId() {
        return viewerId;
    }

    public synchronized String worldKey() {
        return worldKey;
    }

    public UpstreamPresentationStore presentationStore() {
        return presentationStore;
    }

    public synchronized ViewerEpochSnapshot epochs() {
        return new ViewerEpochSnapshot(viewerEpoch, eyeEpoch, protectionConfigEpoch, active);
    }

    public synchronized ViewerChunkState loadChunk(
            long chunkKey,
            long chunkGeneration,
            int minimumProtectedSectionY,
            int protectedSectionCount
    ) {
        requireActive();
        presentationStore.removeChunk(chunkKey);
        ViewerChunkState state = new ViewerChunkState(
                chunkKey,
                chunkGeneration,
                minimumProtectedSectionY,
                protectedSectionCount
        );
        chunks.put(chunkKey, state);
        return state;
    }

    public synchronized Optional<ViewerChunkState> chunk(long chunkKey) {
        return Optional.ofNullable(chunks.get(chunkKey));
    }

    /** Chunk unload makes previous delivered data unreachable, so all associated state may be dropped. */
    public synchronized void unloadChunk(long chunkKey) {
        chunks.remove(chunkKey);
        presentationStore.removeChunk(chunkKey);
    }

    /**
     * Logically revokes every proof by epoch. Grants are cleared lazily only
     * when touched, avoiding an O(all loaded cells) sweep on every movement;
     * already-delivered blocks remain tracked for asynchronous re-hide.
     */
    public synchronized void eyeMoved() {
        requireActive();
        eyeEpoch = increment(eyeEpoch);
    }

    /** Same-world teleport: revoke grants but retain delivered state and baselines so they can be re-hidden. */
    public synchronized void teleported() {
        requireActive();
        viewerEpoch = increment(viewerEpoch);
        eyeEpoch = increment(eyeEpoch);
    }

    /** World changes invalidate all client chunk identities and presentation baselines. */
    public synchronized void worldChanged(String destinationWorldKey) {
        requireActive();
        viewerEpoch = increment(viewerEpoch);
        eyeEpoch = increment(eyeEpoch);
        worldKey = java.util.Objects.requireNonNull(destinationWorldKey, "destinationWorldKey");
        clearWorldState();
    }

    public synchronized void protectionConfigurationChanged() {
        requireActive();
        protectionConfigEpoch = increment(protectionConfigEpoch);
        revokeDesired();
    }

    public synchronized void disconnect() {
        if (!active) {
            return;
        }
        active = false;
        viewerEpoch = increment(viewerEpoch);
        eyeEpoch = increment(eyeEpoch);
        clearWorldState();
    }

    public synchronized int loadedChunkCount() {
        return chunks.size();
    }

    /** Bounded snapshot used by transition managers; contained section state remains thread-safe. */
    public synchronized java.util.List<ViewerChunkState> loadedChunks() {
        return java.util.List.copyOf(chunks.values());
    }

    private void revokeDesired() {
        for (ViewerChunkState chunk : chunks.values()) {
            chunk.revokeDesired();
        }
    }

    private void clearWorldState() {
        chunks.clear();
        presentationStore.clear();
    }

    private void requireActive() {
        if (!active) {
            throw new IllegalStateException("viewer is disconnected");
        }
    }

    private static long increment(long epoch) {
        return Math.incrementExact(epoch);
    }
}
