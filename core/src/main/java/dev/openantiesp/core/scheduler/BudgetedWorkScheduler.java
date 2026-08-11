package dev.openantiesp.core.scheduler;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** Small generic scheduler primitive; visibility jobs remain owned by the visibility module. */
public final class BudgetedWorkScheduler<T> {
    private final BoundedWorkQueue<T> queue;
    private final WorkBudget budget;

    public BudgetedWorkScheduler(int capacity, WorkBudget budget) {
        this.queue = new BoundedWorkQueue<>(capacity);
        this.budget = java.util.Objects.requireNonNull(budget, "budget");
    }

    public synchronized QueueOfferResult<T> submit(WorkPriority priority, double distanceSquared, T payload) {
        return queue.offer(priority, distanceSquared, payload);
    }

    /** Drains best-first until count or budget is exhausted. */
    public synchronized int drain(
            int maximumItems,
            Function<? super QueuedWork<T>, WorkCost> costEstimator,
            Consumer<? super QueuedWork<T>> executor
    ) {
        if (maximumItems < 0) {
            throw new IllegalArgumentException("maximumItems must be non-negative");
        }
        int executed = 0;
        while (executed < maximumItems) {
            Optional<QueuedWork<T>> next = queue.peek();
            if (next.isEmpty()) {
                break;
            }
            WorkCost cost = java.util.Objects.requireNonNull(costEstimator.apply(next.get()), "work cost");
            if (!budget.tryConsume(cost)) {
                break;
            }
            QueuedWork<T> removed = queue.poll().orElseThrow();
            executor.accept(removed);
            executed++;
        }
        return executed;
    }

    public synchronized int queued() {
        return queue.size();
    }
}
