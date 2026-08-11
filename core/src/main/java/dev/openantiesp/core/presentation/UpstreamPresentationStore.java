package dev.openantiesp.core.presentation;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Bounded per-viewer upstream presentation store.
 *
 * <p>The store never silently evicts data. Callers must re-hide delivered real
 * blocks before explicitly removing a baseline, or disconnect the viewer when
 * they cannot do so safely.</p>
 */
public final class UpstreamPresentationStore {
    private final long maximumBytes;
    private final Map<Long, ChunkEntry> chunks = new HashMap<>();
    private long estimatedBytes;

    public UpstreamPresentationStore(long maximumBytes) {
        if (maximumBytes <= 0) {
            throw new IllegalArgumentException("maximumBytes must be positive");
        }
        this.maximumBytes = maximumBytes;
    }

    public synchronized boolean put(long chunkKey, UpstreamSectionPresentation presentation) {
        ChunkEntry chunk = chunks.get(chunkKey);
        UpstreamSectionPresentation previous = chunk == null ? null : chunk.sections.get(presentation.blocks().sectionY());
        long previousBytes = previous == null ? 0L : previous.estimatedBytes();
        long candidateBytes = Math.subtractExact(Math.addExact(estimatedBytes, presentation.estimatedBytes()), previousBytes);
        if (candidateBytes > maximumBytes) {
            return false;
        }
        if (chunk == null) {
            chunk = new ChunkEntry();
            chunks.put(chunkKey, chunk);
        }
        chunk.sections.put(presentation.blocks().sectionY(), presentation);
        estimatedBytes = candidateBytes;
        return true;
    }

    public synchronized Optional<UpstreamSectionPresentation> get(long chunkKey, int sectionY) {
        ChunkEntry chunk = chunks.get(chunkKey);
        return chunk == null ? Optional.empty() : Optional.ofNullable(chunk.sections.get(sectionY));
    }

    public synchronized void removeChunk(long chunkKey) {
        ChunkEntry removed = chunks.remove(chunkKey);
        if (removed == null) {
            return;
        }
        for (UpstreamSectionPresentation section : removed.sections.values()) {
            estimatedBytes -= section.estimatedBytes();
        }
    }

    public synchronized void clear() {
        chunks.clear();
        estimatedBytes = 0L;
    }

    public synchronized long estimatedBytes() {
        return estimatedBytes;
    }

    public long maximumBytes() {
        return maximumBytes;
    }

    public synchronized int chunkCount() {
        return chunks.size();
    }

    private static final class ChunkEntry {
        private final Map<Integer, UpstreamSectionPresentation> sections = new HashMap<>();
    }
}
