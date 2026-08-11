package dev.openantiesp.core.scheduler;

/** Owner-thread token bucket preventing inbound interactions from becoming synchronous-ray DoS. */
public final class InteractionTokenBucket {
    private final int capacity;
    private final int refillPerTick;
    private int tokens;
    private long lastRefillTick;

    public InteractionTokenBucket(int capacity, int refillPerTick) {
        if (capacity <= 0 || refillPerTick < 0) {
            throw new IllegalArgumentException("invalid token bucket limits");
        }
        this.capacity = capacity;
        this.refillPerTick = refillPerTick;
        this.tokens = capacity;
    }

    public synchronized boolean tryConsume(int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (tokens < amount) {
            return false;
        }
        tokens -= amount;
        return true;
    }

    public synchronized void refillThrough(long tick) {
        if (tick < lastRefillTick) {
            throw new IllegalArgumentException("tick must be monotonic");
        }
        long elapsed = tick - lastRefillTick;
        if (elapsed == 0L || refillPerTick == 0) {
            lastRefillTick = tick;
            return;
        }
        long tokensNeeded = capacity - (long) tokens;
        if (elapsed >= (tokensNeeded + refillPerTick - 1L) / refillPerTick) {
            tokens = capacity;
        } else {
            tokens += Math.toIntExact(elapsed * refillPerTick);
        }
        lastRefillTick = tick;
    }

    public synchronized int tokens() {
        return tokens;
    }
}
