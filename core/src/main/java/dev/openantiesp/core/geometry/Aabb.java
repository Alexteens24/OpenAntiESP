package dev.openantiesp.core.geometry;

/** An immutable block-local axis-aligned box. Coordinates are in {@code [0, 1]}. */
public record Aabb(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    public Aabb {
        requireCoordinate(minX, "minX");
        requireCoordinate(minY, "minY");
        requireCoordinate(minZ, "minZ");
        requireCoordinate(maxX, "maxX");
        requireCoordinate(maxY, "maxY");
        requireCoordinate(maxZ, "maxZ");
        if (!(minX < maxX && minY < maxY && minZ < maxZ)) {
            throw new IllegalArgumentException("AABB must have positive volume");
        }
    }

    public static Aabb fullCube() {
        return new Aabb(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
    }

    /**
     * Returns the first ray parameter in {@code [minimumT, maximumT]} intersecting this box translated
     * to the supplied block position, or positive infinity when there is no intersection. The ray is
     * {@code origin + direction * t}; callers commonly use a direction ending at {@code t = 1}.
     */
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
        if (!(minimumT <= maximumT)) {
            return Double.POSITIVE_INFINITY;
        }

        double entry = minimumT;
        double exit = maximumT;

        if (directionX == 0.0) {
            if (originX < blockX + minX || originX > blockX + maxX) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double first = (blockX + minX - originX) / directionX;
            double second = (blockX + maxX - originX) / directionX;
            entry = Math.max(entry, Math.min(first, second));
            exit = Math.min(exit, Math.max(first, second));
        }
        if (entry > exit) {
            return Double.POSITIVE_INFINITY;
        }

        if (directionY == 0.0) {
            if (originY < blockY + minY || originY > blockY + maxY) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double first = (blockY + minY - originY) / directionY;
            double second = (blockY + maxY - originY) / directionY;
            entry = Math.max(entry, Math.min(first, second));
            exit = Math.min(exit, Math.max(first, second));
        }
        if (entry > exit) {
            return Double.POSITIVE_INFINITY;
        }

        if (directionZ == 0.0) {
            if (originZ < blockZ + minZ || originZ > blockZ + maxZ) {
                return Double.POSITIVE_INFINITY;
            }
        } else {
            double first = (blockZ + minZ - originZ) / directionZ;
            double second = (blockZ + maxZ - originZ) / directionZ;
            entry = Math.max(entry, Math.min(first, second));
            exit = Math.min(exit, Math.max(first, second));
        }
        return entry <= exit ? entry : Double.POSITIVE_INFINITY;
    }

    public boolean isFullCube() {
        return minX == 0.0 && minY == 0.0 && minZ == 0.0
            && maxX == 1.0 && maxY == 1.0 && maxZ == 1.0;
    }

    private static void requireCoordinate(double coordinate, String name) {
        if (!Double.isFinite(coordinate) || coordinate < 0.0 || coordinate > 1.0) {
            throw new IllegalArgumentException(name + " must be finite and in [0, 1]: " + coordinate);
        }
    }
}
