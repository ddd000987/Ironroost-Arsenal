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
 *   <li>{@link ShotLimit}: how many targets the next volley may shoot</li>
 *   <li>{@link Charger}: pays for a volley: sets aside what the planned shots cost, then pays only for the shots
 *       really fired (ammo)</li>
 *   <li>{@link DamageModifier}: change the damage of one hit (critical hits, armour…)</li>
 *   <li>{@link HitListener}: after a hit landed (potion effects, knockback, damage numbers…)</li>
 *   <li>{@link AfterFire}: after a volley has been paid for (turn the turret's head…)</li>
 *   <li>healModifiers / healListeners: the same as damage modifiers and hit listeners, for healing turrets</li>
 *   <li>{@link MissListener}: a shot that missed (damage numbers)</li>
 *   <li>{@link RefusedListener}: a hit the server didn't deal (cancelled); nothing that follows a hit happens then</li>
 *   <li>{@link #damageType}: which damage type a hit is dealt as (armour rules may change it)</li>
 *   <li>{@link #barrelEnd}: where shots are seen to leave from (the turning head knows its barrel)</li>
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

    /** After a volley. {@code shots} is the shots really fired (and paid for), {@code hits} those that hit. */
    public interface AfterFire {
        String id();
        void afterFire(FireContext ctx, int shots, int hits);
    }

    /**
     * Pays for a volley (plan section 4.3). Before firing, {@link #begin} sets aside what up to {@code planned} shots
     * cost and says how many may fire; after firing, the ticker calls {@link Charge#settle} exactly once with the
     * shots really fired, also when the attack failed half way, so only those are paid for and the rest is given
     * back. Returns null when this turret pays nothing.
     */
    public interface Charger {
        String id();
        Charge begin(Turret turret, TurretType type, int planned);
    }

    /** What a {@link Charger} set aside: how many shots may fire, and how to pay for those fired. */
    public record Charge(int allowed, java.util.function.IntConsumer settle) {
        public void settle(int fired) {
            settle.accept(fired);
        }
    }

    /** A hit whose damage the server didn't deal (cancelled by a plugin, or no damage event came back). */
    public interface RefusedListener {
        String id();
        void onRefused(FireContext ctx, LivingEntity target, tw.sunlittown.ironroost.combat.DamageResult result);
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

    /** Told of each hit whose damage really reached its target, with what became of it (a kill, for the API). */
    @FunctionalInterface
    public interface StrikeListener {
        void struck(FireContext ctx, org.bukkit.entity.LivingEntity target, tw.sunlittown.ironroost.combat.DamageResult result);
    }

    public final List<StrikeListener> strikeListeners = new CopyOnWriteArrayList<>();
    public final List<Charger> chargers = new CopyOnWriteArrayList<>();
    public final List<DamageModifier> healModifiers = new CopyOnWriteArrayList<>();
    public final List<HitListener> healListeners = new CopyOnWriteArrayList<>();
    public final List<MissListener> missListeners = new CopyOnWriteArrayList<>();
    public final List<RefusedListener> refusedListeners = new CopyOnWriteArrayList<>();
    public volatile DamageTypeChooser damageType = TurretType::damageType;
    /** Where the shots of a volley are seen to leave from ({@link FireContext#barrelEnd()}); null for the muzzle. */
    public volatile java.util.function.Function<FireContext, org.bukkit.Location> barrelEnd = ctx -> null;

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
