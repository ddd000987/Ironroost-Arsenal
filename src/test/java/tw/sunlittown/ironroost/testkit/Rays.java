package tw.sunlittown.ironroost.testkit;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Ray against box for the fake worlds, the same answers as Bukkit's {@link BoundingBox#rayTrace} except for one case:
 * a ray that runs exactly along one of the box's side planes (it starts on {@code minX}, say, and doesn't move along x).
 * Bukkit works that out as {@code 0 * infinity} and answers a hit at NaN coordinates; here such a ray counts as inside
 * the box's range on that axis, the way the server's own block tracing does (a ray at x = 0.0 is in block 0). A result
 * with a coordinate that isn't a number is never returned.
 */
public final class Rays {

    private Rays() {
    }

    /** Where a ray from {@code start} along {@code direction} first meets {@code box} within {@code maxDistance}, or null. */
    public static RayTraceResult trace(BoundingBox box, Vector start, Vector direction, double maxDistance) {
        if (maxDistance < 0 || direction.lengthSquared() == 0) {
            return null;
        }
        Vector dir = direction.clone().normalize();
        double[] s = {start.getX(), start.getY(), start.getZ()};
        double[] d = {dir.getX(), dir.getY(), dir.getZ()};
        double[] min = {box.getMinX(), box.getMinY(), box.getMinZ()};
        double[] max = {box.getMaxX(), box.getMaxY(), box.getMaxZ()};
        BlockFace[] lowFace = {BlockFace.WEST, BlockFace.DOWN, BlockFace.NORTH};
        BlockFace[] highFace = {BlockFace.EAST, BlockFace.UP, BlockFace.SOUTH};
        double tMin = Double.NEGATIVE_INFINITY;
        double tMax = Double.POSITIVE_INFINITY;
        BlockFace faceMin = null;
        BlockFace faceMax = null;
        for (int i = 0; i < 3; i++) {
            if (d[i] == 0) {
                if (s[i] < min[i] || s[i] > max[i]) {
                    return null; // runs beside the box on this axis
                }
                continue; // inside (or on the edge of) the box's range on this axis the whole way
            }
            double inv = 1.0 / d[i];
            double a = (min[i] - s[i]) * inv;
            double b = (max[i] - s[i]) * inv;
            BlockFace fa = d[i] > 0 ? lowFace[i] : highFace[i];
            BlockFace fb = d[i] > 0 ? highFace[i] : lowFace[i];
            double near = Math.min(a, b);
            double far = Math.max(a, b);
            if (near > tMax || far < tMin) {
                return null;
            }
            if (near > tMin) {
                tMin = near;
                faceMin = fa;
            }
            if (far < tMax) {
                tMax = far;
                faceMax = fb;
            }
        }
        if (tMax < 0 || tMin > maxDistance) {
            return null;
        }
        double t = tMin < 0 ? tMax : tMin;
        BlockFace face = tMin < 0 ? faceMax : faceMin;
        Vector hit = dir.multiply(t).add(start);
        if (!Double.isFinite(hit.getX()) || !Double.isFinite(hit.getY()) || !Double.isFinite(hit.getZ())) {
            throw new AssertionError("a fake ray came out at " + hit + " (from " + start + " along " + direction + ")");
        }
        return new RayTraceResult(hit, face);
    }
}
