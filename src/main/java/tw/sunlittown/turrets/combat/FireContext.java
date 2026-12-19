package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Damager;
import tw.sunlittown.turrets.platform.Effects;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Everything an attack needs for one volley. An attack calls {@link #fired()} once for every shot it really fires
 * (a shot leaves the muzzle, a shell is launched, a friend is really healed): only those are paid for.
 */
public record FireContext(Turret turret, TurretType type, LevelStats stats, Location muzzle,
                          List<LivingEntity> targets, Damager damager, Effects effects, CombatHooks hooks,
                          RandomGenerator random, Volley volley) {

    /** Counts the shots of one volley. */
    public static final class Volley {
        private int fired;

        public int fired() {
            return fired;
        }
    }

    public FireContext(Turret turret, TurretType type, LevelStats stats, Location muzzle, List<LivingEntity> targets,
                       Damager damager, Effects effects, CombatHooks hooks, RandomGenerator random) {
        this(turret, type, stats, muzzle, targets, damager, effects, hooks, random, new Volley());
    }

    /**
     * One shot was really fired. Never more than the volley's targets: a shot beyond what was paid for in advance
     * isn't counted.
     */
    public void fired() {
        if (volley.fired < targets.size()) {
            volley.fired++;
        }
    }

    /** Shots really fired so far in this volley. */
    public int shotsFired() {
        return volley.fired;
    }

    /**
     * Applies damage modifiers, deals the damage (marked as turret damage, see {@link TurretDamage}) and
     * tells hit listeners. Returns the damage dealt.
     */
    public double hit(LivingEntity target, double baseDamage) {
        return hit(target, baseDamage, muzzle);
    }

    /** Like {@link #hit(LivingEntity, double)}, but the damage comes from another point (a shell landing). */
    public double hit(LivingEntity target, double baseDamage, Location from) {
        HitNotes.reset(false, from);
        double damage = baseDamage;
        for (CombatHooks.DamageModifier m : hooks.damageModifiers) {
            damage = m.modify(this, target, damage);
        }
        final double dealt = Math.max(0, damage);
        if (dealt > 0) {
            String damageType = hooks.damageType.damageType(type);
            TurretDamage.run(turret, () -> damager.damage(target, dealt, type, from, damageType));
        }
        for (CombatHooks.HitListener l : hooks.hitListeners) {
            l.onHit(this, target, dealt);
        }
        return dealt;
    }

    /**
     * Heals a friend: applies heal modifiers (critical heals…), heals (never above their max health) and
     * tells heal listeners. Returns how much was actually healed.
     */
    public double heal(LivingEntity target, double baseAmount) {
        HitNotes.reset(true, muzzle);
        double amount = baseAmount;
        for (CombatHooks.DamageModifier m : hooks.healModifiers) {
            amount = m.modify(this, target, amount);
        }
        double healed = amount > 0 ? damager.heal(target, amount) : 0;
        for (CombatHooks.HitListener l : hooks.healListeners) {
            l.onHit(this, target, healed);
        }
        return healed;
    }

    /** Tells miss listeners that a shot at this target missed. */
    public void miss(LivingEntity target) {
        for (CombatHooks.MissListener l : hooks.missListeners) {
            l.onMiss(this, target);
        }
    }
}
