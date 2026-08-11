package dev.openantiesp.paper;

import dev.openantiesp.paper.config.OpenAntiEspConfig;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.nativebridge.NativeAdapterLoader;
import dev.openantiesp.paper.diagnostics.PacketMetrics;
import dev.openantiesp.paper.packet.PresentationBoundaryListener;
import dev.openantiesp.paper.runtime.RuntimeGate;
import dev.openantiesp.paper.runtime.ProtectionRuntime;
import dev.openantiesp.paper.viewer.ViewerRegistry;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/** Paper bootstrap. Security-critical initialization fails the server closed. */
public final class OpenAntiEspPlugin extends JavaPlugin {
    private NativeAdapter nativeAdapter;
    private List<ProtectionSettings> protectedWorlds = List.of();
    private ViewerRegistry viewerRegistry;
    private PresentationBoundaryListener packetBoundary;
    private ProtectionRuntime protectionRuntime;
    private PacketMetrics metrics;

    @Override
    public void onLoad() {
        saveDefaultConfig();
    }

    @Override
    public void onEnable() {
        try {
            RuntimeGate.verifyPlatform();
            protectedWorlds = OpenAntiEspConfig.parse(getConfig());
            RuntimeGate.verifyWorlds(protectedWorlds);
            nativeAdapter = NativeAdapterLoader.load(Bukkit.getMinecraftVersion());

            ProtectionSettings first = protectedWorlds.getFirst();
            nativeAdapter.selfTest(
                    RuntimeGate.replacement(first.belowZeroReplacement()),
                    RuntimeGate.replacement(first.aboveZeroReplacement()));

            metrics = new PacketMetrics();
            viewerRegistry = new ViewerRegistry(protectedWorlds);
            getServer().getPluginManager().registerEvents(viewerRegistry, this);
            protectionRuntime = new ProtectionRuntime(
                    this, viewerRegistry, nativeAdapter, protectedWorlds);
            protectionRuntime.start();
            java.util.Set<String> protectedWorldNames = protectedWorlds.stream()
                    .map(ProtectionSettings::worldName)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            for (org.bukkit.entity.Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
                if (protectedWorldNames.contains(player.getWorld().getName())) {
                    // A hot reload cannot retract world data already delivered by
                    // the old/no boundary. Reconnect is the only proof-safe reset.
                    player.kick(net.kyori.adventure.text.Component.text(
                            "OpenAntiESP was loaded; reconnect to receive a protected world view."));
                }
            }
            packetBoundary = new PresentationBoundaryListener(
                    this, viewerRegistry, metrics, protectionRuntime);
            packetBoundary.register();
            getLogger().info("Loaded certified native adapter for " + nativeAdapter.minecraftVersion());
        } catch (Throwable failure) {
            getLogger().severe("OpenAntiESP cannot guarantee protection and will stop the server: " + failure.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            Bukkit.shutdown();
        }
    }

    @Override
    public void onDisable() {
        // Keep the final packet boundary installed while disconnecting live
        // protected viewers. Otherwise a PlugMan/admin disable would leave
        // disclosed client state alive and let subsequent raw world packets
        // bypass filtering on a server that continues running.
        if (packetBoundary != null && !Bukkit.isStopping()) {
            java.util.Set<String> protectedWorldNames = protectedWorlds.stream()
                    .map(ProtectionSettings::worldName)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            for (org.bukkit.entity.Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
                if (protectedWorldNames.contains(player.getWorld().getName())) {
                    player.kick(net.kyori.adventure.text.Component.text(
                            "OpenAntiESP was disabled; reconnect only after protection is active."));
                }
            }
        }
        if (viewerRegistry != null) {
            if (protectionRuntime != null) {
                protectionRuntime.close();
                protectionRuntime = null;
            }
            viewerRegistry.close();
            viewerRegistry = null;
        }
        if (packetBoundary != null) {
            packetBoundary.unregister();
            packetBoundary = null;
        }
        metrics = null;
        protectedWorlds = List.of();
        nativeAdapter = null;
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            String adapter = nativeAdapter == null ? "inactive" : nativeAdapter.minecraftVersion();
            sender.sendMessage("OpenAntiESP: " + adapter + ", protected worlds="
                    + protectedWorlds.stream().map(ProtectionSettings::worldName).toList());
            return true;
        }
        if (args[0].equalsIgnoreCase("metrics") && metrics != null) {
            sender.sendMessage("packets: chunks=" + metrics.chunksSeen.sum()
                    + "/" + metrics.chunksRewritten.sum()
                    + ", sections-hidden=" + metrics.sectionsHidden.sum()
                    + ", block-updates-suppressed=" + metrics.blockUpdatesSuppressed.sum()
                    + ", block-entities-suppressed=" + metrics.blockEntitiesSuppressed.sum()
                    + ", light-rewrites=" + metrics.lightPacketsRewritten.sum()
                    + ", fatal=" + metrics.fatalPacketFailures.sum());
            if (protectionRuntime != null) {
                protectionRuntime.snapshotStatistics().forEach((world, snapshot) ->
                        sender.sendMessage("geometry[" + world + "]: queued="
                                + snapshot.queuedSections()
                                + ", captured=" + snapshot.capturesPublished()
                                + ", unavailable=" + snapshot.capturesUnavailable()));
            }
            return true;
        }
        return false;
    }

    @Override
    public java.util.List<String> onTabComplete(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String alias,
            String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(java.util.Locale.ROOT);
        return java.util.stream.Stream.of("status", "metrics")
                .filter(candidate -> candidate.startsWith(prefix))
                .toList();
    }
}
