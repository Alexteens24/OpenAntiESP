package dev.openantiesp.distribution;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class ShadedArtifactSecurityTest {
    private static final List<String> PROVIDED_PREFIXES = List.of(
            "net/minecraft/",
            "org/bukkit/",
            "io/papermc/",
            "com/destroystokyo/paper/",
            "com/github/retrooper/packetevents/",
            "io/github/retrooper/packetevents/"
    );

    @Test
    void exactProductionJarContainsOnlyItsNativeAdapterAndNoProvidedClasses() throws IOException {
        Path jarPath = locateShadedJar();
        String expectedAdapter = requiredProperty("openantiesp.expectedAdapter");
        String forbiddenAdapter = requiredProperty("openantiesp.forbiddenAdapter");
        String expectedApiVersion = requiredProperty("openantiesp.expectedApiVersion");
        int expectedAdapterClassMajor = Integer.parseInt(
                requiredProperty("openantiesp.expectedAdapterClassMajor"));
        String expectedPaperBuild = requiredProperty("openantiesp.expectedPaperBuild");
        String expectedMinimumJava = requiredProperty("openantiesp.expectedMinimumJava");
        String expectedAdapterId = requiredProperty("openantiesp.expectedAdapterId");
        List<String> forbiddenEntries = new ArrayList<>();
        boolean pluginDescriptorFound = false;
        boolean expectedAdapterFound = false;
        boolean forbiddenAdapterFound = false;

        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.equals("plugin.yml")) {
                    pluginDescriptorFound = true;
                }
                if (name.equals(expectedAdapter)) {
                    expectedAdapterFound = true;
                }
                if (name.equals(forbiddenAdapter)) {
                    forbiddenAdapterFound = true;
                }
                for (String prefix : PROVIDED_PREFIXES) {
                    if (name.startsWith(prefix)) {
                        forbiddenEntries.add(name);
                    }
                }
            }

            JarEntry descriptor = jar.getJarEntry("plugin.yml");
            assertNotNull(descriptor, "the production jar must contain plugin.yml at its root");
            String pluginYml = new String(jar.getInputStream(descriptor).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(pluginYml.contains("${version}"), "plugin.yml version was not expanded");
            assertFalse(pluginYml.contains("${apiVersion}"), "plugin.yml api-version was not expanded");
            assertTrue(pluginYml.contains("main: dev.openantiesp.paper.OpenAntiEspPlugin"));
            assertTrue(pluginYml.contains("api-version: '" + expectedApiVersion + "'"));

            JarEntry runtimeMetadata = jar.getJarEntry("META-INF/openantiesp/runtime.properties");
            assertNotNull(runtimeMetadata, "exact runtime certification metadata is missing");
            String certification = new String(
                    jar.getInputStream(runtimeMetadata).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(certification.contains("${"), "runtime metadata was not expanded");
            assertTrue(certification.contains("minecraft-version=" + expectedApiVersion));
            assertTrue(certification.contains("paper-build=" + expectedPaperBuild));
            assertTrue(certification.contains("minimum-java=" + expectedMinimumJava));
            assertTrue(certification.contains("adapter-id=" + expectedAdapterId));
            assertTrue(certification.contains("mappings-namespace=mojang"));

            assertTrue(expectedAdapterFound, "exact native adapter is missing: " + expectedAdapter);
            assertFalse(forbiddenAdapterFound, "cross-version native adapter leaked into artifact: "
                    + forbiddenAdapter);
            assertClassMajor(jar, expectedAdapter, expectedAdapterClassMajor);
            assertClassMajor(jar,
                    "dev/openantiesp/core/visibility/VisibilityResult.class", 65);
            assertClassMajor(jar,
                    "dev/openantiesp/paper/OpenAntiEspPlugin.class", 65);
            assertTrue("mojang".equals(jar.getManifest().getMainAttributes()
                    .getValue("paperweight-mappings-namespace")),
                    "artifact must opt into Paper's Mojang production namespace");
        }

        assertTrue(pluginDescriptorFound, "the production jar must contain plugin.yml");
        assertTrue(forbiddenEntries.isEmpty(), () -> "provided platform classes were shaded into "
                + jarPath + ":\n" + String.join("\n", forbiddenEntries));
    }

    private static void assertClassMajor(JarFile jar, String entryName, int expectedMajor)
            throws IOException {
        JarEntry entry = jar.getJarEntry(entryName);
        assertNotNull(entry, "missing class entry " + entryName);
        try (InputStream input = jar.getInputStream(entry)) {
            byte[] header = input.readNBytes(8);
            assertTrue(header.length == 8, "truncated class entry " + entryName);
            int major = ((header[6] & 0xff) << 8) | (header[7] & 0xff);
            assertTrue(major == expectedMajor,
                    () -> entryName + " has class major " + major + ", expected " + expectedMajor);
        }
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name);
        assertNotNull(value, "missing test system property " + name);
        assertFalse(value.isBlank(), "blank test system property " + name);
        return value;
    }

    private static Path locateShadedJar() throws IOException {
        String configured = System.getProperty("openantiesp.shadedJar");
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured).toAbsolutePath().normalize();
            assertTrue(Files.isRegularFile(path), "configured shaded jar does not exist: " + path);
            return path;
        }

        Path libs = Path.of("build", "libs").toAbsolutePath().normalize();
        if (Files.isDirectory(libs)) {
            try (Stream<Path> files = Files.list(libs)) {
                List<Path> candidates = files
                        .filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().startsWith("OpenAntiESP-"))
                        .filter(path -> path.getFileName().toString().endsWith(".jar"))
                        .toList();
                assertFalse(candidates.isEmpty(), "no shaded OpenAntiESP jar found in " + libs);
                assertTrue(candidates.size() == 1, "expected one shaded jar, found " + candidates);
                return candidates.getFirst();
            }
        }
        throw new AssertionError("no shaded jar configured; make distribution:test depend on shadowJar "
                + "and set -Dopenantiesp.shadedJar=<archive path>");
    }
}
