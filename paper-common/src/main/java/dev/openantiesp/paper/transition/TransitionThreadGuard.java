package dev.openantiesp.paper.transition;

import org.bukkit.World;

/** Verifies the current thread owns both the server tick and target chunk. */
@FunctionalInterface
public interface TransitionThreadGuard {
    boolean isOwnerThread(World world, int chunkX, int chunkZ);
}
