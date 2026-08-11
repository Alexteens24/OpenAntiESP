package dev.openantiesp.paper.authoritative;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Concurrent, deduplicating queue whose API uses packed primitive section keys. */
final class DirtySectionQueue {
    static final long NONE = Long.MIN_VALUE;

    private final ConcurrentLinkedQueue<Long> queue = new ConcurrentLinkedQueue<>();
    private final ConcurrentHashMap.KeySetView<Long, Boolean> queued = ConcurrentHashMap.newKeySet();

    boolean offer(long sectionKey) {
        if (!queued.add(sectionKey)) {
            return false;
        }
        queue.offer(sectionKey);
        return true;
    }

    long poll() {
        Long sectionKey = queue.poll();
        if (sectionKey == null) {
            return NONE;
        }
        queued.remove(sectionKey);
        return sectionKey;
    }

    int size() {
        return queued.size();
    }

    void remove(long sectionKey) {
        // The stale queue node is harmless: poll() will observe a non-dirty repository slot.
        queued.remove(sectionKey);
    }

    void clear() {
        queued.clear();
        queue.clear();
    }
}
