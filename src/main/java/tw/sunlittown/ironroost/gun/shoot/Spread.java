package tw.sunlittown.ironroost.gun.shoot;

import org.bukkit.util.Vector;

import java.util.random.RandomGenerator;

/**
 * The direction of one shot: where the player looks, moved at random by the spread (WeaponMechanics'
 * {@code Spread#getNormalizedSpreadDirection}, MIT, see NOTICE). Each of x, y and z gets its own random offset from
 * {@code -spread} to {@code spread} before the direction is normalised, exactly as WeaponMechanics does it, so the
 * same numbers in a gun file feel the same. Pure maths.
 */
public final class Spread {

    private Spread() {
    }

    /** The unit vector a player with this yaw and pitch (degrees, Minecraft's) looks along. */
    public static Vector look(double yawDegrees, double pitchDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        double xz = Math.cos(pitch);
        return new Vector(-xz * Math.sin(yaw), -Math.sin(pitch), xz * Math.cos(yaw));
    }

    /** The look direction moved by up to {@code spread} on each axis and normalised. {@code spread} 0 is the look itself. */
    public static Vector direction(double yawDegrees, double pitchDegrees, double spread, RandomGenerator random) {
        Vector look = look(yawDegrees, pitchDegrees);
        double s = Math.max(0, spread);
        if (s == 0) {
            return look.normalize();
        }
        Vector d = look.add(new Vector(range(random, s), range(random, s), range(random, s)));
        if (d.lengthSquared() < 1e-12) {
            return look(yawDegrees, pitchDegrees);
        }
        return d.normalize();
    }

    private static double range(RandomGenerator random, double s) {
        return -s + random.nextDouble() * 2 * s;
    }
}
