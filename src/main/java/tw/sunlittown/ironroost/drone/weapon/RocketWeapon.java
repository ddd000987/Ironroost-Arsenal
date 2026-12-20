package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * The rocket drone ({@code rocket}): a rocket flies in a straight line at {@code speed} blocks a tick towards where
 * its target was when it left, and explodes as {@link MissileWeapon} says. Everyone the blast may hurt takes their own
 * damage roll (as the original did). The server's own explosion never adds damage or knockback (plan R05).
 *
 * <p>Its behaviour is rewritten from the rocket drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class RocketWeapon extends MissileWeapon {

    public static final String ID = "rocket";

    @Override
    public String id() {
        return ID;
    }

    @Override
    Location next(Flight f) {
        Vector v = Ballistics.towards(f.start, f.aimedAt, Math.max(0.01, f.shot.number(ID, "speed", 0.3)));
        if (v.lengthSquared() == 0) {
            return null;
        }
        return f.start.clone().add(v.multiply(f.tick));
    }
}
