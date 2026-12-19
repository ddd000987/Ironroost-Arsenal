package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Where a drone flies next (BattleDrones' follow task, plan 6.2): beside its owner's shoulder, staying where it was
 * parked, or circling a target it pursues. Pure arithmetic on locations: it reads the world only through the
 * {@code clearPath} check it is given. Never measures across worlds, and never normalises a zero vector.
 *
 * <p>The movement and its numbers are adapted from BattleDrones by MathiasMC (GPL-3.0,
 * https://github.com/MathiasMC/BattleDrones); see NOTICE.
 */
public final class Flight {

    /**
     * A drone type's flight. {@code offsetX} and {@code offsetZ} turn the point beside the owner around them (BattleDrones'
     * position-x and position-z), {@code offsetY} is the height above their feet; the speeds are blocks per tick while
     * pursuing, by distance to the target.
     */
    public record Params(double offsetX, double offsetY, double offsetZ, double closeRange, double closeSpeed,
                         double middleSpeed, double farRange, double farSpeed) {

        public static final Params DEFAULTS = new Params(1.575, 2, 1.575, 5, 0.25, 0.2, 6, 0.14);

        public static Params read(ConfigurationSection s, List<String> problems, String file) {
            if (s == null) {
                return DEFAULTS;
            }
            Params p = new Params(s.getDouble("offset-x", DEFAULTS.offsetX), s.getDouble("offset-y", DEFAULTS.offsetY),
                    s.getDouble("offset-z", DEFAULTS.offsetZ), s.getDouble("close-range", DEFAULTS.closeRange),
                    s.getDouble("close-speed", DEFAULTS.closeSpeed), s.getDouble("middle-speed", DEFAULTS.middleSpeed),
                    s.getDouble("far-range", DEFAULTS.farRange), s.getDouble("far-speed", DEFAULTS.farSpeed));
            for (double v : new double[] {p.offsetX, p.offsetY, p.offsetZ, p.closeRange, p.closeSpeed, p.middleSpeed, p.farRange, p.farSpeed}) {
                if (!Double.isFinite(v) || Math.abs(v) > 64) {
                    problems.add(ConfigProblems.format(file, "flight", null, "has a number that isn't between -64 and 64; using the defaults"));
                    return DEFAULTS;
                }
            }
            if (p.closeSpeed < 0 || p.middleSpeed < 0 || p.farSpeed < 0 || p.closeSpeed > 4 || p.middleSpeed > 4 || p.farSpeed > 4) {
                problems.add(ConfigProblems.format(file, "flight", null, "speeds must be from 0 to 4 blocks per tick; using the defaults"));
                return DEFAULTS;
            }
            return p;
        }
    }

    /** Checks the straight line between two points (same world) for blocks. */
    @FunctionalInterface
    public interface PathCheck {
        boolean clear(Location from, Location to);
    }

    private Flight() {
    }

    /** The point beside the owner the drone keeps to while following, facing where the owner faces. */
    public static Location besideOwner(Location owner, Params p) {
        Location base = owner.clone().add(0, p.offsetY(), 0);
        float yaw = base.getYaw();
        double x = Math.sin(-0.0175 * yaw + p.offsetX()) + base.getX();
        double z = Math.cos(-0.0175 * yaw + p.offsetZ()) + base.getZ();
        Location at = new Location(owner.getWorld(), x, base.getY(), z);
        at.setDirection(owner.getDirection());
        return at;
    }

    /** True if both points are in the same world (null worlds count as the same, for tests). */
    public static boolean sameWorld(Location a, Location b) {
        return a.getWorld() == null || b.getWorld() == null || a.getWorld().equals(b.getWorld());
    }

    /** {@code from} turned to face {@code target} (unchanged when they are at the same point or in other worlds). */
    public static Location facing(Location from, Location target) {
        Location out = from.clone();
        if (target != null && sameWorld(from, target)) {
            Vector d = target.toVector().subtract(from.toVector());
            if (d.lengthSquared() > 1e-9) {
                out.setDirection(d);
            }
        }
        return out;
    }

    /**
     * A new point to circle a target from: a random point of a random ring around it, kept only if nothing solid
     * stands between the drone and that point (the path the drone will really fly). Null when there are no rings or
     * the point picked this time is blocked (the drone waits a tick and tries again).
     */
    public static Location waypoint(Location head, Location target, List<DroneSettings.Ring> rings, RandomGenerator random,
                                    PathCheck path) {
        int total = 0;
        for (DroneSettings.Ring r : rings) {
            total += r.points();
        }
        if (total <= 0 || !sameWorld(head, target)) {
            return null;
        }
        int pick = random.nextInt(total);
        for (DroneSettings.Ring r : rings) {
            if (pick < r.points()) {
                double angle = 2 * Math.PI * pick / r.points();
                Location p = target.clone().add(Math.round(r.radius() * Math.sin(angle)), r.height(),
                        Math.round(r.radius() * Math.cos(angle)));
                return path.clear(head, p) ? p : null;
            }
            pick -= r.points();
        }
        return null;
    }

    /** One step from {@code head} towards {@code to} at the speed for the distance to the target. */
    public static Location step(Location head, Location to, double distanceToTarget, Params p) {
        if (!sameWorld(head, to)) {
            return head.clone();
        }
        double speed = distanceToTarget < p.closeRange() ? p.closeSpeed()
                : distanceToTarget > p.farRange() ? p.farSpeed() : p.middleSpeed();
        Vector d = to.toVector().subtract(head.toVector());
        double len = d.length();
        if (len < 1e-6 || speed <= 0) {
            return head.clone();
        }
        Vector move = d.multiply(Math.min(speed, len) / len);
        return head.clone().add(move);
    }
}
