package tw.sunlittown.ironroost.drone.weapon;

import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.weapon.StatValues;

import java.util.random.RandomGenerator;

/**
 * The shield generator drone ({@code shield}): it never looks for targets. When an entity hurts its owner, it takes a
 * share of that hit (a roll of the damage numbers, 0.2 to 0.3 = 20 to 30 %), then rests for {@code cooldown-ticks}
 * (the original's 8 seconds = 160 ticks). The share is taken off the hit before armour, so armour is never counted
 * twice (the original took it off the hit after armour and armour then applied again). It is paid for (and the rest
 * starts) only when the hit really happened: a hit another plugin cancelled costs nothing. The drone loop's shared
 * payment does that ({@code DronesCore#shieldHit} and {@code shieldDone}).
 *
 * <p>Its behaviour is rewritten from the shield generator drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class ShieldWeapon implements DroneWeapon {

    public static final String ID = "shield";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Purpose purpose() {
        return Purpose.SHIELD;
    }

    @Override
    public Aiming aiming() {
        return Aiming.PASSIVE;
    }

    /** The share of a hit this shield takes, 0 to 1. */
    public double share(StatValues values, RandomGenerator random) {
        return Math.max(0, Math.min(1, values.rollDamage(random)));
    }

    @Override
    public int fire(DroneShot shot) {
        return 0; // works from hits on its owner, never from the loop
    }
}
