package dev.openantiesp.core.geometry;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable section revision read-set attached to a visibility proof.
 * A positive proof is usable only while every entry still matches a CLEAN slot.
 */
public final class GeometryReadSet {
    private static final GeometryReadSet EMPTY = new GeometryReadSet(new long[0], new long[0], new long[0]);

    private final long[] sectionKeys;
    private final long[] stamps;
    private final long[] chunkGenerations;

    private GeometryReadSet(long[] sectionKeys, long[] stamps, long[] chunkGenerations) {
        this.sectionKeys = sectionKeys;
        this.stamps = stamps;
        this.chunkGenerations = chunkGenerations;
    }

    public static GeometryReadSet empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public int size() {
        return sectionKeys.length;
    }

    public long sectionKey(int index) {
        return sectionKeys[index];
    }

    public long stamp(int index) {
        return stamps[index];
    }

    public long chunkGeneration(int index) {
        return chunkGenerations[index];
    }

    public boolean isCurrent(SectionLookup lookup) {
        Objects.requireNonNull(lookup, "lookup");
        for (int index = 0; index < sectionKeys.length; index++) {
            SectionSlot slot = lookup.section(sectionKeys[index]);
            if (slot == null || !slot.matches(stamps[index], chunkGenerations[index])) {
                return false;
            }
        }
        return true;
    }

    public long[] copySectionKeys() {
        return sectionKeys.clone();
    }

    public long[] copyStamps() {
        return stamps.clone();
    }

    public long[] copyChunkGenerations() {
        return chunkGenerations.clone();
    }

    @Override
    public boolean equals(Object object) {
        return this == object || object instanceof GeometryReadSet other
            && Arrays.equals(sectionKeys, other.sectionKeys)
            && Arrays.equals(stamps, other.stamps)
            && Arrays.equals(chunkGenerations, other.chunkGenerations);
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(sectionKeys);
        result = 31 * result + Arrays.hashCode(stamps);
        return 31 * result + Arrays.hashCode(chunkGenerations);
    }

    public static final class Builder {
        private long[] sectionKeys = new long[8];
        private long[] stamps = new long[8];
        private long[] chunkGenerations = new long[8];
        private int size;
        private boolean conflict;
        private boolean built;

        /**
         * Adds a CLEAN slot. Returns false when the section was observed at two different revisions or
         * when a non-clean/null slot was supplied.
         */
        public boolean add(long sectionKey, SectionSlot slot) {
            requireMutable();
            if (slot == null || !slot.isClean()) {
                conflict = true;
                return false;
            }
            return add(sectionKey, slot.stamp(), slot.chunkGeneration());
        }

        public boolean add(long sectionKey, long stamp, long chunkGeneration) {
            requireMutable();
            if (stamp < 0L || chunkGeneration < 0L) {
                throw new IllegalArgumentException("stamp and chunkGeneration must be non-negative");
            }
            for (int index = 0; index < size; index++) {
                if (sectionKeys[index] == sectionKey) {
                    boolean matches = stamps[index] == stamp && chunkGenerations[index] == chunkGeneration;
                    conflict |= !matches;
                    return matches;
                }
            }
            ensureCapacity(size + 1);
            sectionKeys[size] = sectionKey;
            stamps[size] = stamp;
            chunkGenerations[size] = chunkGeneration;
            size++;
            return true;
        }

        public boolean addAll(GeometryReadSet readSet) {
            requireMutable();
            Objects.requireNonNull(readSet, "readSet");
            boolean success = true;
            for (int index = 0; index < readSet.size(); index++) {
                success &= add(readSet.sectionKey(index), readSet.stamp(index), readSet.chunkGeneration(index));
            }
            return success;
        }

        public boolean hasConflict() {
            return conflict;
        }

        public GeometryReadSet build() {
            requireMutable();
            if (conflict) {
                throw new IllegalStateException("Cannot build a conflicting geometry read-set");
            }
            built = true;
            if (size == 0) {
                return EMPTY;
            }
            return new GeometryReadSet(
                Arrays.copyOf(sectionKeys, size),
                Arrays.copyOf(stamps, size),
                Arrays.copyOf(chunkGenerations, size)
            );
        }

        private void ensureCapacity(int capacity) {
            if (capacity <= sectionKeys.length) {
                return;
            }
            int newCapacity = sectionKeys.length << 1;
            sectionKeys = Arrays.copyOf(sectionKeys, newCapacity);
            stamps = Arrays.copyOf(stamps, newCapacity);
            chunkGenerations = Arrays.copyOf(chunkGenerations, newCapacity);
        }

        private void requireMutable() {
            if (built) {
                throw new IllegalStateException("GeometryReadSet.Builder has already built its read-set");
            }
        }
    }
}
