package dev.openantiesp.core.visibility;

import dev.openantiesp.core.geometry.Aabb;
import dev.openantiesp.core.geometry.BlockShape;
import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import java.util.Objects;

/**
 * Proof-producing 3D DDA raycaster.
 *
 * <p>Sections and 4x4x4 cells are acceleration structures only. Disclosure remains block-exact.
 * Edge/corner crossings use a conservative supercover batch: every voxel touched at the same ray
 * parameter is checked, and an occluder or missing section wins over a target at that tie.</p>
 */
public final class HierarchicalDda implements VisibilityEngine {
    private static final double TIE_EPSILON = 1.0e-10;
    private static final double SHAPE_INSET = 1.0e-7;
    private static final int SAMPLE_PATTERNS_PER_BOX = 16;

    private final int maximumVoxelOperationsPerRay;

    public HierarchicalDda() {
        this(8192);
    }

    public HierarchicalDda(int maximumVoxelOperationsPerRay) {
        if (maximumVoxelOperationsPerRay <= 0) {
            throw new IllegalArgumentException("maximumVoxelOperationsPerRay must be positive");
        }
        this.maximumVoxelOperationsPerRay = maximumVoxelOperationsPerRay;
    }

    @Override
    public VisibilityProof evaluate(SectionLookup world, VisibilityQuery query) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(query, "query");

        long targetSectionKey;
        try {
            targetSectionKey = CoordinatePacker.sectionKeyForBlock(
                query.targetBlockX(), query.targetBlockY(), query.targetBlockZ()
            );
            if (!packableEye(query.eyeX(), query.eyeY(), query.eyeZ())) {
                return VisibilityProof.unknown(
                    query,
                    VisibilityProof.UnknownReason.OUT_OF_RANGE,
                    0,
                    0L
                );
            }
        } catch (IllegalArgumentException outOfRange) {
            return VisibilityProof.unknown(
                query,
                VisibilityProof.UnknownReason.OUT_OF_RANGE,
                0,
                0L
            );
        }
        SectionSlot targetSlot = safeLookup(world, targetSectionKey);
        if (!targetSlot.isClean()) {
            return VisibilityProof.unknown(
                query,
                VisibilityProof.UnknownReason.MISSING_OR_DIRTY_GEOMETRY,
                0,
                0L
            );
        }

        int targetBlockIndex = BlockIndex.fromWorld(
            query.targetBlockX(), query.targetBlockY(), query.targetBlockZ()
        );
        BlockShape targetShape = targetSlot.geometry().disclosureTargetShape(targetBlockIndex);
        if (targetShape.isEmpty()) {
            return VisibilityProof.unknown(
                query,
                VisibilityProof.UnknownReason.EMPTY_DISCLOSURE_TARGET,
                0,
                0L
            );
        }

        int availableSamples = Math.multiplyExact(targetShape.boxCount(), SAMPLE_PATTERNS_PER_BOX);
        int sampleCount = Math.min(query.maximumSamples(), availableSamples);
        int raysTested = 0;
        long voxelOperations = 0L;
        boolean encounteredMissing = false;
        boolean exhaustedWork = false;
        boolean hadInRangeSample = false;

