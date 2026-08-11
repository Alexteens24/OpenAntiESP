package dev.openantiesp.paper.transition;

import org.bukkit.entity.Player;

/**
 * Handles a transition failure where keeping the client connected cannot be proven safe.
 * Implementations may be invoked on the player's connection event loop and must not access
 * Bukkit/NMS world state there.
 */
@FunctionalInterface
public interface TransitionFailureHandler {
    void failClosed(Player player, String reason, RuntimeException failure);
}
