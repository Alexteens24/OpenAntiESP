package dev.openantiesp.paper.nativebridge;

import dev.openantiesp.core.spatial.BlockIndex;
import java.util.Objects;
import org.bukkit.World;

/**
 * Ephemeral inputs for the final native disclosure check. Implementations must not retain this object
 * because it intentionally contains the live Bukkit world needed for the synchronous read.
 */
public record DisclosureValidationRequest(
        World world,
        int chunkX,
        int sectionY,
        int chunkZ,
        int blockIndex,
        int expectedNativeStateId,
        long expectedSectionRevision,
        long currentSectionRevision) {
    public DisclosureValidationRequest {
        Objects.requireNonNull(world, "world");
        BlockIndex.requireIndex(blockIndex);
        if (expectedNativeStateId < 0) {
            throw new IllegalArgumentException("expectedNativeStateId must be non-negative");
        }
        if (expectedSectionRevision < 0L || currentSectionRevision < 0L) {
            throw new IllegalArgumentException("section revisions must be non-negative");
        }
    }
}
