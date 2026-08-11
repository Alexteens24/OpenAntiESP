package dev.openantiesp.paper.runtime;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.DisclosureGrant;
import dev.openantiesp.core.viewer.ViewerChunkState;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import dev.openantiesp.core.viewer.ViewerSectionState;
import dev.openantiesp.core.visibility.CellDisclosureGrant;
import dev.openantiesp.paper.authoritative.AuthoritativeSnapshotService;
import dev.openantiesp.paper.authoritative.GeometryInvalidationListener;
import dev.openantiesp.paper.authoritative.SnapshotBudget;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.packet.PacketSecurityHooks;
import dev.openantiesp.paper.transition.PacketTransitionGateway;
import dev.openantiesp.paper.viewer.ViewerRegistry;
import dev.openantiesp.paper.viewer.ViewerSession;
import dev.openantiesp.paper.visibility.ViewerEye;
import dev.openantiesp.paper.visibility.VisibilityCoordinator;
import dev.openantiesp.paper.visibility.VisibilityCoordinatorSettings;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPoseChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Wires one proof scheduler and authoritative snapshot service per protected
 * world while presenting a single thread-safe hook to the packet boundary.
 */
public final class ProtectionRuntime implements PacketSecurityHooks, Listener, AutoCloseable {
    private final Plugin plugin;
    private final ViewerRegistry viewers;
    private final Map<String, WorldRuntime> byWorldName;
    private final Map<String, WorldRuntime> byWorldKey;
    private final Map<UUID, ViewerEye> sampledEyes = new HashMap<>();
    private BukkitTask tickTask;
    private long serverTick;
    private boolean started;

    public ProtectionRuntime(
            Plugin plugin,
            ViewerRegistry viewers,
            NativeAdapter nativeAdapter,
            List<ProtectionSettings> protections) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.viewers = Objects.requireNonNull(viewers, "viewers");
        Objects.requireNonNull(nativeAdapter, "nativeAdapter");
        Objects.requireNonNull(protections, "protections");

