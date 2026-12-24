package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.UUID;

/** Something in the air besides creatures that an anti-air gun can shoot down: a rocket, a shell, TNT, a drone. */
public interface AirThreat {

    enum Kind { ROCKET, MISSILE, SHELL, TNT, FIREBALL, DRONE }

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
        double r2 = radius * radius;
        Vector p = at.toVector(), v = motion.clone(), goal = place.toVector();
        for (int i = 0; i < AHEAD_TICKS; i++) {
            // the nearest point of this tick's way
            double length2 = v.lengthSquared();
            double share = length2 < 1e-9 ? 0 : Math.clamp(goal.clone().subtract(p).dot(v) / length2, 0, 1);
            if (p.clone().add(v.clone().multiply(share)).distanceSquared(goal) <= r2) {
                return true;
            }
            p.add(v);
            v.setY(v.getY() - gravity).multiply(drag);
        }
        return false;
    }
}
