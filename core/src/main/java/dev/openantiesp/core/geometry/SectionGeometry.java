package dev.openantiesp.core.geometry;

import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import java.util.Arrays;
import java.util.Objects;

/** Immutable occlusion and disclosure geometry for one 16x16x16 chunk section. */
public final class SectionGeometry {
    public static final int HALO_EDGE = 18;
    public static final int HALO_BLOCK_COUNT = HALO_EDGE * HALO_EDGE * HALO_EDGE;
    public static final int UNKNOWN_SOURCE_STATE = -1;

    public enum Classification {
        EMPTY_OCCLUDER,
        FULL_OCCLUDER,
        MIXED
    }

    public enum CellClassification {
        FULL_TRANSPARENT,
        FULL_OPAQUE,
        MIXED
    }

    private final ShapeTable shapeTable;
    private final short[] occluderShapeIds;
    private final short[] disclosureTargetShapeIds;
    private final long[] fullCubeOccluders;
    private final long[] complexOccluders;
    private final long fullOccluderCells;
    private final long emptyOccluderCells;
    private final Classification classification;
    private final int[] sourceStateIdsWithHalo;
    private final boolean completeSourceSnapshot;

    private SectionGeometry(
        ShapeTable shapeTable,
        short[] occluderShapeIds,
        short[] disclosureTargetShapeIds,
        long[] fullCubeOccluders,
        long[] complexOccluders,
        long fullOccluderCells,
        long emptyOccluderCells,
        Classification classification,
        int[] sourceStateIdsWithHalo,
        boolean completeSourceSnapshot
    ) {
        this.shapeTable = shapeTable;
        this.occluderShapeIds = occluderShapeIds;
        this.disclosureTargetShapeIds = disclosureTargetShapeIds;
        this.fullCubeOccluders = fullCubeOccluders;
        this.complexOccluders = complexOccluders;
        this.fullOccluderCells = fullOccluderCells;
        this.emptyOccluderCells = emptyOccluderCells;
        this.classification = classification;
        this.sourceStateIdsWithHalo = sourceStateIdsWithHalo;
        this.completeSourceSnapshot = completeSourceSnapshot;
    }

    public static Builder builder(ShapeTable shapeTable) {
        return new Builder(shapeTable);
    }

    public ShapeTable shapeTable() {
        return shapeTable;
    }

    public Classification classification() {
        return classification;
    }

    public int occluderShapeId(int blockIndex) {
        BlockIndex.requireIndex(blockIndex);
        return Short.toUnsignedInt(occluderShapeIds[blockIndex]);
    }

    public int disclosureTargetShapeId(int blockIndex) {
        BlockIndex.requireIndex(blockIndex);
        return Short.toUnsignedInt(disclosureTargetShapeIds[blockIndex]);
    }

    public BlockShape occluderShape(int blockIndex) {
        return shapeTable.shape(occluderShapeId(blockIndex));
    }

    public BlockShape disclosureTargetShape(int blockIndex) {
        return shapeTable.shape(disclosureTargetShapeId(blockIndex));
    }

    public boolean isFullCubeOccluder(int blockIndex) {
        BlockIndex.requireIndex(blockIndex);
        int cellIndex = CellIndex.fromBlockIndex(blockIndex);
        return (fullCubeOccluders[cellIndex] & (1L << CellIndex.blockBit(blockIndex))) != 0L;
    }

    public boolean isComplexOccluder(int blockIndex) {
        BlockIndex.requireIndex(blockIndex);
        int cellIndex = CellIndex.fromBlockIndex(blockIndex);
        return (complexOccluders[cellIndex] & (1L << CellIndex.blockBit(blockIndex))) != 0L;
    }

    public boolean isEmptyOccluder(int blockIndex) {
        return !isFullCubeOccluder(blockIndex) && !isComplexOccluder(blockIndex);
    }

    public CellClassification cellClassification(int cellIndex) {
        CellIndex.requireIndex(cellIndex);
        long bit = 1L << cellIndex;
        if ((fullOccluderCells & bit) != 0L) {
            return CellClassification.FULL_OPAQUE;
        }
        if ((emptyOccluderCells & bit) != 0L) {
            return CellClassification.FULL_TRANSPARENT;
        }
        return CellClassification.MIXED;
    }

