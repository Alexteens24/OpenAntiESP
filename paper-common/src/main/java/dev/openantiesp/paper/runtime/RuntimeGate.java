package dev.openantiesp.paper.runtime;

import com.github.retrooper.packetevents.PacketEvents;
import dev.openantiesp.paper.config.ProtectionSettings;
import io.papermc.paper.ServerBuildInfo;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.io.IOException;
import java.io.InputStream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

/** Fail-closed runtime and world compatibility checks. */
public final class RuntimeGate {
    public static final String REQUIRED_PACKET_EVENTS_VERSION = "2.13.0";

    private RuntimeGate() {
    }

    public static void verifyPlatform() {
        RuntimeCertification certification = runtimeCertification();
        ServerBuildInfo buildInfo = ServerBuildInfo.buildInfo();
        if (!buildInfo.brandId().equals(ServerBuildInfo.BRAND_PAPER_ID)) {
            throw new IllegalStateException("OpenAntiESP V1 supports exact Paper only, found "
                    + buildInfo.brandId());
        }
        String minecraftVersion = buildInfo.minecraftVersionId();
        if (!minecraftVersion.equals(certification.minecraftVersion())) {
            throw new IllegalStateException("wrong OpenAntiESP artifact: this jar is certified for "
                    + certification.minecraftVersion() + " but the server is " + minecraftVersion);
        }
        int requiredJava = certification.minimumJava();
        if (Runtime.version().feature() < requiredJava) {
            throw new IllegalStateException("OpenAntiESP for " + minecraftVersion
                    + " requires Java " + requiredJava + " or newer");
        }
        int expectedBuild = certification.paperBuild();
        int actualBuild = buildInfo.buildNumber().orElseThrow(
                () -> new IllegalStateException("Paper build number is unavailable"));
        if (actualBuild != expectedBuild) {
            throw new IllegalStateException("uncertified Paper build " + actualBuild + " for "
                    + minecraftVersion + "; expected exact build " + expectedBuild);
        }
        String packetEventsVersion = PacketEvents.getAPI().getVersion().toString();
        if (!packetEventsVersion.equals(REQUIRED_PACKET_EVENTS_VERSION)) {
            throw new IllegalStateException(
                    "PacketEvents " + REQUIRED_PACKET_EVENTS_VERSION + " is required, found " + packetEventsVersion);
        }
    }

    public static void verifyWorlds(List<ProtectionSettings> settings) {
        for (ProtectionSettings worldSettings : settings) {
            World world = Bukkit.getWorld(worldSettings.worldName());
            if (world == null) {
                throw new IllegalStateException("configured world is not loaded: " + worldSettings.worldName());
            }
            if (world.getEnvironment() != World.Environment.NORMAL) {
                throw new IllegalStateException("only the vanilla Overworld environment is supported: " + world.getName());
            }
            if (!world.getKey().equals(NamespacedKey.minecraft("overworld"))) {
                throw new IllegalStateException("only minecraft:overworld is supported: " + world.getKey());
            }
            if (world.getGenerator() != null) {
                throw new IllegalStateException("custom chunk generators are not supported: " + world.getName());
            }
            if (worldSettings.minY() < world.getMinHeight() || worldSettings.maxY() > world.getMaxHeight()) {
                throw new IllegalStateException("protection range is outside world height for " + world.getName());
            }
            replacement(worldSettings.belowZeroReplacement());
            replacement(worldSettings.aboveZeroReplacement());
        }
    }

    public static Material replacement(String name) {
        Material material = Material.matchMaterial(name.toUpperCase(Locale.ROOT));
        if (material == null || !material.isBlock() || !material.isOccluding() || material.hasGravity()) {
            throw new IllegalStateException(
                    "replacement must be a non-falling occluding block, found " + name);
        }
        return material;
    }

    private static RuntimeCertification runtimeCertification() {
        Properties properties = new Properties();
        try (InputStream input = RuntimeGate.class.getClassLoader().getResourceAsStream(
                "META-INF/openantiesp/runtime.properties")) {
            if (input == null) {
                throw new IllegalStateException("missing exact runtime certification metadata");
            }
            properties.load(input);
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read runtime certification metadata", failure);
        }
        String minecraftVersion = requireProperty(properties, "minecraft-version");
        String adapterId = requireProperty(properties, "adapter-id");
        String mappingsNamespace = requireProperty(properties, "mappings-namespace");
        if (!mappingsNamespace.equals("mojang")) {
            throw new IllegalStateException("unsupported mappings namespace " + mappingsNamespace);
        }
        try {
            return new RuntimeCertification(
                    minecraftVersion,
                    Integer.parseInt(requireProperty(properties, "paper-build")),
                    Integer.parseInt(requireProperty(properties, "minimum-java")),
                    adapterId);
        } catch (NumberFormatException invalidNumber) {
            throw new IllegalStateException("invalid runtime certification metadata", invalidNumber);
        }
    }

    private static String requireProperty(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("missing runtime certification field " + key);
        }
        return value.trim();
    }

    private record RuntimeCertification(
            String minecraftVersion,
            int paperBuild,
            int minimumJava,
            String adapterId) {
        private RuntimeCertification {
            if (paperBuild < 1 || minimumJava < 21 || adapterId.isBlank()) {
                throw new IllegalStateException("invalid exact runtime certification values");
            }
        }
    }
}
