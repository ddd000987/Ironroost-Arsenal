package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * One action of one drone as its weapon sees it (the drone counterpart of the turrets' {@code FireContext}): the
 * targets, the numbers of its level, and the only ways a weapon may affect the world. Damage always goes through
 * {@link #strike} in the owner's name, and does nothing once the drone that fired is gone (put away, moved to a new
 * body, destroyed), so a projectile still in the air when that happens lands without effect.
 */
public interface DroneShot {

    UUID unitId();

    /** The owner (always online while the drone is out). */
    Player owner();

    String typeId();

    /** The weapon id used by this drone, or {@code null} when unknown. */
    default String weaponId() {
        return null;
    }

    /** The drone's level. */
    int level();

    /** The numbers of the drone's group and level. */
    StatValues values();

    /** Where the drone shoots from, as it was when the action started. */
    Location muzzle();

    /**
     * Where a projectile is seen on its way: it leaves the drone's visible front and joins its real path, which starts
     * at {@link #muzzle}, within a few steps. For particles only.
     */
    default Location seenAt(Location at, int step) {
        return at;
    }

    /** What the loop chose for this action. */
    List<LivingEntity> targets();

    RandomGenerator random();

    /** A section of the drone's settings (its file laid over its weapon's), never null. */
    ConfigurationSection section(String name);

    /**
     * A number of the weapon: the level's own value when it sets {@code key}, else {@code <behavior>.<key>} of the
     * drone's settings, else {@code fallback}. Lets a level change any number of its weapon.
     */
    double number(String behavior, String key, double fallback);

    /** One action really happened: it is paid for. Never more than the targets the loop gave. */
    void fired();

    /** Damage in the owner's name; says whether the server really dealt it. Nothing once the drone is gone. */
    DamageResult strike(LivingEntity target, double damage, Location from);

    /** Heals a friend up to its maximum; returns how much it really healed. Nothing once the drone is gone. */
    double heal(LivingEntity target, double amount);

    /**
     * True if a blast or a projectile at {@code at} may still hurt {@code e} (plan 5.2 step 8): it is alive, in the
     * same world, and passes the rules again where the shot landed. {@code mode} says who a blast may hurt; the
     * aimed-at target gets no exception.
     */
    boolean mayHit(LivingEntity e, Location at, SiegeAttack.Splash mode, LivingEntity aimedAt);

    /** True if {@code e} still passes this weapon's rules from the drone (for a projectile that follows it). */
    boolean stillTarget(LivingEntity e, Location at);

    /** True if {@code e} is one of the owner's friends by these rules (the owner, their friends list, pets …). */
    boolean friend(LivingEntity e, tw.sunlittown.ironroost.target.Friends.Who who);

    /** True if no wall stands between the drone and {@code e}. */
    boolean sees(LivingEntity e);

    /** True if a vanish plugin hides this player from the drone's owner. */
    boolean hidden(org.bukkit.entity.Player p);

    /** Living entities within {@code radius} of the point; never drone bodies. */
    Collection<LivingEntity> nearby(Location at, double radius);

    /** True if nothing solid is on the straight line between the points. */
    boolean clear(Location from, Location to);

    /** True if the block at the point is solid. */
    boolean solid(Location at);

    /**
     * True if the chunk at the point is loaded. A projectile ends quietly before it would step into an unloaded chunk:
     * looking at a block there would make the server load (or even generate) the chunk on the main thread (plan 5.1).
     */
    boolean loaded(Location at);

    /** Puts a projectile in the air (tracked every tick). False if it can't be (too many in the air). */
    boolean launch(Projectile projectile);

    /** True while the drone that started this action is still the one out. */
    boolean current();

    /** The sound and particles of the drone firing. */
    void shootEffect();

    /** The line from the drone to a target. */
    void beam(LivingEntity target, boolean hit);

    /** The weapon's damage type (death messages, armour). */
    String damageType();

    Visuals visuals();

    EntityActions actions();

    /** A message to the owner (a key under {@code drone.}). */
    void tell(String key, Object... placeholders);

    /** The owner's target picked by hand is let go (and any pursuit ends). */
    void dropTarget();

    /** Moves the owner to a point; false if it didn't happen (another plugin cancelled it, no world …). */
    boolean teleportOwner(Location to);

    /** A projectile a drone weapon fired, moved once every tick until it is done. */
    interface Projectile {
        /** One tick. Returns true when it is done (it hit, landed or ran out of time). */
        boolean step();

        /** Where it is now (for limits and messages). */
        Location location();
    }
}
