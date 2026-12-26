package tw.sunlittown.turrets.combat;

import tw.sunlittown.turrets.TurretService;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.ironroost.target.LockState;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetCheck;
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
import java.util.List;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/**
 * The turrets' part of the combat loop, run once every server tick on the plugin's one
 * {@link GameClock}. Each turret has its own next-action tick (its weapon's cooldown) and, while it has nothing to
 * shoot, its next-scan tick; a turret only does work when one of them is due. What it aims at stays locked between
 * scans and is checked again just before every shot, so a fast weapon isn't slowed down by
 * the scan interval and never shoots through a wall or at someone who just became safe.
 */
public final class TurretTicker implements Runnable {

    /** Empty scans in a row before a turret backs off to the idle scan interval. */
    static final int EMPTY_SCANS_BEFORE_IDLE = 4;

    /**
     * Ticks a turret stays with a target its gun had to turn to, also when a nearer one shows up: each turn costs it
     * time to shoot, and between two equally near targets it would do nothing but turn.
     */
    static final int STEADY_TICKS = 20;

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
    private final Teamwork teamwork;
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
        this.teamwork = new Teamwork(turrets, types, weapons, runtimes, hooks);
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
     * Spreads the first scans of turrets loaded at start over one scan interval, so a server with many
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
        TargetCheck c = check(t, type, stats, muzzle, target, Phase.SELECT);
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

    private TargetCheck check(Turret t, TurretType type, LevelStats stats, Location muzzle, LivingEntity e, Phase phase) {
        TurretShooter shooter = new TurretShooter(t, type, stats);
        TargetContext ctx = TargetPolicy.context(shooter, e, muzzle, muzzle, Purpose.DAMAGE, phase);
        if (ctx.distanceSquared() > stats.range() * stats.range()) {
            return TargetCheck.refuse("range");
        }
        return TargetCheck.of(selector.policy().evaluate(ctx));
    }

