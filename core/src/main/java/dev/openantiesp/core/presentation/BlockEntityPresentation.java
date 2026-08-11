package dev.openantiesp.core.presentation;

import java.util.Arrays;

/** Packet-ready upstream block-entity data scoped to a local section index. */
public final class BlockEntityPresentation {
    private final int blockIndex;
    private final int typeId;
    private final byte[] payload;

    public BlockEntityPresentation(int blockIndex, int typeId, byte[] payload) {
        if (blockIndex < 0 || blockIndex >= UpstreamSectionBaseline.BLOCK_COUNT) {
            throw new IllegalArgumentException("blockIndex must be in [0,4096)");
        }
        if (typeId < 0) {
            throw new IllegalArgumentException("typeId must be non-negative");
        }
        this.blockIndex = blockIndex;
        this.typeId = typeId;
        this.payload = payload.clone();
    }

    public int blockIndex() {
        return blockIndex;
    }

    public int typeId() {
        return typeId;
    }

    public byte[] payload() {
        return payload.clone();
    }

    byte[] internalPayload() {
        return payload;
    }

    public long estimatedBytes() {
        return 24L + payload.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BlockEntityPresentation that
                && blockIndex == that.blockIndex
                && typeId == that.typeId
                && Arrays.equals(payload, that.payload);
    }

    @Override
    public int hashCode() {
        int result = 31 * blockIndex + typeId;
        return 31 * result + Arrays.hashCode(payload);
    }
}
