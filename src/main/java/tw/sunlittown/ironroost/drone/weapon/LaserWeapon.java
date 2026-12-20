package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;

/**
 * The laser drone ({@code laser}): an instant beam at its target, through the shared hitscan algorithm. Its line is
 * only a picture: it is drawn once and never deals damage of its own (the original drew it a few ticks late and
 * could not hurt anything with it either). With {@code laser.knockback} above 0, a target that was really hit is
 * pushed away from the drone.
 *
 * <p>Its behaviour is rewritten from the laser drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class LaserWeapon extends HitscanWeapon {

    public static final String ID = "laser";

    @Override
    public String id() {
        return ID;
    }

    @Override
    protected void hit(DroneShot shot, LivingEntity target, DamageResult r) {
        double knockback = shot.number(ID, "knockback", 0);
        if (knockback != 0 && r.effective()) {
            shot.actions().push(target, shot.muzzle(), knockback, 0);
        }
    }
}
