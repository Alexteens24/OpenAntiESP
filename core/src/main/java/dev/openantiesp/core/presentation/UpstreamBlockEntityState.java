package dev.openantiesp.core.presentation;

import java.util.Arrays;
import java.util.Optional;

/** Immutable sorted sparse block-entity baseline for one section. */
public final class UpstreamBlockEntityState {
    private static final UpstreamBlockEntityState UNKNOWN = new UpstreamBlockEntityState(false, new BlockEntityPresentation[0]);
    private static final UpstreamBlockEntityState KNOWN_EMPTY = new UpstreamBlockEntityState(true, new BlockEntityPresentation[0]);

    private final boolean known;
    private final BlockEntityPresentation[] entries;

    private UpstreamBlockEntityState(boolean known, BlockEntityPresentation[] entries) {
        this.known = known;
        this.entries = entries;
    }

    public static UpstreamBlockEntityState unknown() {
        return UNKNOWN;
    }

    public static UpstreamBlockEntityState knownEmpty() {
        return KNOWN_EMPTY;
    }

    public static UpstreamBlockEntityState capture(BlockEntityPresentation[] source) {
        if (source.length == 0) {
            return knownEmpty();
        }
        BlockEntityPresentation[] copy = source.clone();
        Arrays.sort(copy, (left, right) -> Integer.compare(left.blockIndex(), right.blockIndex()));
        for (int index = 1; index < copy.length; index++) {
            if (copy[index - 1].blockIndex() == copy[index].blockIndex()) {
                throw new IllegalArgumentException("duplicate block entity at local index " + copy[index].blockIndex());
            }
        }
        return new UpstreamBlockEntityState(true, copy);
    }

    public boolean known() {
        return known;
    }

    public int size() {
        return entries.length;
    }

    public Optional<BlockEntityPresentation> at(int blockIndex) {
        int position = binarySearch(blockIndex);
        return position >= 0 ? Optional.of(entries[position]) : Optional.empty();
    }

    public BlockEntityPresentation[] entries() {
        return entries.clone();
    }

    public UpstreamBlockEntityState with(BlockEntityPresentation presentation) {
        if (!known) {
            throw new IllegalStateException("cannot update an unknown block-entity baseline");
        }
        int position = binarySearch(presentation.blockIndex());
        BlockEntityPresentation[] copy;
        if (position >= 0) {
            copy = entries.clone();
            copy[position] = presentation;
        } else {
            int insertionPoint = -position - 1;
            copy = new BlockEntityPresentation[entries.length + 1];
            System.arraycopy(entries, 0, copy, 0, insertionPoint);
            copy[insertionPoint] = presentation;
            System.arraycopy(entries, insertionPoint, copy, insertionPoint + 1, entries.length - insertionPoint);
        }
        return new UpstreamBlockEntityState(true, copy);
    }

    public UpstreamBlockEntityState without(int blockIndex) {
        if (!known) {
            throw new IllegalStateException("cannot update an unknown block-entity baseline");
        }
        int position = binarySearch(blockIndex);
        if (position < 0) {
            return this;
        }
        if (entries.length == 1) {
            return knownEmpty();
        }
        BlockEntityPresentation[] copy = new BlockEntityPresentation[entries.length - 1];
        System.arraycopy(entries, 0, copy, 0, position);
        System.arraycopy(entries, position + 1, copy, position, entries.length - position - 1);
        return new UpstreamBlockEntityState(true, copy);
    }

    public long estimatedBytes() {
        long bytes = 24L + 8L * entries.length;
        for (BlockEntityPresentation entry : entries) {
            bytes += entry.estimatedBytes();
        }
        return bytes;
    }

    private int binarySearch(int blockIndex) {
        int low = 0;
        int high = entries.length - 1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            int found = entries[middle].blockIndex();
            if (found < blockIndex) {
                low = middle + 1;
            } else if (found > blockIndex) {
                high = middle - 1;
            } else {
                return middle;
            }
        }
        return -low - 1;
    }
}
