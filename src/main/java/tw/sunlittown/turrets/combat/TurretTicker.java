package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/** Runs every few ticks: each active turret in a loaded chunk looks for targets and fires. */
public final class TurretTicker implements Runnable {

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final WeaponRegistry weapons;
    private final TargetSelector selector;
    private final CombatHooks hooks;
    private final RandomGenerator random;
    private final int interval;
    private final boolean removeWhenBlockMissing;
    private final Consumer<Turret> onBlockMissing;
    private long tick;

    public TurretTicker(Platform platform, TurretRegistry turrets, TypeRegistry types, WeaponRegistry weapons,
                        TargetSelector selector, CombatHooks hooks, RandomGenerator random, int interval,
                        boolean removeWhenBlockMissing, Consumer<Turret> onBlockMissing) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.weapons = weapons;
        this.selector = selector;
        this.hooks = hooks;
        this.random = random;
        this.interval = interval;
        this.removeWhenBlockMissing = removeWhenBlockMissing;
        this.onBlockMissing = onBlockMissing;
    }

    public long tick() {
        return tick;
    }

    /**
     * Continues counting from where an earlier loop stopped (after /ir reload), so the cooldowns turrets
     * already have still line up with this loop's clock.
     */
    public void continueFrom(long tick) {
        this.tick = Math.max(0, tick);
    }

    @Override
    public void run() {
        tick += interval;
        List<Turret> missing = new ArrayList<>();
        for (Turret t : new ArrayList<>(turrets.all())) {
            try {
                if (!step(t)) {
                    missing.add(t);
                }
            } catch (RuntimeException e) {
                platform.logger().warning("Error in turret " + t.shortId() + ": " + e);
            }
        }
        for (Turret t : missing) {
            onBlockMissing.accept(t);
        }
    }

    /** One turret's turn. Returns false if its block is gone. */
    boolean step(Turret t) {
        if (t.nextFireTick() > tick || !t.settings().enabled()) {
            return true;
        }
        TurretType type = types.get(t.typeId());
        if (type == null || !platform.worlds().isLoaded(t.pos())) {
            return true;
        }
        if (!platform.worlds().isBlock(t.pos(), type.block())) {
            return !removeWhenBlockMissing;
        }
        AttackBehavior attack = weapons.behavior(type.attack(), AttackBehavior.class);
        if (attack == null || !hooks.mayFire(t, type)) {
            return true;
        }
        int maxShots = hooks.maxShots(t, type);
        if (maxShots <= 0) {
            return true;
        }
        LevelStats stats = type.stats(t.level());
        Location muzzle = platform.worlds().muzzle(t.pos(), type.muzzleHeight());
        List<LivingEntity> targets = attack.chooseTargets(new AttackBehavior.TargetRequest(t, type, stats, muzzle,
                max -> selector.select(t, type, stats, muzzle, max)));
        if (targets == null) {
            targets = selector.select(t, type, stats, muzzle);
        }
        if (targets.isEmpty()) {
            return true;
        }
        if (targets.size() > maxShots) {
            targets = List.copyOf(targets.subList(0, maxShots));
        }
        // pay in advance (cut the volley to what can be paid), fire, then pay only for the shots really fired
        List<CombatHooks.Charge> charges = new ArrayList<>();
        FireContext ctx = null;
        int hits;
        try {
            int allowed = targets.size();
            for (CombatHooks.Charger c : hooks.chargers) {
                CombatHooks.Charge charge = c.begin(t, type, allowed);
                if (charge != null) {
                    charges.add(charge);
                    allowed = Math.min(allowed, charge.allowed());
                }
            }
            if (allowed <= 0) {
                return true;
            }
            if (targets.size() > allowed) {
                targets = List.copyOf(targets.subList(0, allowed));
            }
            ctx = new FireContext(t, type, stats, muzzle, targets, platform.damager(), platform.effects(), hooks, random);
            hits = attack.fire(ctx);
        } finally {
            int fired = ctx == null ? 0 : ctx.shotsFired();
            for (CombatHooks.Charge charge : charges) {
                try {
                    charge.settle(fired);
                } catch (RuntimeException e) {
                    platform.logger().warning("Error while paying for a volley of turret " + t.shortId() + ": " + e);
                }
            }
        }
        for (CombatHooks.AfterFire a : hooks.afterFire) {
            a.afterFire(ctx, ctx.shotsFired(), hits);
        }
        t.setNextFireTick(tick + stats.cooldownTicks());
        return true;
    }
}