        Map<String, WorldRuntime> names = new HashMap<>();
        Map<String, WorldRuntime> keys = new HashMap<>();
        for (ProtectionSettings protection : protections) {
            World world = Objects.requireNonNull(
                    Bukkit.getWorld(protection.worldName()),
                    "protected world " + protection.worldName());
            AuthoritativeSnapshotService authoritative = new AuthoritativeSnapshotService(
                    plugin, world, nativeAdapter, SnapshotBudget.conservativeDefault());
            WorldRuntime runtime = new WorldRuntime(world, protection, authoritative);
            PacketTransitionGateway transitions = new PacketTransitionGateway(
                    viewers,
                    nativeAdapter,
                    (requestedWorldKey, operation) -> {
                        if (!runtime.worldKey.equals(requestedWorldKey)) {
                            throw new IllegalArgumentException("transition requested the wrong protected world");
                        }
                        return authoritative.repository().linearizedRead(operation::execute);
                    });
            VisibilityCoordinator visibility = new VisibilityCoordinator(
                    viewers,
                    authoritative::lookup,
                    transitions,
                    VisibilityCoordinatorSettings.v1Defaults());
            transitions.bindCoordinator(visibility);
            runtime.visibility = visibility;
            runtime.transitions = transitions;
            authoritative.addInvalidationListener(runtime);
            if (names.put(protection.worldName(), runtime) != null
                    || keys.put(runtime.worldKey, runtime) != null) {
                throw new IllegalArgumentException("duplicate protected world runtime");
            }
        }
        byWorldName = Map.copyOf(names);
        byWorldKey = Map.copyOf(keys);
    }

    public void start() {
        requirePrimaryThread("start");
        if (started) {
            throw new IllegalStateException("protection runtime is already started");
        }
        started = true;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        try {
            for (WorldRuntime runtime : byWorldKey.values()) {
                runtime.visibility.start();
                runtime.authoritative.start();
            }
            tickTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    @Override
    public void beforeBlockMutation(
            ViewerSession session,
            int blockX,
            int blockY,
            int blockZ) {
        WorldRuntime runtime = runtime(session);
        if (runtime != null) {
            runtime.authoritative.markDirtyBlock(blockX, blockY, blockZ);
        }
    }

    @Override
    public void beforeSectionMutation(
            ViewerSession session,
            int chunkX,
            int sectionY,
            int chunkZ) {
        WorldRuntime runtime = runtime(session);
        if (runtime != null) {
            runtime.authoritative.markDirtySection(chunkX, sectionY, chunkZ);
        }
    }

    @Override
    public void beforeChunkPresentation(ViewerSession session, int chunkX, int chunkZ) {
        WorldRuntime runtime = runtime(session);
        if (runtime != null) {
            // Every full presentation is an authoritative audit signal. In
            // particular, a resend may be the only observable consequence of
            // a bulk/API/NMS mutation that emitted no Bukkit block event. The
            // repository coalesces sections that are already DIRTY; lifetime
            // viewer-watcher deduplication is unsafe because it would trust
            // old geometry on the second CHUNK_DATA for the same viewer.
            runtime.authoritative.markDirtyChunk(chunkX, chunkZ);
        }
    }

    @Override
    public void chunkPresented(
            UUID viewerId,
            ViewerSession session,
            int chunkX,
            int chunkZ,
            long clientChunkGeneration) {
        runOwnerThread(() -> {
            WorldRuntime runtime = runtime(session);
            Player player = Bukkit.getPlayer(viewerId);
            if (runtime == null || player == null || !player.isOnline()
                    || player.getWorld() != runtime.world) {
                return;
            }
            long chunkKey = CoordinatePacker.chunkKey(chunkX, chunkZ);
            Optional<ViewerChunkState> liveChunk = session.state().chunk(chunkKey);
            if (liveChunk.isEmpty() || liveChunk.get().generation() != clientChunkGeneration) {
                return;
            }
            ViewerEye currentEye = sampleViewerEye(player, session, runtime);
            runtime.visibility.chunkPresented(
                    viewerId,
                    chunkX,
                    chunkZ,
                    clientChunkGeneration,
                    currentEye);
        });
    }

    @Override
    public void chunkForgotten(UUID viewerId, ViewerSession session, long chunkKey) {
        WorldRuntime runtime = runtime(session);
        if (runtime != null) {
            runtime.visibility.chunkForgotten(viewerId, chunkKey);
        }
    }

    @Override
    public void requestPreciseVisibility(UUID viewerId, ViewerSession session, Vector3i position) {
        int blockX = position.getX();
        int blockY = position.getY();
        int blockZ = position.getZ();
        runOwnerThread(() -> {
            WorldRuntime runtime = runtime(session);
            Player player = Bukkit.getPlayer(viewerId);
            if (runtime == null || player == null || !player.isOnline()
                    || player.getWorld() != runtime.world) {
                return;
            }
            runtime.visibility.requestPreciseBlock(
                    viewerId,
                    eye(player),
                    blockX,
                    blockY,
                    blockZ);
        });
    }

    @Override
    public boolean hasCurrentDisclosure(ViewerSession session, Vector3i position) {
        if (!session.protection().protectsY(position.getY())) {
            return true;
        }
        WorldRuntime runtime = runtime(session);
        if (runtime == null) {
            return false;
        }
        // Global lock order is coordinator -> ViewerState -> geometry barrier.
        // Packet guards do not need the coordinator lock, but must preserve
        // the remaining order to avoid deadlocking a connection-thread commit.
        synchronized (session.state()) {
            return runtime.authoritative.repository().linearizedRead(
                    lookup -> hasCurrentDisclosureLinearized(session, position, lookup));
        }
    }

    private boolean hasCurrentDisclosureLinearized(
            ViewerSession session,
            Vector3i position,
            SectionLookup lookup) {
        long chunkKey = CoordinatePacker.chunkKey(
                Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
        Optional<ViewerChunkState> foundChunk = session.state().chunk(chunkKey);
        if (foundChunk.isEmpty()) {
            return false;
        }
        try {
            ViewerChunkState chunk = foundChunk.get();
            int sectionY = Math.floorDiv(position.getY(), 16);
            ViewerSectionState section = chunk.section(sectionY);
            int blockIndex = BlockIndex.fromWorld(position.getX(), position.getY(), position.getZ());
            int cellIndex = CellIndex.fromBlockIndex(blockIndex);
            long blockBit = 1L << CellIndex.blockBit(blockIndex);
            if ((section.delivered().disclosedMask(cellIndex) & blockBit) == 0L) {
                return false;
            }
            DisclosureGrant raw = section.desired().grant(cellIndex);
            if (!(raw instanceof CellDisclosureGrant grant) || !grant.permits(blockIndex)) {
                return false;
            }
            ViewerEpochSnapshot epochs = session.state().epochs();
            return grant.epochsMatch(epochs, chunk.generation())
                    && grant.readSet().isCurrent(lookup);
        } catch (IndexOutOfBoundsException outsideProtection) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent
                || event.getTo() == null
                || !positionChanged(event.getFrom(), event.getTo())) {
            return;
        }
        viewers.session(event.getPlayer().getUniqueId()).ifPresent(
                session -> session.state().eyeMoved());
        refreshViewer(event.getPlayer(), event.getTo());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPoseChanged(EntityPoseChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        viewers.session(player.getUniqueId()).ifPresent(
                session -> session.state().eyeMoved());
        sampledEyes.remove(player.getUniqueId());
        // The old proof is already revoked. Defer recomputation until Paper
        // exposes the post-pose eye height.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (started && player.isOnline()) {
                refreshViewer(player, player.getLocation());
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getTo() != null) {
            refreshViewer(event.getPlayer(), event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChanged(PlayerChangedWorldEvent event) {
        UUID viewerId = event.getPlayer().getUniqueId();
        sampledEyes.remove(viewerId);
        for (WorldRuntime runtime : byWorldKey.values()) {
            runtime.visibility.viewerForgotten(viewerId);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID viewerId = event.getPlayer().getUniqueId();
        sampledEyes.remove(viewerId);
        for (WorldRuntime runtime : byWorldKey.values()) {
            runtime.visibility.viewerForgotten(viewerId);
        }
    }

    public Map<String, AuthoritativeSnapshotService.SnapshotStatistics> snapshotStatistics() {
        Map<String, AuthoritativeSnapshotService.SnapshotStatistics> result = new HashMap<>();
        for (Map.Entry<String, WorldRuntime> entry : byWorldName.entrySet()) {
            result.put(entry.getKey(), entry.getValue().authoritative.statistics());
        }
        return Map.copyOf(result);
    }

    private void refreshViewer(Player player, Location feet) {
        viewers.session(player.getUniqueId()).ifPresent(session -> {
            WorldRuntime runtime = runtime(session);
            if (runtime != null && feet.getWorld() == runtime.world) {
                ViewerEye currentEye = eye(feet, player.getEyeHeight());
                sampledEyes.put(player.getUniqueId(), currentEye);
                runtime.visibility.viewerMoved(
                        player.getUniqueId(), currentEye);
            }
        });
    }

    private void tick() {
        requirePrimaryThread("visibility tick");
        serverTick = Math.incrementExact(serverTick);
        sampleAllViewerEyes();
        for (WorldRuntime runtime : byWorldKey.values()) {
            if (runtime.worldInvalidated.getAndSet(false)) {
                for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
                    if (player.getWorld() == runtime.world) {
                        player.kick(net.kyori.adventure.text.Component.text(
                                "Protected world geometry became unavailable."));
                    }
                }
            }
            if (runtime.geometryInvalidated.getAndSet(false)) {
                runtime.visibility.geometryDirty(
                        runtime.worldKey, runtime.lastInvalidatedSection.get());
            }
            runtime.visibility.tick(serverTick);
            if (runtime.geometryPublished.getAndSet(false)) {
                runtime.visibility.geometryAvailable(
                        runtime.worldKey, runtime.lastPublishedSection.get());
            }
        }
    }

    /**
     * PlayerMoveEvent does not cover every eye-origin change (notably mounted
     * passengers and direct server/plugin relocation). Sampling before the
     * proof pump revokes exact grants before any worker result is applied.
     */
    private void sampleAllViewerEyes() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            viewers.session(player.getUniqueId()).ifPresent(session -> {
                WorldRuntime runtime = runtime(session);
                if (runtime != null && player.getWorld() == runtime.world) {
                    sampleViewerEye(player, session, runtime);
                }
            });
        }
        sampledEyes.keySet().removeIf(viewerId -> {
            Player player = Bukkit.getPlayer(viewerId);
            return player == null || !player.isOnline();
        });
    }

    private ViewerEye sampleViewerEye(
            Player player,
            ViewerSession session,
            WorldRuntime runtime) {
        ViewerEye current = eye(player);
        ViewerEye previous = sampledEyes.put(player.getUniqueId(), current);
        if (previous != null && !sameEye(previous, current)) {
            session.state().eyeMoved();
            runtime.visibility.viewerMoved(player.getUniqueId(), current);
        }
        return current;
    }

    private WorldRuntime runtime(ViewerSession session) {
        WorldRuntime runtime = byWorldKey.get(session.state().worldKey());
        if (runtime == null || !runtime.protection.equals(session.protection())) {
            return null;
        }
        return runtime;
    }

    private static ViewerEye eye(Player player) {
        Location eye = player.getEyeLocation();
        return new ViewerEye(
                player.getWorld().getKey().asString(), eye.getX(), eye.getY(), eye.getZ());
    }

    private static ViewerEye eye(Location feet, double eyeHeight) {
        World world = Objects.requireNonNull(feet.getWorld(), "eye world");
        return new ViewerEye(
                world.getKey().asString(),
                feet.getX(),
                feet.getY() + eyeHeight,
                feet.getZ());
    }

    private void runOwnerThread(Runnable action) {
        if (!started) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (started) {
                    action.run();
                }
            });
        }
    }

    private static boolean positionChanged(Location from, Location to) {
        return from.getWorld() != to.getWorld()
                || Double.doubleToLongBits(from.getX()) != Double.doubleToLongBits(to.getX())
                || Double.doubleToLongBits(from.getY()) != Double.doubleToLongBits(to.getY())
                || Double.doubleToLongBits(from.getZ()) != Double.doubleToLongBits(to.getZ());
    }

    private static boolean sameEye(ViewerEye left, ViewerEye right) {
        return left.worldKey().equals(right.worldKey())
                && Double.doubleToLongBits(left.x()) == Double.doubleToLongBits(right.x())
                && Double.doubleToLongBits(left.y()) == Double.doubleToLongBits(right.y())
                && Double.doubleToLongBits(left.z()) == Double.doubleToLongBits(right.z());
    }

    @Override
    public void close() {
        requirePrimaryThread("close");
        if (!started) {
            return;
        }
        started = false;
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        HandlerList.unregisterAll(this);
        for (WorldRuntime runtime : byWorldKey.values()) {
            runtime.authoritative.stop();
            runtime.visibility.stop();
        }
        sampledEyes.clear();
    }

    private static void requirePrimaryThread(String operation) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException(operation + " must run on the classic Paper primary thread");
        }
    }

    private static final class WorldRuntime implements GeometryInvalidationListener {
        private final World world;
        private final String worldKey;
        private final ProtectionSettings protection;
        private final AuthoritativeSnapshotService authoritative;
        private final AtomicLong lastInvalidatedSection = new AtomicLong();
        private final AtomicLong lastPublishedSection = new AtomicLong();
        private final AtomicBoolean geometryInvalidated = new AtomicBoolean();
        private final AtomicBoolean geometryPublished = new AtomicBoolean();
        private final AtomicBoolean worldInvalidated = new AtomicBoolean();
        private VisibilityCoordinator visibility;
        @SuppressWarnings("unused")
        private PacketTransitionGateway transitions;

        private WorldRuntime(
                World world,
                ProtectionSettings protection,
                AuthoritativeSnapshotService authoritative) {
            this.world = world;
            this.worldKey = world.getKey().asString();
            this.protection = protection;
            this.authoritative = authoritative;
        }

        @Override
        public void onSectionInvalidated(long sectionKey, long geometryEpoch) {
            lastInvalidatedSection.set(sectionKey);
            geometryInvalidated.set(true);
        }

        @Override
        public void onSectionPublished(long sectionKey, long geometryEpoch) {
            // UNKNOWN caused by absent/dirty geometry must get another bounded
            // proof attempt even when the viewer remains stationary.
            lastPublishedSection.set(sectionKey);
            geometryPublished.set(true);
        }

        @Override
        public void onWorldInvalidated(long geometryEpoch) {
            lastInvalidatedSection.set(CoordinatePacker.sectionKey(
                    0, protection.firstProtectedSectionY(), 0));
            geometryInvalidated.set(true);
            geometryPublished.set(false);
            worldInvalidated.set(true);
        }

    }
}
