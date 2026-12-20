package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.target.Aim;

/**
 * The fire-and-forget missile drone ({@code homing_missile}): the missile turns towards its target every tick, at
 * {@code speed} blocks a tick. Every step it checks its target again: one that died with {@code self-destruct} on
 * makes it explode where it is; one that left the world, can no longer be hurt where it is (it became a friend, went
 * into a no-PvP area …) or vanished makes it fall away quietly. It never turns towards anyone else.
 *
 * <p>The original did all its damage with the server's own explosion; here the explosion's damage is the plugin's
 * own (min to max, within {@code splash-radius}, each victim checked by the rules), which is a balance change. With
 * {@code explosion: false} the missile does no damage at all, as the original then did.
 *
 * <p>Its behaviour is rewritten from the F&amp;F missile drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class HomingMissileWeapon extends MissileWeapon {

    public static final String ID = "homing_missile";

    @Override
    public String id() {
        return ID;
    }

    @Override
    boolean hurts(DroneShot shot) {
        return shot.section(ID).getBoolean("explosion", true);
    }

    @Override
    boolean fizzles(Flight f) {
        if (f.target.isDead()) {
            return !f.selfDestruct; // a dead target ends it: with self-destruct it explodes in step()
        }
        return !f.target.isValid() || !tw.sunlittown.ironroost.drone.Flight.sameWorld(f.at, f.target.getLocation())
                || !f.shot.stillTarget(f.target, Aim.point(f.target));
    }

    @Override
    Location next(Flight f) {
        Vector v = Ballistics.towards(f.at, Aim.point(f.target), Math.max(0.01, f.shot.number(ID, "speed", 0.2)));
        if (v.lengthSquared() == 0) {
            return null;
        }
        return f.at.clone().add(v);
    }
}
