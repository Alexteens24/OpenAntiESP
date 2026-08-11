package dev.openantiesp.core.scheduler;

/** Lower rank is scheduled first; queue pressure discards the highest rank/farthest task. */
public enum WorkPriority {
    INTERACTION(0),
    NEAR_PLAYER(1),
    RECENT_MUTATION(2),
    NEW_CHUNK(3),
    DISTANT(4);

    private final int rank;

    WorkPriority(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }
}
