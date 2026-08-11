package dev.openantiesp.paper.nativebridge;

import org.bukkit.Material;
import org.bukkit.World;

/**
 * Version-specific native entry point. Implementations must not expose NMS
 * values through this interface.
 */
public interface NativeAdapter {
    String minecraftVersion();

    void selfTest(Material belowZeroReplacement, Material aboveZeroReplacement);

    /**
     * Captures one section without initiating a chunk load. This method is deliberately synchronous:
     * callers must invoke it from the owner of every chunk intersecting the section's one-block halo.
     */
    SectionCaptureResult captureSection(
            World world,
            int chunkX,
            int sectionY,
            int chunkZ,
            long sectionRevision);

    /** Performs the final owner-thread revision and native block-state check before disclosure. */
    DisclosureValidationResult validateGrant(DisclosureValidationRequest request);
}
