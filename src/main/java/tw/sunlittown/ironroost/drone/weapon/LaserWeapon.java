package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;

/**
 * The laser drone ({@code laser}): an instant beam at its target, fired like every hitscan weapon. With
 * {@code laser.push} above 0 (or a level's own {@code push}) a target it really hurt is pushed away from the drone.
 */
public final class LaserWeapon extends HitscanWeapon {

    public static final String ID = "laser";

    @Override
    public String id() {
        return ID;
    }

    @Override
    protected void hit(DroneShot shot, LivingEntity target, DamageResult r) {
        if (!r.effective()) {
            return;
        }
        double push = BlastProjectile.setting(shot, ID, "push", 0, 0, 4);
        if (push > 0) {
            shot.actions().push(target, shot.muzzle(), push, BlastProjectile.setting(shot, ID, "push-up", 0.1, 0, 2));
        }
    }
}
