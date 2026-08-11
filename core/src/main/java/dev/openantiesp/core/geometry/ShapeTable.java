package dev.openantiesp.core.geometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable, integer-addressable table of interned block shapes. */
public final class ShapeTable {
    public static final int EMPTY_ID = 0;
    public static final int FULL_CUBE_ID = 1;

    private final BlockShape[] shapes;

    private ShapeTable(BlockShape[] shapes) {
        this.shapes = shapes;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static ShapeTable basic() {
        return builder().build();
    }

    public int size() {
        return shapes.length;
    }

    public BlockShape shape(int shapeId) {
        if (shapeId < 0 || shapeId >= shapes.length) {
            throw new IndexOutOfBoundsException("Unknown shape ID: " + shapeId);
        }
        return shapes[shapeId];
    }

    public static final class Builder {
        private final List<BlockShape> shapes = new ArrayList<>();
        private boolean built;

        private Builder() {
            shapes.add(BlockShape.EMPTY);
            shapes.add(BlockShape.FULL_CUBE);
        }

        /** Adds or returns the existing ID for an equal shape. */
        public int intern(BlockShape shape) {
            requireMutable();
            Objects.requireNonNull(shape, "shape");
            for (int index = 0; index < shapes.size(); index++) {
                if (shapes.get(index).equals(shape)) {
                    return index;
                }
            }
            shapes.add(shape);
            return shapes.size() - 1;
        }

        public ShapeTable build() {
            requireMutable();
            built = true;
            return new ShapeTable(shapes.toArray(BlockShape[]::new));
        }

        private void requireMutable() {
            if (built) {
                throw new IllegalStateException("ShapeTable.Builder has already built its table");
            }
        }
    }
}
