package dev.openantiesp.paper.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Parses the deliberately small public configuration surface. */
public final class OpenAntiEspConfig {
    private OpenAntiEspConfig() {
    }

    public static List<ProtectionSettings> parse(FileConfiguration config) {
        int minY = config.getInt("protection.min-y", -64);
        int maxY = config.getInt("protection.max-y", 16);
        String below = config.getString("replacement.below-zero", "DEEPSLATE");
        String above = config.getString("replacement.above-zero", "STONE");
        int nearRadius = config.getInt("visibility.near-player-radius", 4);
        int viewerCache = config.getInt("resource-limits.per-viewer-cache-mib", 32);
        boolean metrics = config.getBoolean("debug.metrics", false);

        ConfigurationSection worlds = config.getConfigurationSection("worlds");
        if (worlds == null) {
            throw new IllegalArgumentException("missing worlds configuration section");
        }

        List<ProtectionSettings> result = new ArrayList<>();
        for (Map.Entry<String, Object> entry : worlds.getValues(false).entrySet()) {
            if (!(entry.getValue() instanceof ConfigurationSection section)) {
                continue;
            }
            if (!section.getBoolean("enabled", false)) {
                continue;
            }
            result.add(new ProtectionSettings(
                    entry.getKey(), minY, maxY, below, above, nearRadius,
                    viewerCache, metrics));
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("at least one world must be enabled");
        }
        return List.copyOf(result);
    }
}
