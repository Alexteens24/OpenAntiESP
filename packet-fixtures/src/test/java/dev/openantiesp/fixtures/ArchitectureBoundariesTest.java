package dev.openantiesp.fixtures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class ArchitectureBoundariesTest {
    private static final Set<String> NMS_MODULES = Set.of("nms-1_21_11", "nms-26_2");
    private static final List<String> NATIVE_REFERENCES = List.of(
            "net.minecraft.",
            "net/minecraft/",
            "org.bukkit.craftbukkit.",
            "org/bukkit/craftbukkit/"
    );
    private static final List<String> CORE_PLATFORM_REFERENCES = List.of(
            "org.bukkit.",
            "org/bukkit/",
            "com.github.retrooper.packetevents.",
            "com/github/retrooper/packetevents/",
            "io.github.retrooper.packetevents.",
            "io/github/retrooper/packetevents/"
    );

    @Test
    void nativeReferencesAreConfinedToVersionedAdapterModules() throws IOException {
        Path repository = findRepositoryRoot();
        List<String> violations = new ArrayList<>();

        for (Path module : topLevelModules(repository)) {
            if (NMS_MODULES.contains(module.getFileName().toString())) {
                continue;
            }
            scanTree(module.resolve("src/main/java"), NATIVE_REFERENCES, violations);
            scanTree(module.resolve("build/classes/java/main"), NATIVE_REFERENCES, violations);
        }

        assertTrue(violations.isEmpty(), () -> "Native server references escaped NMS adapters:\n"
                + String.join("\n", violations));
    }

    @Test
    void coreHasNoBukkitOrPacketEventsDependency() throws IOException {
        Path repository = findRepositoryRoot();
        List<String> violations = new ArrayList<>();

        scanTree(repository.resolve("core/src/main/java"), CORE_PLATFORM_REFERENCES, violations);
        scanTree(repository.resolve("core/build/classes/java/main"), CORE_PLATFORM_REFERENCES, violations);

        assertTrue(violations.isEmpty(), () -> "Core contains platform references:\n"
                + String.join("\n", violations));
    }

    private static List<Path> topLevelModules(Path repository) throws IOException {
        try (Stream<Path> children = Files.list(repository)) {
            return children
                    .filter(Files::isDirectory)
                    .filter(path -> Files.isDirectory(path.resolve("src/main")))
                    .toList();
        }
    }

    private static void scanTree(Path root, List<String> forbidden, List<String> violations)
            throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(file, StandardCharsets.ISO_8859_1);
                for (String token : forbidden) {
                    if (content.contains(token)) {
                        violations.add(file + " contains " + token);
                    }
                }
            }
        }
    }

    private static Path findRepositoryRoot() {
        Path cursor = Path.of("").toAbsolutePath().normalize();
        while (cursor != null && !Files.isRegularFile(cursor.resolve("settings.gradle.kts"))) {
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            throw new IllegalStateException("cannot locate repository root from "
                    + Path.of("").toAbsolutePath());
        }
        return cursor;
    }
}
