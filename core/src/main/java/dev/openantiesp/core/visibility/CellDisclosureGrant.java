package dev.openantiesp.core.visibility;

import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.DisclosureGrant;
import java.util.Objects;

/** Exact block-level disclosure permission for one 4x4x4 target cell. */
public record CellDisclosureGrant(
    long targetSectionKey,
    int cellIndex,
    long visibleBlocks,
    long viewerEpoch,
    long eyeEpoch,
    long protectionConfigEpoch,
    long chunkGeneration,
    GeometryReadSet readSet
) implements DisclosureGrant {
    public CellDisclosureGrant {
        CellIndex.requireIndex(cellIndex);
        if (visibleBlocks == 0L) {
            throw new IllegalArgumentException("grant must disclose at least one block");
        }
        if (viewerEpoch < 0L || eyeEpoch < 0L || protectionConfigEpoch < 0L || chunkGeneration < 0L) {
            throw new IllegalArgumentException("epochs and client chunk generation must be non-negative");
        }
        Objects.requireNonNull(readSet, "readSet");
        if (readSet.size() == 0) {
            throw new IllegalArgumentException("grant requires geometry dependencies");
        }
        boolean containsTargetSection = false;
        for (int index = 0; index < readSet.size(); index++) {
            if (readSet.sectionKey(index) == targetSectionKey) {
                containsTargetSection = true;
                break;
            }
        }
        if (!containsTargetSection) {
            throw new IllegalArgumentException("grant read-set must contain its target section");
        }
    }

    public boolean permitsBlockBit(int blockBit) {
        if (blockBit < 0 || blockBit >= CellIndex.BLOCKS_PER_CELL) {
            return false;
        }
        return (visibleBlocks & (1L << blockBit)) != 0L;
    }

    @Override
    public int sectionY() {
        return CoordinatePacker.sectionY(targetSectionKey);
    }

    public boolean isCurrent(
        long currentViewerEpoch,
        long currentEyeEpoch,
        long currentProtectionConfigEpoch,
        SectionLookup lookup
    ) {
        return viewerEpoch == currentViewerEpoch
            && eyeEpoch == currentEyeEpoch
            && protectionConfigEpoch == currentProtectionConfigEpoch
            && readSet.isCurrent(lookup);
    }

    public static Builder builder(
        long targetSectionKey,
        int cellIndex,
        long viewerEpoch,
        long eyeEpoch,
        long protectionConfigEpoch,
        long clientChunkGeneration
    ) {
        return new Builder(
            targetSectionKey,
            cellIndex,
            viewerEpoch,
            eyeEpoch,
            protectionConfigEpoch,
            clientChunkGeneration
        );
    }

    public static final class Builder {
        private final long targetSectionKey;
        private final int cellIndex;
        private final long viewerEpoch;
        private final long eyeEpoch;
        private final long protectionConfigEpoch;
        private final long clientChunkGeneration;
        private final GeometryReadSet.Builder readSet = GeometryReadSet.builder();
        private long visibleBlocks;
        private boolean built;

        private Builder(
            long targetSectionKey,
            int cellIndex,
            long viewerEpoch,
            long eyeEpoch,
            long protectionConfigEpoch,
            long clientChunkGeneration
        ) {
            CellIndex.requireIndex(cellIndex);
            if (viewerEpoch < 0L || eyeEpoch < 0L || protectionConfigEpoch < 0L
                || clientChunkGeneration < 0L) {
                throw new IllegalArgumentException("epochs and client chunk generation must be non-negative");
            }
            this.targetSectionKey = targetSectionKey;
            this.cellIndex = cellIndex;
            this.viewerEpoch = viewerEpoch;
            this.eyeEpoch = eyeEpoch;
            this.protectionConfigEpoch = protectionConfigEpoch;
            this.clientChunkGeneration = clientChunkGeneration;
        }

        public Builder add(VisibilityProof proof) {
            requireMutable();
            Objects.requireNonNull(proof, "proof");
            if (!proof.permitsDisclosure()) {
                throw new IllegalArgumentException("only positive visibility proofs can be granted");
            }
            VisibilityQuery query = proof.query();
            long proofSection = CoordinatePacker.sectionKeyForBlock(
                query.targetBlockX(), query.targetBlockY(), query.targetBlockZ()
            );
            int blockIndex = BlockIndex.fromWorld(
                query.targetBlockX(), query.targetBlockY(), query.targetBlockZ()
            );
            int proofCell = CellIndex.fromBlockIndex(blockIndex);
            if (proofSection != targetSectionKey || proofCell != cellIndex) {
                throw new IllegalArgumentException("proof target is outside this grant's cell");
            }
            if (!readSet.addAll(proof.readSet())) {
                throw new IllegalArgumentException("proof read-sets conflict");
            }
            visibleBlocks |= 1L << CellIndex.blockBit(blockIndex);
            return this;
        }

        public CellDisclosureGrant build() {
            requireMutable();
            built = true;
            return new CellDisclosureGrant(
                targetSectionKey,
                cellIndex,
                visibleBlocks,
                viewerEpoch,
                eyeEpoch,
                protectionConfigEpoch,
                clientChunkGeneration,
                readSet.build()
            );
        }

        private void requireMutable() {
            if (built) {
                throw new IllegalStateException("CellDisclosureGrant.Builder has already built its grant");
            }
        }
    }
}