    public long fullOccluderCells() {
        return fullOccluderCells;
    }

    public long emptyOccluderCells() {
        return emptyOccluderCells;
    }

    public long fullCubeOccluderMask(int cellIndex) {
        CellIndex.requireIndex(cellIndex);
        return fullCubeOccluders[cellIndex];
    }

    public long complexOccluderMask(int cellIndex) {
        CellIndex.requireIndex(cellIndex);
        return complexOccluders[cellIndex];
    }

    /** Returns the boot-scoped native source state ID at a section-relative coordinate in [-1, 16]. */
    public int sourceStateId(int relativeX, int relativeY, int relativeZ) {
        return sourceStateIdsWithHalo[haloIndex(relativeX, relativeY, relativeZ)];
    }

    public int sourceStateId(int blockIndex) {
        BlockIndex.requireIndex(blockIndex);
        return sourceStateId(BlockIndex.x(blockIndex), BlockIndex.y(blockIndex), BlockIndex.z(blockIndex));
    }

    public boolean hasCompleteSourceSnapshot() {
        return completeSourceSnapshot;
    }

    /** Defensive copy intended for bounded owner-thread live validation, never for the ray hot loop. */
    public int[] copySourceStateIdsWithHalo() {
        return sourceStateIdsWithHalo.clone();
    }

    public static int haloIndex(int relativeX, int relativeY, int relativeZ) {
        requireHaloCoordinate(relativeX, "relativeX");
        requireHaloCoordinate(relativeY, "relativeY");
        requireHaloCoordinate(relativeZ, "relativeZ");
        int x = relativeX + 1;
        int y = relativeY + 1;
        int z = relativeZ + 1;
        return (y * HALO_EDGE + z) * HALO_EDGE + x;
    }

    /** Mutable construction object. Unset blocks deliberately remain fail-closed. */
    public static final class Builder {
        private final ShapeTable shapeTable;
        private final short[] occluderShapeIds = new short[BlockIndex.BLOCK_COUNT];
        private final short[] disclosureTargetShapeIds = new short[BlockIndex.BLOCK_COUNT];
        private final int[] sourceStateIdsWithHalo = new int[HALO_BLOCK_COUNT];
        private boolean built;

        private Builder(ShapeTable shapeTable) {
            this.shapeTable = Objects.requireNonNull(shapeTable, "shapeTable");
            requireShortAddressable(shapeTable);
            // Unknown/unset geometry is an occluder and cannot itself be disclosed.
            Arrays.fill(occluderShapeIds, (short) ShapeTable.FULL_CUBE_ID);
            Arrays.fill(disclosureTargetShapeIds, (short) ShapeTable.EMPTY_ID);
            Arrays.fill(sourceStateIdsWithHalo, UNKNOWN_SOURCE_STATE);
        }

        public Builder set(int blockIndex, int occluderShapeId, int disclosureTargetShapeId) {
            requireMutable();
            BlockIndex.requireIndex(blockIndex);
            requireShapeId(occluderShapeId);
            requireShapeId(disclosureTargetShapeId);
            occluderShapeIds[blockIndex] = (short) occluderShapeId;
            disclosureTargetShapeIds[blockIndex] = (short) disclosureTargetShapeId;
            return this;
        }

        public Builder set(int localX, int localY, int localZ, int occluderShapeId, int disclosureTargetShapeId) {
            return set(BlockIndex.of(localX, localY, localZ), occluderShapeId, disclosureTargetShapeId);
        }

        public Builder set(
            int blockIndex,
            int occluderShapeId,
            int disclosureTargetShapeId,
            int sourceStateId
        ) {
            set(blockIndex, occluderShapeId, disclosureTargetShapeId);
            return setSourceStateId(blockIndex, sourceStateId);
        }

        public Builder setSourceStateId(int blockIndex, int sourceStateId) {
            requireMutable();
            BlockIndex.requireIndex(blockIndex);
            if (sourceStateId < 0) {
                throw new IllegalArgumentException("sourceStateId must be non-negative");
            }
            sourceStateIdsWithHalo[haloIndex(
                BlockIndex.x(blockIndex), BlockIndex.y(blockIndex), BlockIndex.z(blockIndex)
            )] = sourceStateId;
            return this;
        }

