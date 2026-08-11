package dev.openantiesp.core.presentation;

import java.util.Arrays;

/** Immutable light channel with distinct unknown, implicit-zero, and present states. */
public final class LightNibbleArray {
    public static final int BYTE_COUNT = 2048;

    public enum Kind {
        UNKNOWN,
        ZERO,
        PRESENT
    }

    private static final LightNibbleArray UNKNOWN = new LightNibbleArray(Kind.UNKNOWN, null);
    private static final LightNibbleArray ZERO = new LightNibbleArray(Kind.ZERO, null);

    private final Kind kind;
    private final byte[] data;

    private LightNibbleArray(Kind kind, byte[] data) {
        this.kind = kind;
        this.data = data;
    }

    public static LightNibbleArray unknown() {
        return UNKNOWN;
    }

    public static LightNibbleArray zero() {
        return ZERO;
    }

    public static LightNibbleArray capture(byte[] data) {
        if (data.length != BYTE_COUNT) {
            throw new IllegalArgumentException("light nibble array must contain exactly 2048 bytes");
        }
        boolean zero = true;
        for (byte value : data) {
            if (value != 0) {
                zero = false;
                break;
            }
        }
        return zero ? ZERO : new LightNibbleArray(Kind.PRESENT, data.clone());
    }

    public Kind kind() {
        return kind;
    }

    public boolean known() {
        return kind != Kind.UNKNOWN;
    }

    public int valueAt(int blockIndex) {
        if (blockIndex < 0 || blockIndex >= UpstreamSectionBaseline.BLOCK_COUNT) {
            throw new IndexOutOfBoundsException(blockIndex);
        }
        if (kind == Kind.UNKNOWN) {
            throw new IllegalStateException("light baseline is unknown");
        }
        if (kind == Kind.ZERO) {
            return 0;
        }
        int packed = Byte.toUnsignedInt(data[blockIndex >>> 1]);
        return (blockIndex & 1) == 0 ? packed & 0x0f : packed >>> 4;
    }

    public byte[] encodedBytes() {
        if (kind == Kind.UNKNOWN) {
            throw new IllegalStateException("light baseline is unknown");
        }
        return kind == Kind.ZERO ? new byte[BYTE_COUNT] : data.clone();
    }

    public long estimatedBytes() {
        return 16L + (data == null ? 0L : data.length);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LightNibbleArray that && kind == that.kind && Arrays.equals(data, that.data);
    }

    @Override
    public int hashCode() {
        return 31 * kind.hashCode() + Arrays.hashCode(data);
    }
}
