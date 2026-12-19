package tw.sunlittown.ironroost.core;

import java.util.Objects;

/**
 * A point in a world, by world name. It is plain data (no server objects), so shared code can hold it without
 * knowing whether the unit is a block or a flying entity.
 */
public record UnitPosition(String world, double x, double y, double z) {

    public UnitPosition {
        Objects.requireNonNull(world, "world");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("position must be finite: " + x + " " + y + " " + z);
        }
    }

    /** Squared distance, or infinity when the two points are in different worlds. */
    public double distanceSquared(UnitPosition other) {
        if (!world.equals(other.world)) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = x - other.x, dy = y - other.y, dz = z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
