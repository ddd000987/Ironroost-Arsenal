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
 * {@code behavior: <id>}. Built in: hitscan, siege, slowness, healing.
 */
public interface AttackBehavior extends WeaponBehavior {

    /** What an attack may use to pick its own targets. {@code enemies.apply(n)} is the normal choice of up to n enemies. */
    record TargetRequest(Turret turret, TurretType type, LevelStats stats, Location muzzle,
                         IntFunction<List<LivingEntity>> enemies) {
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

    /** Fires one volley at the chosen targets. Returns how many targets were hit. */
    int fire(FireContext ctx);
}