        for (int sampleIndex = 0; sampleIndex < sampleCount; sampleIndex++) {
            int boxIndex = sampleIndex % targetShape.boxCount();
            int pattern = sampleIndex / targetShape.boxCount();
            Aabb box = targetShape.box(boxIndex);
            double sampleX = query.targetBlockX() + sampleCoordinate(
                pattern, 0, box, query.eyeX() - query.targetBlockX()
            );
            double sampleY = query.targetBlockY() + sampleCoordinate(
                pattern, 1, box, query.eyeY() - query.targetBlockY()
            );
            double sampleZ = query.targetBlockZ() + sampleCoordinate(
                pattern, 2, box, query.eyeZ() - query.targetBlockZ()
            );

            double offsetX = sampleX - query.eyeX();
            double offsetY = sampleY - query.eyeY();
            double offsetZ = sampleZ - query.eyeZ();
            double distanceSquared = offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ;
            if (distanceSquared > query.maximumDistance() * query.maximumDistance()) {
                continue;
            }
            hadInRangeSample = true;
            raysTested++;

            RayTrace trace = traceRay(
                world,
                query,
                targetSectionKey,
                targetSlot,
                targetShape,
                sampleX,
                sampleY,
                sampleZ
            );
            voxelOperations += trace.voxelOperations;
            if (trace.status == RayStatus.VISIBLE) {
                return VisibilityProof.visible(
                    query,
                    trace.readSet,
                    sampleX,
                    sampleY,
                    sampleZ,
                    raysTested,
                    voxelOperations
                );
            }
            encounteredMissing |= trace.status == RayStatus.MISSING;
            exhaustedWork |= trace.status == RayStatus.WORK_LIMIT;
        }

