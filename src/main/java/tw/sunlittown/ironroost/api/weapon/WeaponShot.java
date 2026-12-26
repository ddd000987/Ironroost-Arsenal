package tw.sunlittown.ironroost.api.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * One action of a drone, as a {@link CustomDroneWeapon} sees it: the targets Ironroost-Arsenal chose, the numbers of the
 * drone's level, and the ways the weapon may affect the world. Damage goes through {@link #strike} in the owner's
 * name (so protection plugins see who is attacking) and does nothing once the drone that fired is gone.
 */
public interface WeaponShot {

    /** The drone's unit id (the same as {@code UnitView.unitId()}). */
    UUID droneId();

    /** The owner; online while the drone is out. */
    Player owner();

    /** The drone type's id. */
    String droneType();

    /** The drone's level. */
    int level();

    /** Where the drone shoots from, as it was when the action started. */
    Location muzzle();

    /** What Ironroost-Arsenal chose for this action (never more than the weapon's max-targets). */
    List<LivingEntity> targets();

    /** One damage roll of the drone's level (its damage, up to its maximum with its bonus chance). */
    double rollDamage();

    /**
     * A number of the weapon: the level's own value when it sets {@code key}, else {@code <weapon id>.<key>} of the
     * drone's settings, else {@code fallback}.
     */
    double number(String key, double fallback);

    /** One action really happened: it is paid for. Never more than the targets this shot was given. */
    void fired();

    /**
     * Damage in the owner's name. True if the server really dealt it (not cancelled, not blocked, still current). The
     * drone's rules for whom it may hurt are asked again now, so a hit that comes later than the shot is refused when the
     * target can't be hurt any more (it reached an area without PvP).
     */
    boolean strike(LivingEntity target, double damage);

    /** Heals up to the maximum health; returns how much it really healed. Nothing once the drone is gone. */
    double heal(LivingEntity target, double amount);

    /** True while the drone that started this action is still the one out. */
    boolean current();

    /** The drone's own sound and particles of firing. */
    void shootEffect();

    /** A line from the drone to a target. */
    void beam(LivingEntity target, boolean hit);
}
