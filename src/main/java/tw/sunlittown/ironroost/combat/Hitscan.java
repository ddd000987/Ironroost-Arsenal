package tw.sunlittown.ironroost.combat;

import org.bukkit.entity.LivingEntity;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The {@code hitscan} weapon behavior (an instant hit, no flying projectile), written once for every kind of unit:
 * the burst turret and the machine-gun drone fire through here. Each target gets one shot; a shot can miss by
 * {@code accuracy}; a shot that misses was still fired and is paid for; a hit counts only when the server really
 * dealt it (plan section 5.3).
 */
public final class Hitscan {

    public static final String ID = "hitscan";

    /** One volley as the unit that fires it sees it. */
    public interface Shot {
        List<LivingEntity> targets();

        /** 0 to 1; 1 never misses. */
        double accuracy();

        RandomGenerator random();

        /** The damage of one hit (a bonus roll, if the weapon has one). */
        double rollDamage();

        /** The sound and particles of the volley leaving the muzzle. */
        void shootEffect();

        /** The line from the muzzle to one target. */
        void beam(LivingEntity target, boolean hit);

        /** One shot was really fired (it is paid for). */
        void fired();

        /** One hit through the unit's damage path; tells whether the server dealt it. */
        DamageResult strike(LivingEntity target, double damage);

        /** A shot at this target missed. */
        void miss(LivingEntity target);
    }

    private Hitscan() {
    }

    /** Fires one volley. Returns how many targets were really hit. */
    public static int fire(Shot shot) {
        List<LivingEntity> targets = shot.targets();
        if (targets.isEmpty()) {
            return 0;
        }
        shot.shootEffect();
        int hits = 0;
        double accuracy = shot.accuracy();
        for (LivingEntity target : targets) {
            boolean hit = accuracy >= 1.0 || shot.random().nextDouble() < accuracy;
            shot.beam(target, hit);
            shot.fired(); // a shot that misses was still fired
            if (hit) {
                if (shot.strike(target, shot.rollDamage()).effective()) {
                    hits++; // a hit another plugin cancelled doesn't count
                }
            } else {
                shot.miss(target);
            }
        }
        return hits;
    }
}
