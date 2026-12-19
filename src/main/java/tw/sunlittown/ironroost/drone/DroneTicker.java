package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Hitscan;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.target.LockState;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The drones' part of the combat loop (plan 5.1 and 5.2), run once every server tick on the plugin's one clock, with
 * the same rules as the turrets' loop: a drone works only when its next action or next scan is due; what it aims at
 * stays locked between scans and is checked again just before every shot; a target behind a wall only pauses it for
 * {@link LockState#HIDDEN_TOLERANCE_TICKS}; lag never gives extra shots. Before that, every tick, the drone flies
 * (beside its owner, parked, or pursuing its target). The weapon fires through the shared {@link Hitscan}; ammo is
 * set aside and paid through the shared {@link AmmoLedger}; damage goes through the platform in the owner's name and
 * only a hit the server really dealt counts.
 */
public final class DroneTicker implements Runnable {

    static final int EMPTY_SCANS_BEFORE_IDLE = 4;

    /** Told when a target picked by hand can no longer be shot (it died, left, became a friend …). */
    @FunctionalInterface
    public interface LockLost {
        void lost(PlayerDrones owner, ActiveDrone drone, LivingEntity target, String reason);
    }

    private final DronesCore core;
    private final List<PlayerDrones> snapshot = new ArrayList<>();
    public final List<LockLost> lockListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    DroneTicker(DronesCore core) {
        this.core = core;
        lockListeners.add((owner, drone, target, reason) -> {
            Player p = core.platform().player(owner.player());
            if (p != null) {
                core.lang().send(p, "drone.target-lost", "reason", reason);
            }
        });
    }

    /** Runs this many ticks, moving the clock on first (tests that run the drone part on its own). */
    public void runTicks(int ticks) {
        for (int i = 0; i < ticks; i++) {
            core.clock().advance();
            run();
        }
    }

    @Override
    public void run() {
        long now = core.clock().now();
        snapshot.clear();
        snapshot.addAll(core.players());
        try {
            for (PlayerDrones s : snapshot) {
                ActiveDrone a = s.active();
                if (a == null) {
                    continue;
                }
                try {
                    step(s, a, now);
                } catch (RuntimeException e) {
                    core.platform().logger().warning("Error in the drone of " + s.name() + ": " + e);
                }
            }
        } finally {
            snapshot.clear();
        }
    }

    /** One drone's turn: it flies, then it may shoot. */
    void step(PlayerDrones s, ActiveDrone a, long now) {
        Player owner = core.platform().player(s.player());
        if (owner == null) {
            core.retract(s, null); // they left without the quit reaching us; their drone never stays out without them
            return;
        }
        DroneType type = core.type(a.drone().typeId());
        ResolvedStats stats = core.stats(s, a.drone());
        if (type == null || stats == null) {
            core.retract(s, "type-gone");
            s.setResumeRequested(false);
            return;
        }
        if (!a.body().valid() || !Flight.sameWorld(a.body().location(), owner.getLocation())) {
            // its chunk unloaded, or the owner is in another world without a teleport event reaching us
            if (!core.relocate(s, a, owner)) {
                return;
            }
            a = s.active();
        }
        UnitRuntime rt = core.runtimes().get(a.drone().id(), now);
        fly(s, a, type, owner, rt.lock());
        shoot(s, a, type, stats, owner, rt, now);
    }

    private void fly(PlayerDrones s, ActiveDrone a, DroneType type, Player owner, LockState lock) {
        DroneBodies.Body body = a.body();
        Location head = body.location();
        LivingEntity target = lock.manual() != null ? lock.manual() : lock.targets().isEmpty() ? null : lock.targets().getFirst();
        if (target != null && (!target.isValid() || target.isDead() || !Flight.sameWorld(head, target.getLocation()))) {
            target = null;
        }
        Location next;
        if (type.stationary() || a.mode() == ActiveDrone.Mode.PARK) {
            next = head;
        } else if (a.mode() == ActiveDrone.Mode.PURSUE && target != null) {
            Location w = a.waypoint();
            if (w == null || !Flight.sameWorld(w, head) || head.distanceSquared(w) < 1) {
                w = Flight.waypoint(head, target.getLocation(), core.settings().pursuitRings(), core.random(),
                        core.platform().droneBodies()::clearPath);
                a.setWaypoint(w);
            }
            next = w == null ? head : Flight.step(head, w, head.distance(target.getLocation()), type.flight());
        } else {
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                a.setMode(ActiveDrone.Mode.FOLLOW); // its target is gone: back to its owner
            }
            next = Flight.besideOwner(owner.getLocation(), type.flight());
        }
        if (target != null) {
            next = Flight.facing(next, tw.sunlittown.ironroost.target.Aim.point(target));
            body.lookAt(tw.sunlittown.ironroost.target.Aim.point(target));
        } else {
            body.lookAt(null);
        }
        if (!sameSpot(head, next)) {
            body.move(next); // a parked drone with nothing to face isn't teleported onto itself every tick
        }
    }

    static boolean sameSpot(Location a, Location b) {
        return a.getWorld() == b.getWorld() && a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ()
                && a.getYaw() == b.getYaw() && a.getPitch() == b.getPitch();
    }

    /** A check of one candidate at one phase: allowed, hidden only by a wall, or refused. */
    record Check(TargetPolicy.Verdict verdict, boolean hidden) {
    }

    Check check(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle, LivingEntity e, Phase phase) {
        DroneShooter shooter = new DroneShooter(a.drone(), type, s, stats.range());
        TargetContext ctx = TargetPolicy.context(shooter, e, muzzle, muzzle, Purpose.DAMAGE, phase);
        if (ctx.distanceSquared() > stats.range() * stats.range()) {
            return new Check(TargetPolicy.Verdict.refuse("range"), false);
        }
        TargetPolicy.Verdict v = core.turrets().selector().policy().evaluate(ctx);
        return new Check(v, !v.allowed() && "line-of-sight".equals(v.reason()));
    }

    private void shoot(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, UnitRuntime rt, long now) {
        LockState lock = rt.lock();
        boolean byHand = a.manual();
        if (now < rt.nextAction()) {
            return;
        }
        if (byHand && lock.manual() == null) {
            return; // aimed by hand and nothing picked: it waits
        }
        if (now < rt.nextScan() && lock.isEmpty() && !byHand) {
            return;
        }
        int scan = Math.max(1, stats.scanIntervalTicks(core.turrets().settings().scanIntervalTicks()));
        int idle = Math.max(scan, core.turrets().settings().idleScanIntervalTicks());
        Drone d = a.drone();
        AmmoRules rules = core.ammoRules(d);
        boolean pays = core.usesAmmo(owner, d);
        long perShot = Math.max(1, rules.roundsPerShot());
        if (d.health(core.maxHealth(s, d)) <= 0
                || (pays && AmmoLedger.affordableShots(d.ammo(), rules, core.turrets().ammo().catalog()) <= 0)) {
            rt.setNextScan(now + scan);
            if (!byHand) {
                lock.lock(List.of(), now);
            }
            return;
        }
        Location muzzle = a.body().eye();
        List<LivingEntity> targets = byHand ? handTarget(s, a, type, stats, muzzle, lock, now)
                : autoTargets(s, a, type, stats, muzzle, lock, now, scan);
        if (targets.isEmpty()) {
            rt.foundNothing();
            rt.setNextScan(now + (rt.emptyScans() >= EMPTY_SCANS_BEFORE_IDLE ? idle : scan));
            return;
        }
        rt.foundSomething();
        rt.setNextScan(now + scan);
        int fired;
        try {
            fired = fire(s, a, type, stats, owner, muzzle, targets, rt, pays, rules, perShot);
        } catch (RuntimeException e) {
            rt.setNextAction(now + Math.max(1, stats.cooldownTicks()));
            throw e;
        }
        rt.setNextAction(now + (fired > 0 ? stats.cooldownTicks() : Math.min(stats.cooldownTicks(), scan)));
    }

    private List<LivingEntity> handTarget(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                          LockState lock, long now) {
        LivingEntity target = lock.manual();
        Check c = check(s, a, type, stats, muzzle, target, Phase.FIRE);
        if (c.verdict().allowed()) {
            lock.seen(target);
            return List.of(target);
        }
        if (c.hidden() && lock.hidden(target, now)) {
            return List.of();
        }
        lock.drop(target);
        String reason = c.hidden() ? "hidden" : c.verdict().reason();
        for (LockLost l : lockListeners) {
            l.lost(s, a, target, reason);
        }
        return List.of(); // never swapped for another target on its own
    }

    private List<LivingEntity> autoTargets(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                           LockState lock, long now, int scan) {
        List<LivingEntity> kept = new ArrayList<>();
        for (LivingEntity e : lock.targets()) {
            Check c = check(s, a, type, stats, muzzle, e, Phase.FIRE);
            if (c.verdict().allowed()) {
                lock.seen(e);
                kept.add(e);
            } else if (!(c.hidden() && lock.hidden(e, now))) {
                lock.drop(e);
            }
        }
        boolean fresh = !lock.isEmpty() && lock.lockedAt() != Long.MIN_VALUE && now < lock.lockedAt() + scan;
        if (fresh && !kept.isEmpty() && kept.size() == lock.targets().size()) {
            return kept;
        }
        int max = Math.max(1, stats.values().maxTargets());
        DroneShooter shooter = new DroneShooter(a.drone(), type, s, stats.range());
        List<LivingEntity> found = core.turrets().selector().finder().select(shooter, muzzle, max, lock);
        List<LivingEntity> result;
        if (type.targeting().keepTarget() && !kept.isEmpty()) {
            LinkedHashSet<LivingEntity> merged = new LinkedHashSet<>(kept);
            merged.addAll(found);
            result = new ArrayList<>(merged).subList(0, Math.min(merged.size(), max));
        } else if (found.isEmpty() && !kept.isEmpty()) {
            result = kept;
        } else {
            result = found;
        }
        result = List.copyOf(result);
        lock.lock(result, now);
        return result;
    }

    /** Pays for and fires one volley; returns the shots really fired. Wear follows the rounds really used. */
    private int fire(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, Location muzzle,
                     List<LivingEntity> targets, UnitRuntime rt, boolean pays, AmmoRules rules, long perShot) {
        Drone d = a.drone();
        var catalog = core.turrets().ammo().catalog();
        int allowed = targets.size();
        AmmoLedger.Reservation res = null;
        if (pays) {
            allowed = (int) Math.min(allowed, AmmoLedger.affordableShots(d.ammo(), rules, catalog));
            res = allowed <= 0 ? null : AmmoLedger.reserve(d.ammo(), d.id() + ":" + core.nextAction(), allowed * perShot, rules, catalog);
            if (res == null) {
                return 0;
            }
        }
        List<LivingEntity> shotAt = targets.size() > allowed ? List.copyOf(targets.subList(0, allowed)) : targets;
        long gen = a.generation();
        int[] fired = {0};
        DroneDamage.Source source = new DroneDamage.Source(d.id(), d.owner(), d.typeId());
        RandomGenerator random = core.random();
        try {
            Hitscan.fire(new Hitscan.Shot() {
                public List<LivingEntity> targets() { return shotAt; }
                public double accuracy() { return stats.values().accuracy(); }
                public RandomGenerator random() { return random; }
                public double rollDamage() { return stats.values().rollDamage(random); }
                public void shootEffect() { core.platform().effects().shoot(type.effects(), type.file(), muzzle); }
                public void beam(LivingEntity target, boolean hit) { core.platform().effects().beam(type.effects(), type.file(), muzzle, target, hit); }
                public void fired() {
                    if (fired[0] < shotAt.size()) {
                        fired[0]++;
                    }
                }
                public DamageResult strike(LivingEntity target, double damage) {
                    if (!core.runtimes().current(d.id(), gen) || damage <= 0) {
                        return damage <= 0 ? DamageResult.NONE : DamageResult.CANCELLED;
                    }
                    Player now = core.platform().player(d.owner());
                    DamageResult r = DroneDamage.run(source, () -> core.platform().damager().damageBy(target, damage, now, muzzle,
                            type.damageType()));
                    return r == null ? DamageResult.UNKNOWN : r;
                }
                public void miss(LivingEntity target) { }
            });
        } finally {
            long used = (long) fired[0] * perShot;
            if (res != null) {
                used = AmmoLedger.commit(d.ammo(), res, used).used();
            }
            wear(s, a, stats, used);
        }
        return fired[0];
    }

    /** Plan 4.3: every {@code wear-every-rounds} rounds fired the drone loses 1 health; at 0 it is destroyed once. */
    private void wear(PlayerDrones s, ActiveDrone a, ResolvedStats stats, long rounds) {
        int every = stats.wearEveryRounds();
        if (rounds <= 0 || every <= 0) {
            return;
        }
        Drone d = a.drone();
        long progress = d.wear() + rounds;
        long lost = progress / every;
        d.setWear(progress % every);
        if (lost > 0) {
            d.setDamageTaken(d.damageTaken() + lost);
            if (d.health(core.maxHealth(s, d)) <= 0) {
                core.destroy(s, a, "destroyed-wear");
            }
        }
    }
}
