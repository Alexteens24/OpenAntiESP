package dev.openantiesp.core.geometry;

import java.util.Arrays;
import java.util.Objects;

/** Immutable primitive-keyed table of authoritative section slots. */
public final class OcclusionWorldSnapshot implements SectionLookup {
    private static final double LOAD_FACTOR = 0.65;

    private final long[] keys;
    private final SectionSlot[] values;
    private final int mask;
    private final int size;

    private OcclusionWorldSnapshot(long[] keys, SectionSlot[] values, int size) {
        this.keys = keys;
        this.values = values;
        this.mask = keys.length - 1;
        this.size = size;
    }

    public static Builder builder(int expectedSections) {
        return new Builder(expectedSections);
    }

    public static OcclusionWorldSnapshot empty() {
        return builder(0).build();
    }

    @Override
    public SectionSlot section(long sectionKey) {
        int index = mix(sectionKey) & mask;
        while (true) {
            SectionSlot value = values[index];
            if (value == null) {
                return SectionSlot.ABSENT;
            }
            if (keys[index] == sectionKey) {
                return value;
            }
            index = (index + 1) & mask;
        }
    }

    public int size() {
        return size;
    }

    private static int mix(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdl;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53l;
        value ^= value >>> 33;
        return (int) value;
    }

    public static final class Builder {
        private long[] keys;
        private SectionSlot[] values;
        private int size;
        private int resizeAt;
        private boolean built;

        private Builder(int expectedSections) {
            if (expectedSections < 0) {
                throw new IllegalArgumentException("expectedSections must be non-negative");
            }
            int capacity = 2;
            int required = Math.max(2, (int) Math.ceil(expectedSections / LOAD_FACTOR));
            while (capacity < required) {
                capacity <<= 1;
            }
            keys = new long[capacity];
            values = new SectionSlot[capacity];
            resizeAt = Math.max(1, (int) (capacity * LOAD_FACTOR));
        }

        public Builder put(long sectionKey, SectionSlot slot) {
            requireMutable();
            Objects.requireNonNull(slot, "slot");
            if (size + 1 > resizeAt) {
                resize();
            }
            insert(sectionKey, slot);
            return this;
        }

        public OcclusionWorldSnapshot build() {
            requireMutable();
            built = true;
            return new OcclusionWorldSnapshot(keys.clone(), values.clone(), size);
        }

        private void insert(long key, SectionSlot value) {
            int index = mix(key) & (keys.length - 1);
            while (values[index] != null) {
                if (keys[index] == key) {
                    values[index] = value;
                    return;
                }
                index = (index + 1) & (keys.length - 1);
            }
            keys[index] = key;
            values[index] = value;
            size++;
        }

        private void resize() {
            long[] oldKeys = keys;
            SectionSlot[] oldValues = values;
            keys = new long[oldKeys.length << 1];
            values = new SectionSlot[oldValues.length << 1];
            resizeAt = (int) (keys.length * LOAD_FACTOR);
            size = 0;
            for (int index = 0; index < oldValues.length; index++) {
                if (oldValues[index] != null) {
                    insert(oldKeys[index], oldValues[index]);
                }
            }
        }

        private void requireMutable() {
            if (built) {
                throw new IllegalStateException("OcclusionWorldSnapshot.Builder has already built its table");
            }
        }
    }
}
