package tw.sunlittown.turrets.combat;

import tw.sunlittown.turrets.TurretService;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.target.LockState;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/**
 * The turrets' part of the combat loop (plan section 5.1), run once every server tick on the plugin's one
 * {@link GameClock}. Each turret has its own next-action tick (its weapon's cooldown) and, while it has nothing to
 * shoot, its next-scan tick; a turret only does work when one of them is due. What it aims at stays locked between
 * scans and is checked again just before every shot (plan 5.2 steps 6 and 7), so a fast weapon isn't slowed down by
 * the scan interval and never shoots through a wall or at someone who just became safe.
 */
public final class TurretTicker implements Runnable {

    /** Empty scans in a row before a turret backs off to the idle scan interval. */
    static final int EMPTY_SCANS_BEFORE_IDLE = 4;

    /** Told when a target picked by hand can no longer be shot (it died, left, became a friend…). */
    @FunctionalInterface
    public interface LockLost {
        void lost(Turret turret, LivingEntity target, String reason);
    }

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final WeaponRegistry weapons;
    private final TargetSelector selector;
    private final CombatHooks hooks;
    private final RandomGenerator random;
    private final int scanInterval;
    private final int idleScanInterval;
    private final boolean removeWhenBlockMissing;
    private final Consumer<Turret> onBlockMissing;
    private final GameClock clock;
    private final boolean ownsClock;
    private final RuntimeTable runtimes;
    private long actions;
    private final List<Turret> snapshot = new ArrayList<>();
    public final List<LockLost> lockListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * @param clock     the plugin's clock
     * @param ownsClock true if this loop moves the clock on itself (a turret part running without the rest of the
     *                  plugin, as in tests); false when the plugin core moves it once per tick
     * @param runtimes  every turret's timers and lock, kept by the turret part across reloads
     */
    public TurretTicker(Platform platform, TurretRegistry turrets, TypeRegistry types, WeaponRegistry weapons,
                        TargetSelector selector, CombatHooks hooks, RandomGenerator random, int scanInterval,
                        int idleScanInterval, boolean removeWhenBlockMissing, Consumer<Turret> onBlockMissing,
                        GameClock clock, boolean ownsClock, RuntimeTable runtimes) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.weapons = weapons;
        this.selector = selector;
        this.hooks = hooks;
        this.random = random;
        this.scanInterval = Math.max(1, scanInterval);
        this.idleScanInterval = Math.max(this.scanInterval, idleScanInterval);
        this.removeWhenBlockMissing = removeWhenBlockMissing;
        this.onBlockMissing = onBlockMissing;
        this.clock = clock;
        this.ownsClock = ownsClock;
        this.runtimes = runtimes;
    }

    /** The current tick of the plugin's clock. */
    public long tick() {
        return clock.now();
    }

    /** Runs this many server ticks (tests). */
    public void runTicks(int ticks) {
        for (int i = 0; i < ticks; i++) {
            run();
        }
    }

    /** One server tick. */
    @Override
    public void run() {
        if (ownsClock) {
            clock.advance();
        }
        long now = clock.now();
        // a copy, since firing can remove turrets (a kill reward, a listener); the buffer is reused every tick
        snapshot.clear();
        snapshot.addAll(turrets.all());
        List<Turret> missing = null;
        try {
            for (Turret t : snapshot) {
                try {
                    if (!step(t, now)) {
                        if (missing == null) {
                            missing = new ArrayList<>();
                        }
                        missing.add(t);
                    }
                } catch (RuntimeException e) {
                    platform.logger().warning("Error in turret " + t.shortId() + ": " + e);
                }
            }
        } finally {
            snapshot.clear(); // don't keep removed turrets alive until the next tick
        }
        if (missing != null) {
            for (Turret t : missing) {
                onBlockMissing.accept(t);
            }
        }
    }

    /** The turret's timers and lock (made now if it has none). */
    public UnitRuntime runtime(Turret t) {
        return runtimes.get(t.id(), clock.now());
    }

    /** Lets the turret look for targets and fire at the next tick (a new turret, ammo put in, tests). */
    public void ready(Turret t) {
        UnitRuntime rt = runtime(t);
        rt.setNextScan(clock.now());
        rt.setNextAction(clock.now());
        rt.foundSomething();
        rt.lock().markStale();
    }

    /**
     * Spreads the first scans of turrets loaded at start over one scan interval (plan 5.1), so a server with many
     * turrets doesn't have them all look for targets in the same tick. Turrets that already have timers keep them.
     */
    public void staggerFirstScans() {
        long now = clock.now();
        for (Turret t : turrets.all()) {
            if (runtimes.find(t.id()) == null) {
                long offset = Math.floorMod(t.id().getLeastSignificantBits(), scanInterval);
                runtimes.get(t.id(), now + offset);
            }
        }
    }

    /** {@link #ready} for every turret. */
    public void readyAll() {
        for (Turret t : turrets.all()) {
            ready(t);
        }
    }

    /**
     * Points the turret at one target by hand (the API; drones' controllers use the same rules). The target must pass
     * every rule a target picked automatically passes, and be within the weapon's reach; a wall in between only makes
     * the turret wait. Until {@link #clearAim} the turret shoots nothing else, and stops when the target can no longer
     * be shot. Returns the answer; nothing changes when refused.
     */
    public TargetPolicy.Verdict aim(Turret t, LivingEntity target) {
        TurretType type = types.get(t.typeId());
        if (type == null || target == null) {
            return TargetPolicy.Verdict.refuse("unknown");
        }
        LevelStats stats = type.stats(t.level());
        Location muzzle = platform.worlds().muzzle(t.pos(), type.muzzleHeight());
        Check c = check(t, type, stats, muzzle, target, Phase.SELECT);
        if (c.verdict().allowed() || c.hidden()) {
            runtime(t).lock().setManual(target, clock.now());
            return TargetPolicy.Verdict.ALLOW;
        }
        return c.verdict();
    }

    /** Back to choosing targets automatically. */
    public void clearAim(Turret t) {
        UnitRuntime rt = runtimes.find(t.id());
        if (rt != null) {
            rt.lock().clear();
        }
    }

    /** True while the turret only shoots a target picked by hand. */
    public boolean aimedByHand(Turret t) {
        UnitRuntime rt = runtimes.find(t.id());
        return rt != null && rt.lock().byHand();
    }

    /** Forgets a removed turret: its timers, lock and anything still flying from it. */
    public void forget(Turret t) {
        runtimes.forget(t.id());
    }

    /** A check of one candidate at one phase: allowed, hidden only by a wall, or refused. */
    private record Check(TargetPolicy.Verdict verdict, boolean hidden) {
    }

    private Check check(Turret t, TurretType type, LevelStats stats, Location muzzle, LivingEntity e, Phase phase) {
        TurretShooter shooter = new TurretShooter(t, type, stats);
        TargetContext ctx = TargetPolicy.context(shooter, e, muzzle, muzzle, Purpose.DAMAGE, phase);
        if (ctx.distanceSquared() > stats.range() * stats.range()) {
            return new Check(TargetPolicy.Verdict.refuse("range"), false);
        }
        TargetPolicy.Verdict v = selector.policy().evaluate(ctx);
        return new Check(v, !v.allowed() && "line-of-sight".equals(v.reason()));
    }

    /** One turret's turn. Returns false if its block is gone. */
    boolean step(Turret t, long now) {
        if (!t.settings().enabled()) {
            return true;
        }
        UnitRuntime rt = runtimes.get(t.id(), now);
        LockState lock = rt.lock();
        boolean byHand = lock.byHand();
        if (now < rt.nextAction()) {
            return true; // cooling down
        }
        if (byHand && lock.manual() == null) {
            return true; // its hand-picked target is gone: it waits for a new one
        }
        if (now < rt.nextScan() && lock.isEmpty() && !byHand) {
            return true; // nothing to shoot; the next look is later
        }
        TurretType type = types.get(t.typeId());
        if (type == null || !platform.worlds().isLoaded(t.pos())) {
            lock.lock(List.of(), now);
            rt.setNextScan(now + scanInterval);
            return true;
        }
        boolean blockThere = platform.worlds().isBlock(t.pos(), type.block());
        if (!blockThere && removeWhenBlockMissing) {
            return false;
        }
        if (TurretService.blockWasGone(t) || !blockThere) {
            // kept without its block (remove-when-block-missing: false): it never fires again, even when a block of
            // the same kind is put back, and is looked at only now and then instead of on every tick
            lock.lock(List.of(), now);
            rt.setNextScan(now + idleScanInterval);
            if (!TurretService.blockWasGone(t)) {
                t.data().put(TurretService.BLOCK_GONE_KEY, Long.toString(System.currentTimeMillis()));
                return false; // told and saved after the loop
            }
            return true;
        }
        AttackBehavior attack = weapons.behavior(type.attack(), AttackBehavior.class);
        if (attack == null || !hooks.mayFire(t, type) || hooks.maxShots(t, type) <= 0) {
            rt.setNextScan(now + scanInterval);
            if (!byHand) {
                lock.lock(List.of(), now);
            }
            return true;
        }
        int maxShots = hooks.maxShots(t, type);
        LevelStats stats = type.stats(t.level());
        Location muzzle = platform.worlds().muzzle(t.pos(), type.muzzleHeight());
        List<LivingEntity> targets = byHand ? handTarget(t, type, stats, muzzle, lock, now)
                : autoTargets(t, type, stats, muzzle, attack, lock, now);
        if (targets.isEmpty()) {
            rt.foundNothing();
            rt.setNextScan(now + (rt.emptyScans() >= EMPTY_SCANS_BEFORE_IDLE ? idleScanInterval : scanInterval));
            return true;
        }
        rt.foundSomething();
        rt.setNextScan(now + scanInterval);
        if (targets.size() > maxShots) {
            targets = List.copyOf(targets.subList(0, maxShots));
        }
        int fired;
        try {
            fired = fire(t, type, stats, muzzle, attack, targets, rt);
        } catch (RuntimeException e) {
            // a weapon that throws waits its cooldown (shots it fired before throwing are paid for) instead of trying
            // and logging again on every tick (plan 4.3)
            rt.setNextAction(now + Math.max(1, stats.cooldownTicks()));
            throw e;
        }
        // a volley that fired nothing (all refused, nothing could be paid) waits a moment instead of the cooldown
        rt.setNextAction(now + (fired > 0 ? stats.cooldownTicks() : Math.min(stats.cooldownTicks(), scanInterval)));
        return true;
    }

    /** The target picked by hand, if it may be shot now; otherwise none (and the lock is given up if it can't wait). */
    private List<LivingEntity> handTarget(Turret t, TurretType type, LevelStats stats, Location muzzle, LockState lock,
                                          long now) {
        LivingEntity target = lock.manual();
        if (target == null) {
            return List.of();
        }
        Check c = check(t, type, stats, muzzle, target, Phase.FIRE);
        if (c.verdict().allowed()) {
            lock.seen(target);
            return List.of(target);
        }
        if (c.hidden() && lock.hidden(target, now)) {
            return List.of(); // behind a wall for a moment: wait, don't shoot through it
        }
        lock.drop(target);
        String reason = c.hidden() ? "hidden" : c.verdict().reason();
        for (LockLost l : lockListeners) {
            l.lost(t, target, reason);
        }
        return List.of(); // a target picked by hand is never swapped for another on its own
    }

    /**
     * Automatic targets: the locked ones while the last scan is recent and they still pass every rule, otherwise a new
     * scan (keeping still-valid locked targets first when the type keeps its target).
     */
    private List<LivingEntity> autoTargets(Turret t, TurretType type, LevelStats stats, Location muzzle,
                                           AttackBehavior attack, LockState lock, long now) {
        boolean hurts = attack.purpose().hurts();
        if (!hurts) {
            // healing picks its own friends afresh for every shot, by its own rules
            List<LivingEntity> friends = attack.chooseTargets(new AttackBehavior.TargetRequest(t, type, stats, muzzle,
                    n -> selector.select(t, type, stats, muzzle, n, lock)));
            friends = friends == null ? List.of() : List.copyOf(friends);
            lock.lock(friends, now);
            return friends;
        }
        List<LivingEntity> kept = new ArrayList<>();
        for (LivingEntity e : lock.targets()) {
            Check c = check(t, type, stats, muzzle, e, Phase.FIRE);
            if (c.verdict().allowed()) {
                lock.seen(e);
                kept.add(e);
            } else if (!(c.hidden() && lock.hidden(e, now))) {
                lock.drop(e);
            }
        }
        boolean fresh = !lock.isEmpty() && lock.lockedAt() != Long.MIN_VALUE && now < lock.lockedAt() + scanInterval;
        if (fresh && !kept.isEmpty() && kept.size() == lock.targets().size()) {
            return kept;
        }
        int max = stats.maxTargets();
        List<LivingEntity> found = attack.chooseTargets(new AttackBehavior.TargetRequest(t, type, stats, muzzle,
                n -> selector.select(t, type, stats, muzzle, n, lock)));
        if (found == null) {
            found = selector.select(t, type, stats, muzzle, max, lock);
        }
        List<LivingEntity> result;
        if (type.targeting().keepTarget() && !kept.isEmpty()) {
            LinkedHashSet<LivingEntity> merged = new LinkedHashSet<>(kept);
            merged.addAll(found);
            result = new ArrayList<>(merged).subList(0, Math.min(merged.size(), max));
        } else if (found.isEmpty() && !kept.isEmpty()) {
            result = kept; // the scan ran out of its budget before reaching them; they are still allowed and seen
        } else {
            result = found;
        }
        result = List.copyOf(result);
        lock.lock(result, now);
        return result;
    }

    /** Pays for and fires one volley; returns the shots really fired. */
    private int fire(Turret t, TurretType type, LevelStats stats, Location muzzle, AttackBehavior attack,
                     List<LivingEntity> targets, UnitRuntime rt) {
        List<CombatHooks.Charge> charges = new ArrayList<>();
        FireContext ctx = null;
        int hits;
        long gen = rt.generation();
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
                return 0;
            }
            if (targets.size() > allowed) {
                targets = List.copyOf(targets.subList(0, allowed));
            }
            ctx = new FireContext(t, type, stats, muzzle, targets, platform.damager(), platform.effects(), hooks, random,
                    new FireContext.Volley(++actions, () -> runtimes.current(t.id(), gen) && turrets.byId(t.id()) != null));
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
        return ctx.shotsFired();
    }
}
