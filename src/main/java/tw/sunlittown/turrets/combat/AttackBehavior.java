package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.function.IntFunction;

/**
 * How a kind of turret attacks. A type file picks one with {@code attack: <id>}. Built in: burst, siege,
 * slowness, healing.
 */
public interface AttackBehavior {

    /** What an attack may use to pick its own targets. {@code enemies.apply(n)} is the normal choice of up to n enemies. */
    record TargetRequest(Turret turret, TurretType type, LevelStats stats, Location muzzle,
                         IntFunction<List<LivingEntity>> enemies) {
    }

    String id();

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
