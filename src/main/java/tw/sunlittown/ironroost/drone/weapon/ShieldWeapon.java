package tw.sunlittown.ironroost.drone.weapon;

import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.weapon.StatValues;

import java.util.random.RandomGenerator;

/**
 * The shield drone ({@code shield}): takes part of the hits on its owner ({@code DronesCore#shieldHit}). The damage
 * numbers of its levels mean shares of a hit here.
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

    /** The share of one hit this shield takes: 0 (nothing) to 1 (all of it). */
    public double share(StatValues values, RandomGenerator random) {
        double share = values.rollDamage(random);
        return share > 0 ? Math.min(1, share) : 0; // NaN is no share either
    }

    /** Nothing: the loop never fires a passive weapon. */
    @Override
    public int fire(DroneShot shot) {
        return 0;
    }
}
