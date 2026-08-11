package dev.openantiesp.paper.viewer;

import dev.openantiesp.core.viewer.ViewerState;
import dev.openantiesp.paper.config.ProtectionSettings;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Publishes lifecycle snapshots for the packet boundary. Bukkit world access is
 * confined to lifecycle callbacks; packet callbacks consume cached metadata.
 */
public final class ViewerRegistry implements Listener {
    private final Map<String, ProtectionSettings> protections;
    private final ConcurrentHashMap<UUID, ViewerSession> sessions = new ConcurrentHashMap<>();

    public ViewerRegistry(List<ProtectionSettings> protections) {
        Map<String, ProtectionSettings> byWorld = new HashMap<>();
        for (ProtectionSettings protection : protections) {
            if (byWorld.put(protection.worldName(), protection) != null) {
                throw new IllegalArgumentException("duplicate world configuration: " + protection.worldName());
            }
        }
        this.protections = Map.copyOf(byWorld);
    }

    public Optional<ViewerSession> session(UUID playerId) {
        return Optional.ofNullable(sessions.get(playerId));
    }

    /** Used on plugin reload, after listeners are registered. */
    public void track(Player player) {
        install(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        install(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || from.getWorld() != to.getWorld()) {
            return;
        }
        ViewerSession session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null) {
            session.state().teleported();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChanged(PlayerChangedWorldEvent event) {
        remove(event.getPlayer().getUniqueId());
        install(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        remove(event.getPlayer().getUniqueId());
    }

    public void close() {
        for (UUID playerId : sessions.keySet()) {
            remove(playerId);
        }
    }

    private void install(Player player) {
        World world = player.getWorld();
        ProtectionSettings protection = protections.get(world.getName());
        if (protection == null) {
            return;
        }
        long limitBytes = Math.multiplyExact((long) protection.perViewerCacheMiB(), 1024L * 1024L);
        ViewerState state = new ViewerState(player.getUniqueId(), world.getKey().asString(), limitBytes);
        ViewerSession session = new ViewerSession(state, protection, world.getMinHeight(), world.getMaxHeight());
        ViewerSession old = sessions.put(player.getUniqueId(), session);
        if (old != null) {
            old.state().disconnect();
            old.clearPresentation();
        }
    }

    private void remove(UUID playerId) {
        ViewerSession removed = sessions.remove(playerId);
        if (removed != null) {
            removed.state().disconnect();
            removed.clearPresentation();
        }
    }

}
