package dev.openantiesp.core.scheduler;

import java.util.Comparator;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.TreeSet;

/** Bounded best-first queue that replaces its worst entry when more important work arrives. */
public final class BoundedWorkQueue<T> {
    private static final Comparator<QueuedWork<?>> ORDER = Comparator
            .<QueuedWork<?>, Integer>comparing(work -> work.priority().rank())
            .thenComparingDouble(QueuedWork::distanceSquared)
            .thenComparingLong(QueuedWork::sequence);

    private final int capacity;
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final NavigableSet<QueuedWork<T>> queue = new TreeSet<>((Comparator) ORDER);
    private long nextSequence;

    public BoundedWorkQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    public synchronized QueueOfferResult<T> offer(WorkPriority priority, double distanceSquared, T payload) {
        QueuedWork<T> offered = new QueuedWork<>(priority, distanceSquared, nextSequence(), payload);
        if (queue.size() < capacity) {
            queue.add(offered);
            return new QueueOfferResult<>(true, null);
        }
        QueuedWork<T> worst = queue.last();
        if (ORDER.compare(offered, worst) >= 0) {
            return new QueueOfferResult<>(false, offered);
        }
        queue.pollLast();
        queue.add(offered);
        return new QueueOfferResult<>(true, worst);
    }

    public synchronized Optional<QueuedWork<T>> peek() {
        return Optional.ofNullable(queue.isEmpty() ? null : queue.first());
    }

    public synchronized Optional<QueuedWork<T>> poll() {
        return Optional.ofNullable(queue.pollFirst());
    }

    public synchronized int size() {
        return queue.size();
    }

    public int capacity() {
        return capacity;
    }

    public synchronized void clear() {
        queue.clear();
    }

    private long nextSequence() {
        long result = nextSequence;
        nextSequence = Math.incrementExact(nextSequence);
        return result;
    }
}
