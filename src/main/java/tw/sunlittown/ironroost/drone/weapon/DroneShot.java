package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleSupplier;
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
     * at {@link #muzzle}, within a few steps. Only for what players see.
     */
    default Location seenAt(Location at, int step) {
        return at;
    }

    /** Where a beam is seen to leave from now, wherever the drone has flown since the action started. */
    default Location front() {
        return muzzle();
    }

    /** What the drone has been acting on until now. */
    default List<LivingEntity> held() {
        return List.of();
    }

    /** What the loop chose for this action. */
    List<LivingEntity> targets();

    /** The one target the owner locked the drone onto, or null while it chooses for itself. */
    default LivingEntity chosen() {
        return null;
    }

    /**
     * Where the owner looks who flies the drone by hand (one block long), or null for a drone that aims for itself. With
     * one, {@link #targets} may be empty: the shot goes that way then, and only then do the methods below do anything.
     */
    default Vector way() {
        return null;
    }

    /** The first creature or block on the way from {@link #muzzle}, or null within {@code reach} blocks. */
    default BulletHit ahead(Vector along, double reach, double width) {
        return null;
    }

    /** True for the body of a drone this shot may meet. */
    default boolean drone(LivingEntity e) {
        return false;
    }

    /** The ground straight below a point, or the point itself if there is none. */
    default Location floor(Location from) {
        return from;
    }

    /**
     * Who gets the help (health, a shield) given to {@code e} by hand: {@code e}, or the player whose empty body it is.
     * Null for what can't be helped and, unless {@code foes}, for monsters and those the pilot is fighting.
     */
    default LivingEntity patient(LivingEntity e, boolean foes) {
        return e;
    }

    /** The line from the drone to a point. */
    default void beam(Location to) {
    }

    /** The healing beam that the pilot of this drone sees in this tick, up to a point; {@link #pilot} sees no other. */
    default void healBeam(Location to) {
    }

    /** Who flies the drone by hand, or null. */
    default UUID pilot() {
        return null;
    }

    /** {@link #strike} by a bullet or a beam: another drone takes less from it. */
    default DamageResult shoot(LivingEntity target, double damage, Location from) {
        return strike(target, damage, from);
    }

    /** A shot along {@code along} hit a block: a turret there takes the damage. */
    default void strikeBlock(BulletHit hit, Vector along, double damage) {
    }

    /** A blast reaches the turrets around it. */
    default void blastTurrets(Location at, double radius, DoubleSupplier damage) {
    }

    RandomGenerator random();

    /** What the owner chose for this drone in its menu, as it is saved. */
    default Map<String, String> choices() {
        return Map.of();
    }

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
     * True if a blast or a projectile at {@code at} may still hurt {@code e}: it is alive, in the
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

    /** Living entities within {@code radius} of the point; never drone bodies. */
    Collection<LivingEntity> nearby(Location at, double radius);

    /** True if nothing solid is on the straight line between the points. */
    boolean clear(Location from, Location to);

    /**
     * True if the chunk at the point is loaded. A projectile ends quietly before it would step into an unloaded chunk:
     * looking at a block there would make the server load (or even generate) the chunk on the main thread.
     */
    boolean loaded(Location at);

    /** Puts a projectile in the air (tracked every tick). False if it can't be (too many in the air). */
    boolean launch(Projectile projectile);

    /** True while the drone that started this action is still the one out. */
    boolean current();

    /** The sound and particles of the drone firing. */
    void shootEffect();

    /** The sound of the weapon working at a target, without a line. */
    default void struckEffect(LivingEntity target) {
    }

    /** The next piece (from 0) of the sound a beam makes all the time it is on. */
    default void humEffect(int piece) {
    }

    /** The sound of a beam going out. */
    default void stoppedEffect() {
    }

    /** The line from the drone to a target. */
    void beam(LivingEntity target, boolean hit);

    /** The particle of the weapon's line, as its file names it. */
    default String particle() {
        return "";
    }

    /** The weapon's damage type (death messages, armour). */
    String damageType();

    Visuals visuals();

    EntityActions actions();

    /** A projectile a drone weapon fired, moved once every tick until it is done. */
    interface Projectile {
        /** One tick. Returns true when it is done (it hit, landed or ran out of time). */
        boolean step();

        /** Where it is now (for limits and messages). */
        Location location();

        /** Whose it is, or null if nobody can say. */
        default java.util.UUID owner() {
            return null;
        }

        /** Where it flies to as far as is known: its target or where it will land; null for unknown. */
        default Location goal() {
            return null;
        }

        /** It is out of the air, however it ended: whatever showed it goes. */
        default void gone() {
        }
    }
}