        public Builder setHaloSourceStateId(int relativeX, int relativeY, int relativeZ, int sourceStateId) {
            requireMutable();
            if (sourceStateId < 0) {
                throw new IllegalArgumentException("sourceStateId must be non-negative");
            }
            sourceStateIdsWithHalo[haloIndex(relativeX, relativeY, relativeZ)] = sourceStateId;
            return this;
        }

        /** Air does not occlude, but its full voxel is protected disclosure data. */
        public Builder setAir(int blockIndex) {
            return set(blockIndex, ShapeTable.EMPTY_ID, ShapeTable.FULL_CUBE_ID);
        }

        public Builder setFullCube(int blockIndex) {
            return set(blockIndex, ShapeTable.FULL_CUBE_ID, ShapeTable.FULL_CUBE_ID);
        }

        public Builder fill(int occluderShapeId, int disclosureTargetShapeId) {
            requireMutable();
            requireShapeId(occluderShapeId);
            requireShapeId(disclosureTargetShapeId);
            Arrays.fill(occluderShapeIds, (short) occluderShapeId);
            Arrays.fill(disclosureTargetShapeIds, (short) disclosureTargetShapeId);
            return this;
        }

        public Builder fillAir() {
            return fill(ShapeTable.EMPTY_ID, ShapeTable.FULL_CUBE_ID);
        }

        public Builder fillFullCube() {
            return fill(ShapeTable.FULL_CUBE_ID, ShapeTable.FULL_CUBE_ID);
        }

        public SectionGeometry build() {
            requireMutable();
            built = true;

            long[] fullMasks = new long[CellIndex.CELL_COUNT];
            long[] complexMasks = new long[CellIndex.CELL_COUNT];
            for (int blockIndex = 0; blockIndex < BlockIndex.BLOCK_COUNT; blockIndex++) {
                BlockShape occluder = shapeTable.shape(Short.toUnsignedInt(occluderShapeIds[blockIndex]));
                int cellIndex = CellIndex.fromBlockIndex(blockIndex);
                long blockBit = 1L << CellIndex.blockBit(blockIndex);
                if (occluder.isFullCube()) {
                    fullMasks[cellIndex] |= blockBit;
                } else if (!occluder.isEmpty()) {
                    complexMasks[cellIndex] |= blockBit;
                }
            }

            long fullCells = 0L;
            long emptyCells = 0L;
            for (int cellIndex = 0; cellIndex < CellIndex.CELL_COUNT; cellIndex++) {
                if (fullMasks[cellIndex] == -1L) {
                    fullCells |= 1L << cellIndex;
                }
                if ((fullMasks[cellIndex] | complexMasks[cellIndex]) == 0L) {
                    emptyCells |= 1L << cellIndex;
                }
            }

            Classification classification = fullCells == -1L
                ? Classification.FULL_OCCLUDER
                : emptyCells == -1L ? Classification.EMPTY_OCCLUDER : Classification.MIXED;
            boolean completeSourceSnapshot = true;
            for (int sourceStateId : sourceStateIdsWithHalo) {
                if (sourceStateId == UNKNOWN_SOURCE_STATE) {
                    completeSourceSnapshot = false;
                    break;
                }
            }
            return new SectionGeometry(
                shapeTable,
                occluderShapeIds.clone(),
                disclosureTargetShapeIds.clone(),
                fullMasks,
                complexMasks,
                fullCells,
                emptyCells,
                classification,
                sourceStateIdsWithHalo.clone(),
                completeSourceSnapshot
            );
        }

        private void requireShapeId(int shapeId) {
            shapeTable.shape(shapeId);
            if (shapeId > 0xffff) {
                throw new IllegalArgumentException("shape ID does not fit unsigned short: " + shapeId);
            }
        }

        private void requireMutable() {
            if (built) {
                throw new IllegalStateException("SectionGeometry.Builder has already built its section");
            }
        }

        private static void requireShortAddressable(ShapeTable shapeTable) {
            if (shapeTable.size() > 0x1_0000) {
                throw new IllegalArgumentException("ShapeTable has more than 65536 entries");
            }
        }
    }

    private static void requireHaloCoordinate(int coordinate, String name) {
        if (coordinate < -1 || coordinate > 16) {
            throw new IndexOutOfBoundsException(name + " must be in [-1, 16]: " + coordinate);
        }
    }
}
