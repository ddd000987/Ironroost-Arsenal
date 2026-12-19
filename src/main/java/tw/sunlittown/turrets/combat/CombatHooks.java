package tw.sunlittown.turrets.combat;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Places where later features plug into firing without touching the attack code:
 * <ul>
 *   <li>{@link FireGate}: may a turret fire at all now (owner offline, out of ammo, blocked world…)</li>
 *   <li>{@link ShotLimit}: how many targets the next volley may shoot (ammo)</li>
 *   <li>{@link DamageModifier}: change the damage of one hit (critical hits, armour…)</li>
 *   <li>{@link HitListener}: after a hit landed (potion effects, knockback, damage numbers…)</li>
 *   <li>{@link AfterFire}: after a volley (use up ammo, turn the turret's head…)</li>
 *   <li>healModifiers / healListeners: the same as damage modifiers and hit listeners, for healing turrets</li>
 *   <li>{@link MissListener}: a shot that missed (damage numbers)</li>
 *   <li>{@link #damageType}: which damage type a hit is dealt as (armour rules may change it)</li>
 * </ul>
 */
public final class CombatHooks {

    public interface FireGate {
        String id();
        boolean canFire(Turret turret, TurretType type);
    }

    /** How many targets a turret may shoot at in its next volley (for example, only as many as it has ammo for). */
    public interface ShotLimit {
        String id();
        int maxShots(Turret turret, TurretType type);
    }

    public interface DamageModifier {
        String id();
        double modify(FireContext ctx, LivingEntity target, double damage);
    }

    public interface HitListener {
        String id();
        void onHit(FireContext ctx, LivingEntity target, double damage);
    }

    public interface AfterFire {
        String id();
        void afterFire(FireContext ctx, int shots, int hits);
    }

    /** A shot that missed its target. */
    public interface MissListener {
        String id();
        void onMiss(FireContext ctx, LivingEntity target);
    }

    /** Picks the damage type a turret's hit is dealt as (e.g. "minecraft:arrow"). */
    @FunctionalInterface
    public interface DamageTypeChooser {
        String damageType(TurretType type);
    }

    public final List<FireGate> gates = new CopyOnWriteArrayList<>();
    public final List<ShotLimit> shotLimits = new CopyOnWriteArrayList<>();
    public final List<DamageModifier> damageModifiers = new CopyOnWriteArrayList<>();
    public final List<HitListener> hitListeners = new CopyOnWriteArrayList<>();
    public final List<AfterFire> afterFire = new CopyOnWriteArrayList<>();
    public final List<DamageModifier> healModifiers = new CopyOnWriteArrayList<>();
    public final List<HitListener> healListeners = new CopyOnWriteArrayList<>();
    public final List<MissListener> missListeners = new CopyOnWriteArrayList<>();
    public volatile DamageTypeChooser damageType = TurretType::damageType;

    public boolean mayFire(Turret turret, TurretType type) {
        for (FireGate g : gates) {
            if (!g.canFire(turret, type)) {
                return false;
            }
        }
        return true;
    }

    /** The smallest limit any feature sets, or Integer.MAX_VALUE. */
    public int maxShots(Turret turret, TurretType type) {
        int max = Integer.MAX_VALUE;
        for (ShotLimit l : shotLimits) {
            max = Math.min(max, l.maxShots(turret, type));
        }
        return max;
    }
}
