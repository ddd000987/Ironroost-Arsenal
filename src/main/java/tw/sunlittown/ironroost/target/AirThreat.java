package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.UUID;

/** Something in the air besides creatures that an anti-air gun can shoot down: a rocket, a shell, TNT, a drone. */
public interface AirThreat {

    enum Kind { ROCKET, EMP, MISSILE, SHELL, TNT, FIREBALL, DRONE }

    Kind kind();

    /** What it is, the same object as long as it is in the air (its hits are counted by it). */
    Object key();

    /** The player it belongs to, or null for nobody's. */
    UUID owner();

    /** Where it is now. */
    Location at();

    /** True if it will come within {@code radius} of the place, as far as can be told now. */
    boolean comesNear(Location place, double radius);

    /** Takes it out of the air without doing any harm. */
    void shotDown();

    /** Ticks of its flight that {@link #passes} looks ahead. */
    int AHEAD_TICKS = 100;

    /** True if something that flies on from {@code at} comes within {@code radius} of the place. */
    static boolean passes(Location at, Vector motion, double gravity, double drag, Location place, double radius) {
        // plain numbers instead of vectors: every anti-air turret asks this about everything in the air on every tick
        double r2 = radius * radius;
        double x = place.getX() - at.getX(), y = place.getY() - at.getY(), z = place.getZ() - at.getZ(); // still to go
        double vx = motion.getX(), vy = motion.getY(), vz = motion.getZ();
        for (int i = 0; i < AHEAD_TICKS; i++) {
            // the nearest point of this tick's way
            double length2 = vx * vx + vy * vy + vz * vz;
            double share = length2 < 1e-9 ? 0 : Math.clamp((x * vx + y * vy + z * vz) / length2, 0, 1);
            double dx = x - vx * share, dy = y - vy * share, dz = z - vz * share;
            if (dx * dx + dy * dy + dz * dz <= r2) {
                return true;
            }
            x -= vx;
            y -= vy;
            z -= vz;
            vx *= drag;
            vy = (vy - gravity) * drag;
            vz *= drag;
        }
        return false;
    }
}