    /** One turret's turn. Returns false if its block is gone. */
    boolean step(Turret t, long now) {
        if (!t.running()) {
            return true;
        }
        UnitRuntime rt = runtimes.get(t.id(), now);
        LockState lock = rt.lock();
        boolean byHand = lock.byHand();
        if (now < rt.nextAction()) {
            return true; // cooling down
        }
        if (intercepts(t, rt, now)) {
            return true;
        }
        if (byHand && lock.manual() == null) {
            return true; // its hand-picked target is gone: it waits for a new one
        }
        if (now < rt.nextScan() && lock.isEmpty() && !byHand) {
            return true; // nothing to shoot; the next look is later
        }
        TurretType type = types.get(t.typeId());
        if (type == null || !platform.worlds().isLoaded(t.pos())) {
            LivingEntity hand = lock.manual();
            if (hand != null && !hand.isValid()) {
                lose(t, lock, hand, "dead"); // gone with its chunk: it isn't held on to
            }
            lock.lock(List.of(), now);
            rt.setNextScan(now + scanInterval);
            return true;
        }
        boolean blockThere = platform.worlds().isBlock(t.pos(), type.block());
        if (!blockThere && removeWhenBlockMissing) {
            return false;
        }
        if (TurretService.blockWasGone(t) || !blockThere) {
            return standWithoutBlock(t, rt, now);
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
                : autoTargets(t, type, stats, muzzle, attack, rt, now);
        if (targets.isEmpty()) {
            if (!byHand && !lock.isEmpty()) {
                return true; // waiting for a hidden target: keep looking at it
            }
            rt.stopAiming();
            rt.foundNothing();
            rt.setNextScan(now + (rt.emptyScans() >= EMPTY_SCANS_BEFORE_IDLE ? idleScanInterval : scanInterval));
            return true;
        }
        rt.foundSomething();
        rt.setNextScan(now + scanInterval);
        if (targets.size() > maxShots) {
            targets = List.copyOf(targets.subList(0, maxShots));
        }
        shoot(t, type, stats, muzzle, attack, targets, rt, now);
        return true;
    }

    /** Keeps a turret whose block is gone from firing. Returns false the first time, so it is told and saved. */
    private boolean standWithoutBlock(Turret t, UnitRuntime rt, long now) {
        // kept without its block (remove-when-block-missing: false): it never fires again, even when a block of
        // the same kind is put back, and is looked at only now and then instead of on every tick
        rt.lock().lock(List.of(), now);
        rt.setNextScan(now + idleScanInterval);
        if (!TurretService.blockWasGone(t)) {
            t.data().put(TurretService.BLOCK_GONE_KEY, Long.toString(System.currentTimeMillis()));
            return false; // told and saved after the loop
        }
        return true;
    }

    /** Fires at the targets once the gun points at the first one, and sets when the turret acts again. */
    private void shoot(Turret t, TurretType type, LevelStats stats, Location muzzle, AttackBehavior attack,
                       List<LivingEntity> targets, UnitRuntime rt, long now) {
        if (!hooks.pointed.at(t, type, muzzle, targets.getFirst())) {
            rt.aiming();
            return; // the gun is still turning: nothing is paid, and it looks again on the next tick
        }
        rt.aimed(now, STEADY_TICKS);
        int fired;
        try {
            fired = fire(t, type, stats, muzzle, attack, targets, rt);
        } catch (RuntimeException e) {
            // a weapon that throws waits its cooldown (shots it fired before throwing are paid for) instead of trying
            // and logging again on every tick
            rt.setNextAction(now + Math.max(1, stats.cooldownTicks()));
            throw e;
        }
        // a volley that fired nothing (all refused, nothing could be paid) waits a moment instead of the cooldown
        int wait = attack.actionTicks(stats.cooldownTicks());
        boolean acted = fired > 0 || wait < stats.cooldownTicks();
        rt.setNextAction(now + (acted ? wait : Math.min(wait, scanInterval)));
    }

    /** Shoots at something in the air that threatens the turret, if its weapon can and there is such a thing. */
    private boolean intercepts(Turret t, UnitRuntime rt, long now) {
        TurretType type = types.get(t.typeId());
        if (type == null || !(weapons.behavior(type.attack(), AttackBehavior.class) instanceof Interceptor gun)
                || TurretService.blockWasGone(t) || !platform.worlds().isLoaded(t.pos())) {
            return false;
        }
        LevelStats stats = type.stats(t.level());
        Location muzzle = platform.worlds().muzzle(t.pos(), type.muzzleHeight());
        AirThreat threat = gun.threat(t, type, stats, muzzle, now);
        if (threat == null || !platform.worlds().isBlock(t.pos(), type.block()) || !hooks.mayFire(t, type)
                || hooks.maxShots(t, type) <= 0) {
            return false;
        }
        Location at = threat.at();
        int cost = hooks.pointedAt.at(t, type, muzzle, threat.key(), at) ? gun.interceptCost(t, type, stats, muzzle, threat) : 0;
        if (cost <= 0) {
            return true; // still turning, or waiting for it to come nearer or for the next missile
        }
        rt.setNextAction(now + gun.interceptTicks(type));
        fire(t, type, stats, muzzle, List.of(), rt, cost, at, ctx -> {
            gun.intercept(ctx, threat);
            return 0;
        });
        return true;
    }

    /** The target picked by hand, if it may be shot now; otherwise none (and the lock is given up if it can't wait). */
    private List<LivingEntity> handTarget(Turret t, TurretType type, LevelStats stats, Location muzzle, LockState lock,
                                          long now) {
        LivingEntity target = lock.manual();
        if (target == null) {
            return List.of();
        }
        TargetCheck c = check(t, type, stats, muzzle, target, Phase.FIRE);
        if (c.verdict().allowed()) {
            lock.seen(target);
            return List.of(target);
        }
        if (c.hidden() && lock.hidden(target, now)) {
            return List.of(); // behind a wall for a moment: wait, don't shoot through it
        }
        lose(t, lock, target, c.hidden() ? "hidden" : c.verdict().reason());
        return List.of(); // a target picked by hand is never swapped for another on its own
    }

    private void lose(Turret t, LockState lock, LivingEntity target, String reason) {
        lock.drop(target);
        for (LockLost l : lockListeners) {
            l.lost(t, target, reason);
        }
    }

    /**
     * Automatic targets: the locked ones while the last scan is recent and they still pass every rule, otherwise a new
     * scan (keeping still-valid locked targets first when the type keeps its target).
     */
    private List<LivingEntity> autoTargets(Turret t, TurretType type, LevelStats stats, Location muzzle,
                                           AttackBehavior attack, UnitRuntime rt, long now) {
        LockState lock = rt.lock();
        boolean hurts = attack.purpose().hurts();
        if (!hurts) {
            // healing picks its own friends afresh every time, by its own rules
            List<LivingEntity> friends = attack.chooseTargets(new AttackBehavior.TargetRequest(t, type, stats, muzzle,
                    n -> selector.select(t, type, stats, muzzle, n, lock), List.copyOf(lock.targets()), e -> false));
            friends = friends == null ? List.of() : List.copyOf(friends);
            lock.lock(friends, now);
            return friends;
        }
        LockState.Held held = lock.review(e -> check(t, type, stats, muzzle, e, Phase.FIRE), now);
        List<LivingEntity> kept = held.kept();
        if (lock.fresh(now, scanInterval)) {
            return kept;
        }
        int max = stats.maxTargets();
        Teamwork.View team = teamwork.view(t, type, attack, muzzle, List.copyOf(lock.targets()), now);
        List<LivingEntity> found = attack.chooseTargets(new AttackBehavior.TargetRequest(t, type, stats, muzzle,
                n -> selector.select(t, type, stats, muzzle, n, lock, team.order()), List.copyOf(lock.targets()), team.taken()));
        if (found == null) {
            found = selector.select(t, type, stats, muzzle, max, lock, team.order());
        }
        // an empty scan can mean it ran out of its budget before reaching the held ones, which are still allowed
        boolean keep = (type.targeting().keepTarget() || !kept.isEmpty() && rt.steady(now))
                && (kept.isEmpty() || attack.staysOn(kept.getFirst(), stats, muzzle, found));
        List<LivingEntity> targets = lock.scanned(held, found, keep, max, now);
        teamwork.chose(t, now);
        return targets;
    }

    private int fire(Turret t, TurretType type, LevelStats stats, Location muzzle, AttackBehavior attack,
                     List<LivingEntity> targets, UnitRuntime rt) {
        int cost = attack.shotCost(t, type, stats, muzzle, targets);
        return cost <= 0 ? 0 : fire(t, type, stats, muzzle, targets, rt, cost, null, attack::fire);
    }

    /**
     * Pays for and fires one volley; returns the shots really fired. {@code cost}: how many ordinary shots each counts
     * for. {@code at}: what is shot at when there are no targets.
     */
    private int fire(Turret t, TurretType type, LevelStats stats, Location muzzle, List<LivingEntity> targets,
                     UnitRuntime rt, int cost, Location at, java.util.function.ToIntFunction<FireContext> attack) {
        List<CombatHooks.Charge> charges = new ArrayList<>();
        FireContext ctx = null;
        int hits;
        long gen = rt.generation();
        try {
            int allowed = at != null ? 1 : targets.size();
            for (CombatHooks.Charger c : hooks.chargers) {
                CombatHooks.Charge charge = c.begin(t, type, allowed * cost);
                if (charge != null) {
                    charges.add(charge);
                    allowed = Math.min(allowed, charge.allowed() / cost);
                }
            }
            if (allowed <= 0) {
                return 0;
            }
            if (targets.size() > allowed) {
                targets = List.copyOf(targets.subList(0, allowed));
            }
            FireContext.Volley volley = new FireContext.Volley(++actions,
                    () -> runtimes.current(t.id(), gen) && turrets.byId(t.id()) != null);
            if (at != null) {
                volley.at(at);
            }
            ctx = new FireContext(t, type, stats, muzzle, targets, platform.damager(), platform.effects(), hooks, random,
                    volley);
            hits = attack.applyAsInt(ctx);
        } finally {
            int fired = ctx == null ? 0 : ctx.shotsFired();
            for (CombatHooks.Charge charge : charges) {
                try {
                    charge.settle(fired * cost);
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
