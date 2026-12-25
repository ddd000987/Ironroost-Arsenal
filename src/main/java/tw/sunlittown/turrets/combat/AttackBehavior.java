package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.WeaponBehavior;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * How a turret's weapon fires: the turret side of a {@link WeaponBehavior}. A weapon file picks one with
 * {@code behavior: <id>}. Built in: hitscan, siege, freeze, healing.
 */
public interface AttackBehavior extends WeaponBehavior {

    /** What an attack may use to pick its own targets. {@code enemies.apply(n)} is the normal choice of up to n enemies,
     * {@code held} what the turret has been acting on until now, {@code taken} what other turrets deal with already. */
    record TargetRequest(Turret turret, TurretType type, LevelStats stats, Location muzzle,
                         IntFunction<List<LivingEntity>> enemies, List<LivingEntity> held,
                         java.util.function.Predicate<LivingEntity> taken) {
    }

    @Override
    String id();

    /** Turret attacks work on turrets; one that drones can carry too says so. */
    @Override
    default Set<UnitKind> kinds() {
        return Set.of(UnitKind.TURRET);
    }

    /** What the attack does to its targets: hurts them (most) or heals them (healing). */
    default tw.sunlittown.ironroost.target.Purpose purpose() {
        return tw.sunlittown.ironroost.target.Purpose.DAMAGE;
    }

    /**
     * Picks the targets for the next volley, or returns null to use the normal choice (up to
     * {@code max-targets} enemies the turret's settings allow). Healing turrets pick friends here.
     */
    default List<LivingEntity> chooseTargets(TargetRequest request) {
        return null;
    }

    /** Damage it does to one target in a second, about; {@link Teamwork} counts with it. */
    default double damagePerSecond(LevelStats stats) {
        return stats.damage() * stats.accuracy() * 20 / Math.max(1, stats.cooldownTicks());
    }

    /** True if it is there to freeze its targets rather than to kill them. */
    default boolean freezes() {
        return false;
    }

    /** Damage already flying to this target from turrets of the same owner, if the attack knows. */
    default double onTheWay(Turret turret, LivingEntity target) {
        return 0;
    }

    /** How many times the weapon's rounds-per-shot the next shot at these targets costs; 0 to hold fire for now. */
    default int shotCost(Turret turret, TurretType type, LevelStats stats, Location muzzle, List<LivingEntity> targets) {
        return 1;
    }

    /** Whether the target the turret is shooting at now may stay its target when it finds {@code others}, best first. */
    default boolean staysOn(LivingEntity held, LevelStats stats, Location muzzle, List<LivingEntity> others) {
        return true;
    }

    /**
     * Ticks until the next volley of a weapon with this cooldown. A beam that is always on acts more often than its
     * cooldown, and calls {@link FireContext#fired()} only once in each.
     */
    default int actionTicks(int cooldown) {
        return cooldown;
    }

    /** Fires one volley at the chosen targets. Returns how many targets were hit. */
    int fire(FireContext ctx);
}
