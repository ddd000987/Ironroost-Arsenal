package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.target.Purpose;

import java.util.List;

/**
 * The drone side of a weapon behavior: what a drone does with the targets the shared
 * combat loop gave it. It is attached to the behavior's id in the {@code WeaponRegistry}, and the loop looks it up
 * there by the weapon's behavior. A drone weapon never pays for anything, wears the drone or destroys it: it calls
 * {@link DroneShot#fired()} for each action that really happened, and the loop pays for exactly those, wears the
 * drone by the rounds really used and handles its death, the same way for every weapon.
 */
public interface DroneWeapon {

    /** How the drone finds what to act on. */
    enum Aiming {
        /** Enemies, picked by the shared target rules (or one picked by hand). */
        ENEMIES,
        /** Friends picked by the weapon itself ({@link #choose}); one picked by hand must pass {@link #refusal}. */
        FRIENDS,
        /** Nothing: the weapon works from server events (a shield). The loop never scans for it. */
        PASSIVE
    }

    /** The behavior id, the same as the turret side's when there is one. */
    String id();

    /** What the weapon does to its targets: the rules the shared target policy applies. */
    default Purpose purpose() {
        return Purpose.DAMAGE;
    }

    default Aiming aiming() {
        return Aiming.ENEMIES;
    }

    /** For {@link Aiming#FRIENDS}: up to {@code max} friends to act on, best first. */
    default List<LivingEntity> choose(DroneShot shot, int max) {
        return List.of();
    }

    /**
     * Why the weapon won't act on a candidate the shared rules allow, or null. Asked for targets picked by hand and
     * just before each action, so a friend who turned into an enemy is not healed.
     */
    default String refusal(DroneShot shot, LivingEntity candidate) {
        return null;
    }

    /**
     * Ticks until the next action of a weapon with this cooldown. A beam that is always on acts more often than its
     * cooldown, and calls {@link DroneShot#fired()} only once in each.
     */
    default int actionTicks(int cooldown) {
        return cooldown;
    }

    /**
     * True for a weapon that fires where the pilot of a drone flown by hand looks ({@link DroneShot#way}), at nobody in
     * particular. Any other then gets the one they look at as its target, if it may act on them.
     */
    default boolean firesAhead() {
        return false;
    }

    /** Every tick while the pilot of a drone flown by hand uses it, even while it rests: a beam goes where they look now. */
    default void held(DroneShot shot) {
    }

    /**
     * Acts once on {@link DroneShot#targets()}. Calls {@link DroneShot#fired()} once for each action that really
     * happened (a shot fired, a projectile launched, a friend really healed …). Returns how many were effective.
     */
    int fire(DroneShot shot);
}
