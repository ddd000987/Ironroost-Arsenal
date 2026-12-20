package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * The flight paths of drone projectiles (shared by the rocket, the mortar and the homing missile): a straight line
 * at a fixed speed, and the mortar's arc. Pure maths on locations; a zero-length path never divides by zero.
 *
 * <p>Its behaviour is rewritten from the mortar drone's arc in MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class Ballistics {

    private Ballistics() {
    }

    /** The step that moves {@code speed} blocks from {@code from} towards {@code to}; a zero vector if they meet. */
    public static Vector towards(Location from, Location to, double speed) {
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 1e-6 || speed <= 0) {
            return new Vector();
        }
        return d.multiply(speed / len);
    }

    /**
     * The mortar's arc (as the original drew it): after {@code tick} of {@code flightTicks} the shell is that share of
     * the way along the line from {@code start} to {@code end}, raised by a parabola that is 0 at both ends and
     * {@code length / heightDivisor} at the middle. Past the end it stays at {@code end}.
     */
    public static Location arc(Location start, Location end, int tick, int flightTicks, double heightDivisor) {
        Vector line = end.toVector().subtract(start.toVector());
        double length = line.length();
        if (length < 1e-6 || flightTicks <= 0) {
            return end.clone();
        }
        double t = Math.max(0, Math.min(1, tick / (double) flightTicks));
        double height = length / Math.max(0.05, heightDivisor);
        double x = t * length - length / 2;
        double pitch = 4 * height / (length * length);
        double y = -pitch * x * x + height;
        return start.clone().add(line.multiply(t)).add(0, y, 0);
    }
}