        VisibilityProof.UnknownReason reason;
        if (!hadInRangeSample) {
            reason = VisibilityProof.UnknownReason.OUT_OF_RANGE;
        } else if (encounteredMissing) {
            reason = VisibilityProof.UnknownReason.MISSING_OR_DIRTY_GEOMETRY;
        } else if (exhaustedWork) {
            reason = VisibilityProof.UnknownReason.WORK_LIMIT_REACHED;
        } else {
            // Finite failed samples never constitute a proof that every possible path is blocked.
            reason = VisibilityProof.UnknownReason.NO_CLEAR_SAMPLE;
        }
        return VisibilityProof.unknown(query, reason, raysTested, voxelOperations);
    }

    private RayTrace traceRay(
        SectionLookup world,
        VisibilityQuery query,
        long targetSectionKey,
        SectionSlot initialTargetSlot,
        BlockShape targetShape,
        double sampleX,
        double sampleY,
        double sampleZ
    ) {
        GeometryReadSet.Builder readSet = GeometryReadSet.builder();
        if (!readSet.add(targetSectionKey, initialTargetSlot)) {
            return RayTrace.missing(0L);
        }

        double directionX = sampleX - query.eyeX();
        double directionY = sampleY - query.eyeY();
        double directionZ = sampleZ - query.eyeZ();
        int stepX = Double.compare(directionX, 0.0);
        int stepY = Double.compare(directionY, 0.0);
        int stepZ = Double.compare(directionZ, 0.0);

        int voxelX = initialVoxel(query.eyeX(), stepX);
        int voxelY = initialVoxel(query.eyeY(), stepY);
        int voxelZ = initialVoxel(query.eyeZ(), stepZ);
        double deltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / directionX);
        double deltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / directionY);
        double deltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / directionZ);
        double maximumX = nextBoundaryT(query.eyeX(), directionX, voxelX, stepX);
        double maximumY = nextBoundaryT(query.eyeY(), directionY, voxelY, stepY);
        double maximumZ = nextBoundaryT(query.eyeZ(), directionZ, voxelZ, stepZ);
        double entryT = 0.0;
        long operations = 0L;

        while (entryT <= 1.0 + TIE_EPSILON) {
            if (++operations > maximumVoxelOperationsPerRay) {
                return RayTrace.workLimit(operations);
            }

            long sectionKey = CoordinatePacker.sectionKeyForBlock(voxelX, voxelY, voxelZ);
            SectionSlot slot = safeLookup(world, sectionKey);
            if (!slot.isClean() || !readSet.add(sectionKey, slot)) {
                return RayTrace.missing(operations);
            }
            SectionGeometry geometry = slot.geometry();
            int blockIndex = BlockIndex.fromWorld(voxelX, voxelY, voxelZ);
            boolean targetVoxel = voxelX == query.targetBlockX()
                && voxelY == query.targetBlockY()
                && voxelZ == query.targetBlockZ();
            double exitT = Math.min(1.0, Math.min(maximumX, Math.min(maximumY, maximumZ)));

            if (targetVoxel) {
                double targetHit = targetShape.firstIntersection(
                    query.eyeX(), query.eyeY(), query.eyeZ(),
                    directionX, directionY, directionZ,
                    voxelX, voxelY, voxelZ,
                    Math.max(0.0, entryT - TIE_EPSILON),
                    Math.min(1.0, exitT + TIE_EPSILON)
                );
                if (Double.isFinite(targetHit)) {
                    return visibleTrace(readSet, operations);
                }
            } else {
                int targetSectionX = CoordinatePacker.sectionCoordinate(query.targetBlockX());
                int targetSectionY = CoordinatePacker.sectionCoordinate(query.targetBlockY());
                int targetSectionZ = CoordinatePacker.sectionCoordinate(query.targetBlockZ());
                int sectionX = CoordinatePacker.sectionCoordinate(voxelX);
                int sectionY = CoordinatePacker.sectionCoordinate(voxelY);
                int sectionZ = CoordinatePacker.sectionCoordinate(voxelZ);
                boolean targetInSection = sectionX == targetSectionX
                    && sectionY == targetSectionY
                    && sectionZ == targetSectionZ;

                if (geometry.classification() == SectionGeometry.Classification.FULL_OCCLUDER
                    && !targetInSection) {
                    return RayTrace.blocked(operations);
                }
                if (geometry.classification() == SectionGeometry.Classification.EMPTY_OCCLUDER
                    && !targetInSection) {
                    SkipResult skip = trySkipRegion(
                        query.eyeX(), query.eyeY(), query.eyeZ(),
                        directionX, directionY, directionZ,
                        stepX, stepY, stepZ,
                        sectionX << 4, sectionY << 4, sectionZ << 4,
                        16,
                        entryT
                    );
                    if (skip != null) {
                        voxelX = skip.voxelX;
                        voxelY = skip.voxelY;
                        voxelZ = skip.voxelZ;
                        entryT = skip.entryT;
                        maximumX = nextBoundaryT(query.eyeX(), directionX, voxelX, stepX);
                        maximumY = nextBoundaryT(query.eyeY(), directionY, voxelY, stepY);
                        maximumZ = nextBoundaryT(query.eyeZ(), directionZ, voxelZ, stepZ);
                        continue;
                    }
                }

                int cellIndex = CellIndex.fromBlockIndex(blockIndex);
                int targetCellIndex = targetInSection
                    ? CellIndex.fromLocalBlock(
                        query.targetBlockX() & 15,
                        query.targetBlockY() & 15,
                        query.targetBlockZ() & 15
                    )
                    : -1;
                boolean targetInCell = targetInSection && cellIndex == targetCellIndex;
                SectionGeometry.CellClassification cellClassification = geometry.cellClassification(cellIndex);
                if (cellClassification == SectionGeometry.CellClassification.FULL_OPAQUE && !targetInCell) {
                    return RayTrace.blocked(operations);
                }
                if (cellClassification == SectionGeometry.CellClassification.FULL_TRANSPARENT && !targetInCell) {
                    int cellMinX = (voxelX >> 2) << 2;
                    int cellMinY = (voxelY >> 2) << 2;
                    int cellMinZ = (voxelZ >> 2) << 2;
                    SkipResult skip = trySkipRegion(
                        query.eyeX(), query.eyeY(), query.eyeZ(),
                        directionX, directionY, directionZ,
                        stepX, stepY, stepZ,
                        cellMinX, cellMinY, cellMinZ,
                        4,
                        entryT
                    );
                    if (skip != null) {
                        voxelX = skip.voxelX;
                        voxelY = skip.voxelY;
                        voxelZ = skip.voxelZ;
                        entryT = skip.entryT;
                        maximumX = nextBoundaryT(query.eyeX(), directionX, voxelX, stepX);
                        maximumY = nextBoundaryT(query.eyeY(), directionY, voxelY, stepY);
                        maximumZ = nextBoundaryT(query.eyeZ(), directionZ, voxelZ, stepZ);
                        continue;
                    }
                }

                if (cellClassification != SectionGeometry.CellClassification.FULL_TRANSPARENT) {
                    BlockShape occluder = geometry.occluderShape(blockIndex);
                    if (!occluder.isEmpty()) {
                        double blockerHit = occluder.firstIntersection(
                            query.eyeX(), query.eyeY(), query.eyeZ(),
                            directionX, directionY, directionZ,
                            voxelX, voxelY, voxelZ,
                            Math.max(0.0, entryT - TIE_EPSILON),
                            Math.min(1.0, exitT + TIE_EPSILON)
                        );
                        if (Double.isFinite(blockerHit)) {
                            return RayTrace.blocked(operations);
                        }
                    }
                }
            }

            double nextT = Math.min(maximumX, Math.min(maximumY, maximumZ));
            if (!Double.isFinite(nextT) || nextT > 1.0 + TIE_EPSILON) {
                return RayTrace.blocked(operations);
            }

            int tieMask = 0;
            if (approximatelyEqual(maximumX, nextT)) {
                tieMask |= 1;
            }
            if (approximatelyEqual(maximumY, nextT)) {
                tieMask |= 2;
            }
            if (approximatelyEqual(maximumZ, nextT)) {
                tieMask |= 4;
            }

            if (Integer.bitCount(tieMask) > 1) {
                boolean targetAtTie = false;
                boolean missingAtTie = false;
                boolean blockerAtTie = false;
                for (int subset = tieMask; subset > 0; subset = (subset - 1) & tieMask) {
                    int candidateX = voxelX + (((subset & 1) != 0) ? stepX : 0);
                    int candidateY = voxelY + (((subset & 2) != 0) ? stepY : 0);
                    int candidateZ = voxelZ + (((subset & 4) != 0) ? stepZ : 0);
                    if (++operations > maximumVoxelOperationsPerRay) {
                        return RayTrace.workLimit(operations);
                    }
                    TieInspection inspection = inspectTieVoxel(
                        world,
                        readSet,
                        query,
                        targetShape,
                        directionX,
                        directionY,
                        directionZ,
                        candidateX,
                        candidateY,
                        candidateZ,
                        nextT
                    );
                    targetAtTie |= inspection == TieInspection.TARGET;
                    missingAtTie |= inspection == TieInspection.MISSING;
                    blockerAtTie |= inspection == TieInspection.BLOCKER;
                }
                // Security ordering: a touched blocker or unknown voxel wins over the target.
                if (blockerAtTie) {
                    return RayTrace.blocked(operations);
                }
                if (missingAtTie || readSet.hasConflict()) {
                    return RayTrace.missing(operations);
                }
                if (targetAtTie) {
                    return visibleTrace(readSet, operations);
                }
            }

            if ((tieMask & 1) != 0) {
                voxelX += stepX;
                maximumX += deltaX;
            }
            if ((tieMask & 2) != 0) {
                voxelY += stepY;
                maximumY += deltaY;
            }
            if ((tieMask & 4) != 0) {
                voxelZ += stepZ;
                maximumZ += deltaZ;
            }
            entryT = Math.max(entryT, nextT);
        }
        return RayTrace.blocked(operations);
    }

    private static TieInspection inspectTieVoxel(
        SectionLookup world,
        GeometryReadSet.Builder readSet,
        VisibilityQuery query,
        BlockShape targetShape,
        double directionX,
        double directionY,
        double directionZ,
        int voxelX,
        int voxelY,
        int voxelZ,
        double tieT
    ) {
        long sectionKey = CoordinatePacker.sectionKeyForBlock(voxelX, voxelY, voxelZ);
        SectionSlot slot = safeLookup(world, sectionKey);
        if (!slot.isClean() || !readSet.add(sectionKey, slot)) {
            return TieInspection.MISSING;
        }
        boolean targetVoxel = voxelX == query.targetBlockX()
            && voxelY == query.targetBlockY()
            && voxelZ == query.targetBlockZ();
        BlockShape shape = targetVoxel
            ? targetShape
            : slot.geometry().occluderShape(BlockIndex.fromWorld(voxelX, voxelY, voxelZ));
        if (shape.isEmpty()) {
            return TieInspection.EMPTY;
        }
        double hit = shape.firstIntersection(
            query.eyeX(), query.eyeY(), query.eyeZ(),
            directionX, directionY, directionZ,
            voxelX, voxelY, voxelZ,
            Math.max(0.0, tieT - TIE_EPSILON),
            Math.min(1.0, tieT + TIE_EPSILON)
        );
        if (!Double.isFinite(hit)) {
            return TieInspection.EMPTY;
        }
        return targetVoxel ? TieInspection.TARGET : TieInspection.BLOCKER;
    }

    /** Skips only through a proven-empty region and only across a non-tied region face. */
    private static SkipResult trySkipRegion(
        double originX,
        double originY,
        double originZ,
        double directionX,
        double directionY,
        double directionZ,
        int stepX,
        int stepY,
        int stepZ,
        int minimumX,
        int minimumY,
        int minimumZ,
        int edge,
        double entryT
    ) {
        double exitX = regionExitT(originX, directionX, stepX, minimumX, minimumX + edge);
        double exitY = regionExitT(originY, directionY, stepY, minimumY, minimumY + edge);
        double exitZ = regionExitT(originZ, directionZ, stepZ, minimumZ, minimumZ + edge);
        double exitT = Math.min(exitX, Math.min(exitY, exitZ));
        if (!Double.isFinite(exitT) || exitT <= entryT + TIE_EPSILON || exitT > 1.0 + TIE_EPSILON) {
            return null;
        }
        int exitMask = 0;
        if (approximatelyEqual(exitX, exitT)) {
            exitMask |= 1;
        }
        if (approximatelyEqual(exitY, exitT)) {
            exitMask |= 2;
        }
        if (approximatelyEqual(exitZ, exitT)) {
            exitMask |= 4;
        }
        if (Integer.bitCount(exitMask) != 1) {
            return null;
        }

        double pointX = originX + directionX * exitT;
        double pointY = originY + directionY * exitT;
        double pointZ = originZ + directionZ * exitT;
        int voxelX = (exitMask & 1) != 0
            ? (stepX > 0 ? minimumX + edge : minimumX - 1)
            : voxelAfterBoundary(pointX, stepX);
        int voxelY = (exitMask & 2) != 0
            ? (stepY > 0 ? minimumY + edge : minimumY - 1)
            : voxelAfterBoundary(pointY, stepY);
        int voxelZ = (exitMask & 4) != 0
            ? (stepZ > 0 ? minimumZ + edge : minimumZ - 1)
            : voxelAfterBoundary(pointZ, stepZ);
        return new SkipResult(voxelX, voxelY, voxelZ, exitT);
    }

    private static double regionExitT(
        double origin,
        double direction,
        int step,
        int minimum,
        int maximum
    ) {
        if (step > 0) {
            return (maximum - origin) / direction;
        }
        if (step < 0) {
            return (minimum - origin) / direction;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static int initialVoxel(double coordinate, int step) {
        int floor = (int) Math.floor(coordinate);
        if (step < 0 && approximatelyInteger(coordinate)) {
            return floor - 1;
        }
        return floor;
    }

    private static int voxelAfterBoundary(double coordinate, int step) {
        int floor = (int) Math.floor(coordinate);
        if (step < 0 && approximatelyInteger(coordinate)) {
            return floor - 1;
        }
        return floor;
    }

    private static double nextBoundaryT(double origin, double direction, int voxel, int step) {
        if (step > 0) {
            return (voxel + 1.0 - origin) / direction;
        }
        if (step < 0) {
            return (voxel - origin) / direction;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static double sampleCoordinate(int pattern, int axis, Aabb box, double eyeLocal) {
        double minimum = axis == 0 ? box.minX() : axis == 1 ? box.minY() : box.minZ();
        double maximum = axis == 0 ? box.maxX() : axis == 1 ? box.maxY() : box.maxZ();
        double inset = Math.min(SHAPE_INSET, (maximum - minimum) * 0.25);
        double low = minimum + inset;
        double high = maximum - inset;
        double center = (minimum + maximum) * 0.5;

        if (pattern == 0) {
            return Math.max(low, Math.min(high, eyeLocal));
        }
        if (pattern == 1) {
            return center;
        }
        if (pattern >= 2 && pattern <= 7) {
            int faceAxis = (pattern - 2) >>> 1;
            if (axis == faceAxis) {
                return ((pattern - 2) & 1) == 0 ? low : high;
            }
            return center;
        }
        int corner = pattern - 8;
        return (corner & (1 << axis)) == 0 ? low : high;
    }

    private static boolean approximatelyEqual(double first, double second) {
        if (!Double.isFinite(first) || !Double.isFinite(second)) {
            return first == second;
        }
        double scale = Math.max(1.0, Math.max(Math.abs(first), Math.abs(second)));
        return Math.abs(first - second) <= TIE_EPSILON * scale;
    }

    private static boolean approximatelyInteger(double value) {
        return Math.abs(value - Math.rint(value)) <= TIE_EPSILON;
    }

    private static boolean packableEye(double eyeX, double eyeY, double eyeZ) {
        if (eyeX < Integer.MIN_VALUE || eyeX > Integer.MAX_VALUE
            || eyeY < Integer.MIN_VALUE || eyeY > Integer.MAX_VALUE
            || eyeZ < Integer.MIN_VALUE || eyeZ > Integer.MAX_VALUE) {
            return false;
        }
        try {
            CoordinatePacker.sectionKeyForBlock(
                (int) Math.floor(eyeX),
                (int) Math.floor(eyeY),
                (int) Math.floor(eyeZ)
            );
            return true;
        } catch (IllegalArgumentException outOfRange) {
            return false;
        }
    }

    private static SectionSlot safeLookup(SectionLookup world, long sectionKey) {
        SectionSlot slot = world.section(sectionKey);
        return slot == null ? SectionSlot.ABSENT : slot;
    }

    private static RayTrace visibleTrace(GeometryReadSet.Builder readSet, long operations) {
        if (readSet.hasConflict()) {
            return RayTrace.missing(operations);
        }
        try {
            return RayTrace.visible(readSet.build(), operations);
        } catch (IllegalStateException conflict) {
            return RayTrace.missing(operations);
        }
    }

    private enum RayStatus {
        VISIBLE,
        BLOCKED,
        MISSING,
        WORK_LIMIT
    }

    private enum TieInspection {
        EMPTY,
        TARGET,
        BLOCKER,
        MISSING
    }

    private record RayTrace(RayStatus status, GeometryReadSet readSet, long voxelOperations) {
        private static RayTrace visible(GeometryReadSet readSet, long operations) {
            return new RayTrace(RayStatus.VISIBLE, readSet, operations);
        }

        private static RayTrace blocked(long operations) {
            return new RayTrace(RayStatus.BLOCKED, GeometryReadSet.empty(), operations);
        }

        private static RayTrace missing(long operations) {
            return new RayTrace(RayStatus.MISSING, GeometryReadSet.empty(), operations);
        }

        private static RayTrace workLimit(long operations) {
            return new RayTrace(RayStatus.WORK_LIMIT, GeometryReadSet.empty(), operations);
        }
    }

    private record SkipResult(int voxelX, int voxelY, int voxelZ, double entryT) {
    }
}
