package dev.openantiesp.paper.diagnostics;

import java.util.concurrent.atomic.LongAdder;

/** Allocation-free counters used by the packet boundary. */
public final class PacketMetrics {
    public final LongAdder chunksSeen = new LongAdder();
    public final LongAdder chunksRewritten = new LongAdder();
    public final LongAdder sectionsHidden = new LongAdder();
    public final LongAdder blockUpdatesSuppressed = new LongAdder();
    public final LongAdder blockEntitiesSuppressed = new LongAdder();
    public final LongAdder activityPacketsSuppressed = new LongAdder();
    public final LongAdder lightPacketsRewritten = new LongAdder();
    public final LongAdder fatalPacketFailures = new LongAdder();
    public final LongAdder chunkRewriteTimeNanos = new LongAdder();
}
