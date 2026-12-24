package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Damager;
import tw.sunlittown.turrets.platform.Effects;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

/**
 * Everything an attack needs for one volley. An attack calls {@link #fired()} once for every shot it really fires
 * (a shot leaves the muzzle, a shell is launched, a friend is really healed): only those are paid for. Shots that land
 * later (shells) check {@link #sourceStillThere()} first, and hit only through {@link #strike}, which tells whether the
 * server really dealt the damage.
 */
public record FireContext(Turret turret, TurretType type, LevelStats stats, Location muzzle,
                          List<LivingEntity> targets, Damager damager, Effects effects, CombatHooks hooks,
                          RandomGenerator random, Volley volley) {

    /** One volley: its id, the shots fired so far and whether the turret that fired it still exists. */
    public static final class Volley {
        private final long actionId;
        private final BooleanSupplier sourceAlive;
        private int fired;
        private long projectiles;
        /** What it is fired at when that isn't a creature. */
        private Location at;
        private int tube = -1;
        private int firingFor = -1;

        public Volley() {
            this(0, () -> true);
        }

        public Volley(long actionId, BooleanSupplier sourceAlive) {
            this.actionId = actionId;
            this.sourceAlive = sourceAlive;
        }

        /** A volley of one shot at something that isn't a creature. */
        public Volley at(Location at) {
            this.at = at.clone();
            return this;
        }

        public int fired() {
            return fired;
        }

        public long actionId() {
            return actionId;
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
        if (volley.fired < (volley.at == null ? targets.size() : 1)) {
            volley.fired++;
        }
    }

    /**
     * Where a shot is seen to leave from: the end of a large turret's barrel, else the muzzle. Only for effects; sight,
     * range and damage always use {@link #muzzle()}.
     */
    public Location barrelEnd() {
        Location end = hooks.barrelEnd.apply(this);
        return end == null ? muzzle : end;
    }

    /** The middle of what is shot at first, or null for nothing. */
    public Location aimPoint() {
        return volley.at != null ? volley.at.clone() : targets.isEmpty() ? null : TargetSelector.aimPoint(targets.getFirst());
    }

    /** This volley leaves launch tube {@code n}, not the barrel. */
    public void fromTube(int n) {
        volley.tube = n;
    }

    /** The launch tube this volley leaves, or -1 for the barrel. */
    public int tube() {
        return volley.tube;
    }

    /** The gun has been firing without a stop for this many ticks; a very fast one may sound different by then. */
    public void firingFor(int ticks) {
        volley.firingFor = ticks;
    }

    /** The sound of a shot from the barrel. */
    public void shootEffect() {
        if (volley.firingFor < 0) {
            effects.shoot(type, barrelEnd());
        } else {
            effects.shoot(type, barrelEnd(), volley.firingFor);
        }
    }

    /** Shots really fired so far in this volley. */
    public int shotsFired() {
        return volley.fired;
    }

    /** The volley's id (plan 5.3 actionId). */
    public long actionId() {
        return volley.actionId;
    }

    /** A new id for one projectile of this volley (plan 5.3 projectileId). */
    public long nextProjectile() {
        return volley.actionId * 1000 + ++volley.projectiles;
    }

    /**
     * True while the turret that fired is still the same turret in the world. A shell still flying when its turret is
     * removed (or unloaded and loaded again as a new generation) lands without effect.
     */
    public boolean sourceStillThere() {
        return volley.sourceAlive.getAsBoolean();
    }

    /**
     * Applies damage modifiers, deals the damage (marked as turret damage, see {@link TurretDamage}) and returns the
     * damage the server finally dealt, 0 if it was cancelled. See {@link #strike}.
     */
    public double hit(LivingEntity target, double baseDamage) {
        return hit(target, baseDamage, muzzle);
    }

    /** Like {@link #hit(LivingEntity, double)}, but the damage comes from another point (a shell landing). */
    public double hit(LivingEntity target, double baseDamage, Location from) {
        DamageResult r = strike(target, baseDamage, from);
        return r.landed() ? r.finalDamage() : 0;
    }

    /**
     * One hit (plan section 5.3): damage modifiers (critical hits, armour…) work out the damage, the server deals it,
     * and the hit listeners (on-hit effects, damage numbers, kill notes…) are told only if it really happened: when
     * another plugin cancels the damage, or the server never reports it, nothing that follows a hit happens. A hit
     * meant to do no damage (or fully blocked by a shield) asks the server for nothing and counts as done.
     */
    public DamageResult strike(LivingEntity target, double baseDamage, Location from) {
        HitNotes.reset(false, from);
        double damage = baseDamage;
        for (CombatHooks.DamageModifier m : hooks.damageModifiers) {
            damage = m.modify(this, target, damage);
        }
        java.util.List<Runnable> whenDealt = HitNotes.takeWhenDealt();
        final double dealt = Math.max(0, damage);
        DamageResult result = Double.isNaN(damage) ? DamageResult.CANCELLED : DamageResult.NONE; // NaN is no hit
        if (dealt > 0) {
            String damageType = hooks.damageType.damageType(type);
            DamageResult[] out = {DamageResult.UNKNOWN};
            Runnable hit = () -> out[0] = damager.damage(target, dealt, type, from, damageType);
            boolean always = type.section() != null && type.section().getBoolean(Damager.IGNORE_HURT_COOLDOWN, false);
            TurretDamage.run(turret, always ? () -> damager.ignoringHurtCooldown(target, () -> {
                hit.run();
                return out[0];
            }) : hit);
            result = out[0] == null ? DamageResult.UNKNOWN : out[0];
        }
        if (!result.effective()) {
            for (CombatHooks.RefusedListener l : hooks.refusedListeners) {
                l.onRefused(this, target, result);
            }
            return result;
        }
        whenDealt.forEach(Runnable::run);
        double amount = result.landed() ? result.finalDamage() : 0;
        for (CombatHooks.HitListener l : hooks.hitListeners) {
            l.onHit(this, target, amount);
        }
        if (result.landed()) {
            for (CombatHooks.StrikeListener l : hooks.strikeListeners) {
                l.struck(this, target, result);
            }
        }
        return result;
    }

    /**
     * Heals a friend: applies heal modifiers (critical heals…) and heals, never above their max health. Returns how much
     * was actually healed; {@link #healed} tells the heal listeners, which a beam does only now and then.
     */
    public double heal(LivingEntity target, double baseAmount) {
        HitNotes.reset(true, muzzle);
        double amount = baseAmount;
        for (CombatHooks.DamageModifier m : hooks.healModifiers) {
            amount = m.modify(this, target, amount);
        }
        return amount > 0 ? damager.heal(target, amount) : 0;
    }

    /** Tells the heal listeners what a friend got back. */
    public void healed(LivingEntity target, double amount, boolean critical) {
        HitNotes.reset(true, muzzle);
        if (critical) {
            HitNotes.markCritical();
        }
        for (CombatHooks.HitListener l : hooks.healListeners) {
            l.onHit(this, target, amount);
        }
    }

    /** Tells miss listeners that a shot at this target missed. */
    public void miss(LivingEntity target) {
        for (CombatHooks.MissListener l : hooks.missListeners) {
            l.onMiss(this, target);
        }
    }
}
