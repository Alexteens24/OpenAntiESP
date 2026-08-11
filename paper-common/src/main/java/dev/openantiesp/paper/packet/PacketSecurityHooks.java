package dev.openantiesp.paper.packet;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.openantiesp.paper.viewer.ViewerSession;
import java.util.UUID;

/**
 * Security-ordering bridge between the final packet boundary and the
 * authoritative/visibility runtime.
 *
 * <p>Every method may be invoked from a PacketEvents channel thread. Implementations
 * must only invalidate primitive/immutable state or enqueue bounded work; they must
 * never read Bukkit world state from these callbacks.</p>
 */
public interface PacketSecurityHooks {
    /** Invalidates authoritative geometry before an upstream block mutation is composed. */
    void beforeBlockMutation(ViewerSession session, int blockX, int blockY, int blockZ);

    /** Atomically invalidates one complete multi-block-change section and its shape halo. */
    void beforeSectionMutation(
            ViewerSession session, int chunkX, int sectionY, int chunkZ);

    /** Ensures a first-viewer chunk has a fresh authoritative audit before proof work succeeds. */
    void beforeChunkPresentation(ViewerSession session, int chunkX, int chunkZ);

    /** Starts proof work after the initial all-masked chunk generation is committed. */
    void chunkPresented(
            UUID viewerId,
            ViewerSession session,
            int chunkX,
            int chunkZ,
            long clientChunkGeneration);

    /** Drops scheduler identity for a client chunk generation that is no longer reachable. */
    void chunkForgotten(UUID viewerId, ViewerSession session, long chunkKey);

    /** Gives a denied interaction a bounded, high-priority proof attempt. */
    void requestPreciseVisibility(UUID viewerId, ViewerSession session, Vector3i position);

    /**
     * True only while a previously delivered block still has a live positive proof.
     * This is used for incremental activity/BE packets and inbound interaction guards.
     */
    boolean hasCurrentDisclosure(ViewerSession session, Vector3i position);
}
