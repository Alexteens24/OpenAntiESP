package dev.openantiesp.paper.authoritative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DirtySectionQueueTest {
    @Test
    void deduplicatesUntilPolledAndCanThenBeRequeued() {
        DirtySectionQueue queue = new DirtySectionQueue();
        assertTrue(queue.offer(42L));
        assertFalse(queue.offer(42L));
        assertEquals(1, queue.size());
        assertEquals(42L, queue.poll());
        assertEquals(0, queue.size());
        assertTrue(queue.offer(42L));
        assertEquals(42L, queue.poll());
        assertEquals(DirtySectionQueue.NONE, queue.poll());
    }
}
