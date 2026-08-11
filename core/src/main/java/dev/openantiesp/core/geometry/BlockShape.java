package dev.openantiesp.core.geometry;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Immutable union of block-local AABBs. */
public final class BlockShape {
    public static final BlockShape EMPTY = new BlockShape(new Aabb[0]);
    public static final BlockShape FULL_CUBE = new BlockShape(new Aabb[] {Aabb.fullCube()});

    private final Aabb[] boxes;
    private final int hashCode;

    private BlockShape(Aabb[] boxes) {
        this.boxes = boxes;
        this.hashCode = Arrays.hashCode(boxes);
    }

    public static BlockShape of(Aabb... boxes) {
        Objects.requireNonNull(boxes, "boxes");
        if (boxes.length == 0) {
            return EMPTY;
        }
        Aabb[] copy = boxes.clone();
        for (Aabb box : copy) {
            Objects.requireNonNull(box, "shape box");
        }
        if (copy.length == 1 && copy[0].isFullCube()) {
            return FULL_CUBE;
        }
        return new BlockShape(copy);
    }

    public static BlockShape of(List<Aabb> boxes) {
        Objects.requireNonNull(boxes, "boxes");
        return of(boxes.toArray(Aabb[]::new));
    }

    public boolean isEmpty() {
        return boxes.length == 0;
    }

    public boolean isFullCube() {
        return boxes.length == 1 && boxes[0].isFullCube();
    }

    public int boxCount() {
        return boxes.length;
    }

    public Aabb box(int index) {
        return boxes[index];
    }

    /** Returns the earliest intersection over every AABB in this shape. */
    public double firstIntersection(
        double originX,
        double originY,
        double originZ,
        double directionX,
        double directionY,
        double directionZ,
        int blockX,
        int blockY,
        int blockZ,
        double minimumT,
        double maximumT
    ) {
        double earliest = Double.POSITIVE_INFINITY;
        for (Aabb box : boxes) {
            double intersection = box.firstIntersection(
                originX, originY, originZ,
                directionX, directionY, directionZ,
                blockX, blockY, blockZ,
                minimumT, Math.min(maximumT, earliest)
            );
            if (intersection < earliest) {
                earliest = intersection;
            }
        }
        return earliest;
    }

    @Override
    public boolean equals(Object object) {
        return this == object
            || object instanceof BlockShape other && Arrays.equals(boxes, other.boxes);
    }

    @Override
    public int hashCode() {
        return hashCode;
    }

    @Override
    public String toString() {
        return "BlockShape" + Arrays.toString(boxes);
    }
}
