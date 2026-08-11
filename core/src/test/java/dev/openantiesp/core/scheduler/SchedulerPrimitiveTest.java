package dev.openantiesp.core.scheduler;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SchedulerPrimitiveTest {
    @Test
    void boundedQueueDisplacesWorstDistantWork() {
        BoundedWorkQueue<String> queue = new BoundedWorkQueue<>(2);
        assertTrue(queue.offer(WorkPriority.DISTANT, 100, "far").accepted());
        assertTrue(queue.offer(WorkPriority.NEW_CHUNK, 25, "chunk").accepted());

        QueueOfferResult<String> result = queue.offer(WorkPriority.INTERACTION, 1000, "interaction");

        assertTrue(result.accepted());
        assertEquals("far", result.displacedWork().orElseThrow().payload());
        assertEquals("interaction", queue.poll().orElseThrow().payload());
        assertEquals("chunk", queue.poll().orElseThrow().payload());
    }

    @Test
    void budgetReservationIsAtomicAcrossCategories() {
        WorkBudget budget = new WorkBudget(new WorkLimits(2, 10, 1, 5, 1, 100));
        budget.beginTick(1);

        assertFalse(budget.tryConsume(new WorkCost(1, 11, 0, 0, 0, 0)));
        assertEquals(WorkCost.ZERO, budget.consumed());
        assertTrue(budget.tryConsume(new WorkCost(2, 10, 1, 5, 1, 100)));
        assertFalse(budget.tryConsume(new WorkCost(1, 0, 0, 0, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> budget.beginTick(1));
    }

    @Test
    void measuredValidationOverrunStopsLaterValidationInTheTick() {
        WorkBudget budget = new WorkBudget(new WorkLimits(0, 0, 0, 0, 2, 100));
        budget.beginTick(1);

        assertTrue(budget.tryConsume(new WorkCost(0, 0, 0, 0, 1, 1)));
        budget.chargeMeasuredValidationNanos(1, 150);

        assertEquals(150L, budget.consumed().validationNanos());
        assertFalse(budget.tryConsume(new WorkCost(0, 0, 0, 0, 1, 1)));
        assertTrue(budget.tryConsume(WorkCost.ZERO),
                "a validation overrun must not block urgent zero-validation work such as re-hide");
    }

    @Test
    void interactionTokensRefillWithMonotonicTicks() {
        InteractionTokenBucket bucket = new InteractionTokenBucket(32, 8);
        assertTrue(bucket.tryConsume(32));
        assertFalse(bucket.tryConsume(1));

        bucket.refillThrough(2);

        assertEquals(16, bucket.tokens());
        assertTrue(bucket.tryConsume(16));
        assertThrows(IllegalArgumentException.class, () -> bucket.refillThrough(1));
    }
}
