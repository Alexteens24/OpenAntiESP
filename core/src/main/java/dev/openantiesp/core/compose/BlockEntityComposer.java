package dev.openantiesp.core.compose;

import dev.openantiesp.core.presentation.BlockEntityPresentation;
import dev.openantiesp.core.presentation.UpstreamBlockEntityState;

import java.util.ArrayList;
import java.util.List;

/** Filters upstream block entities using already-validated per-cell disclosure masks. */
public final class BlockEntityComposer {
    public BlockEntityPresentation[] compose(UpstreamBlockEntityState upstream, long[] disclosedMasks) {
        if (!upstream.known() || disclosedMasks.length != 64) {
            return new BlockEntityPresentation[0];
        }
        List<BlockEntityPresentation> result = new ArrayList<>();
        for (BlockEntityPresentation entity : upstream.entries()) {
            int blockIndex = entity.blockIndex();
            int localX = blockIndex & 15;
            int localZ = (blockIndex >>> 4) & 15;
            int localY = (blockIndex >>> 8) & 15;
            int cell = ((localY >>> 2) << 4) | ((localZ >>> 2) << 2) | (localX >>> 2);
            int cellBit = ((localY & 3) << 4) | ((localZ & 3) << 2) | (localX & 3);
            if ((disclosedMasks[cell] & (1L << cellBit)) != 0L) {
                result.add(entity);
            }
        }
        return result.toArray(BlockEntityPresentation[]::new);
    }
}
