package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.target.LockState;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The drones' part of the combat loop (plan 5.1 and 5.2), run once every server tick on the plugin's one clock, with
 * the same rules as the turrets' loop: a drone works only when its next action or next scan is due; what it aims at
 * stays locked between scans and is checked again just before every shot; a target behind a wall only pauses it for
 * {@link LockState#HIDDEN_TOLERANCE_TICKS}; lag never gives extra shots. Before that, every tick, the drone flies
 * (beside its owner, parked, or pursuing its target) and every projectile in the air moves. What the drone does is
 * its weapon's {@link DroneWeapon}, found by the weapon's behavior; whatever it is, ammo is set aside and paid through
 * the one {@link DroneSpend} (the shared {@link AmmoLedger}), wear and death follow the rounds really used, and damage
 * goes through the platform in the owner's name, where only a hit the server really dealt counts.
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
        core.projectiles().tick(core::alive, core.platform().logger());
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
        if (!a.body().valid() || !Worlds.same(a.body().location(), owner.getLocation())) {
            // its chunk unloaded, or the owner is in another world without a teleport event reaching us
            if (!core.relocate(s, a, owner)) {
                return;
            }
            a = s.active();
        }
        UnitRuntime rt = core.runtimes().get(a.drone().id(), now);
        DroneWeapon weapon = core.weapon(stats);
        fly(a, type, owner, rt.lock());
        if (weapon != null && weapon.aiming() != DroneWeapon.Aiming.PASSIVE) {
            shoot(s, a, type, stats, owner, rt, now, weapon);
        }
    }

    private void fly(ActiveDrone a, DroneType type, Player owner, LockState lock) {
        DroneBodies.Body body = a.body();
        Location head = body.location();
        LivingEntity target = lock.manual() != null ? lock.manual() : lock.targets().isEmpty() ? null : lock.targets().getFirst();
        if (target != null && (!target.isValid() || target.isDead() || !Worlds.same(head, target.getLocation()))) {
            target = null;
        }
        Location next;
        if (type.stationary() || a.mode() == ActiveDrone.Mode.PARK) {
            next = head;
        } else if (a.mode() == ActiveDrone.Mode.PURSUE && target != null) {
            next = Flight.pursue(head, target, type.flight(), a.course(), core.platform().droneBodies()::room);
        } else {
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                a.setMode(ActiveDrone.Mode.FOLLOW); // its target is gone: back to its owner
            }
            next = Flight.follow(head, owner.getLocation(), onGround(owner), core.settings().leash(), type.flight(),
                    a.course(), core.platform().droneBodies()::room);
        }
        if (target != null) {
            next = Flight.facing(next, tw.sunlittown.ironroost.target.Aim.point(target));
            body.lookAt(tw.sunlittown.ironroost.target.Aim.point(target));
        } else {
            body.lookAt(null);
        }
        next.setYaw(Flight.turned(head.getYaw(), next.getYaw()));
        if (!sameSpot(head, next)) {
            body.move(next); // a parked drone with nothing to face isn't teleported onto itself every tick
        }
    }

    /** Whether the player, or what they ride, stands on something. */
    private static boolean onGround(Player p) {
        Entity carrier = p.getVehicle();
        return (carrier != null ? carrier : (Entity) p).isOnGround();
    }

    static boolean sameSpot(Location a, Location b) {
        return a.getWorld() == b.getWorld() && a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ()
                && a.getYaw() == b.getYaw() && a.getPitch() == b.getPitch();
    }

    /** A check of one candidate at one phase: allowed, hidden only by a wall, or refused. */
    record Check(TargetPolicy.Verdict verdict, boolean hidden) {
    }

    /**
     * Whether the drone may act on {@code e} now, for its weapon's purpose: in range of the drone, alive, allowed by the
     * shared rules (for hurting, every rule; for healing or a shield, only those meant for that purpose)
     * and by the weapon's own rules. A wall in between only makes it wait.
     */
    Check check(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle, LivingEntity e, Phase phase,
                DroneWeapon weapon) {
        if (e == null || e.isDead() || !e.isValid()) {
            return new Check(TargetPolicy.Verdict.refuse("dead"), false);
        }
        DroneShooter shooter = new DroneShooter(a.drone(), type, s, stats.range());
        Purpose purpose = weapon == null ? Purpose.DAMAGE : weapon.purpose();
        TargetContext ctx = TargetPolicy.context(shooter, e, muzzle, muzzle, purpose, phase);
        if (ctx.distanceSquared() > stats.range() * stats.range()) {
            return new Check(TargetPolicy.Verdict.refuse("range"), false);
        }
        TargetPolicy.Verdict v = core.turrets().selector().policy().evaluate(ctx);
        if (v.allowed() && core.guard().forbidden(a.drone(), s.player(), e)) {
            v = TargetPolicy.Verdict.refuse("no-permission");
        }
        if (v.allowed() && weapon != null) {
            String own = weapon.refusal(new ShotContext(core, s, a, type, stats, muzzle, List.of(), null), e);
            if (own != null) {
                v = TargetPolicy.Verdict.refuse(own);
            }
        }
        return new Check(v, !v.allowed() && "line-of-sight".equals(v.reason()));
    }

    private void shoot(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, UnitRuntime rt, long now,
                       DroneWeapon weapon) {
        LockState lock = rt.lock();
        boolean byHand = a.manual();
        if (!byHand && core.mode(a.drone()) == AttackMode.HOLD && weapon.aiming() == DroneWeapon.Aiming.ENEMIES) {
            if (!lock.isEmpty()) {
                lock.lock(List.of(), now);
            }
            return;
        }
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
        AmmoRules rules = core.shotRules(d, stats);
        boolean pays = core.usesAmmo(owner, d);
        boolean broke = d.health(core.maxHealth(s, d)) <= 0;
        if (broke || (pays && AmmoLedger.affordableShots(d.ammo(), rules, core.turrets().ammo().catalog()) <= 0)) {
            rt.setNextScan(now + scan);
            if (!byHand) {
                lock.lock(List.of(), now);
            }
            return;
        }
        Location muzzle = a.body().eye();
        List<LivingEntity> targets = byHand ? handTarget(s, a, type, stats, muzzle, lock, now, weapon)
                : weapon.aiming() == DroneWeapon.Aiming.FRIENDS ? friendTargets(s, a, type, stats, muzzle, lock, now, weapon)
                : autoTargets(s, a, type, stats, muzzle, lock, now, scan, weapon);
        if (targets.isEmpty()) {
            if (!byHand && !lock.isEmpty()) {
                return; // waiting for a hidden target: keep looking at it
            }
            rt.foundNothing();
            // a guard drone only looks through its owner's fights, so it never slows down and strikes back at once
            boolean rest = rt.emptyScans() >= EMPTY_SCANS_BEFORE_IDLE && !GuardDuty.guards(d);
            rt.setNextScan(now + (rest ? idle : scan));
            return;
        }
        rt.foundSomething();
        rt.setNextScan(now + scan);
        // the rest is set before firing: the shot itself can put the drone away (its wear, its owner dying), and the
        // cooldown is taken from here then
        rt.setNextAction(now + Math.max(1, stats.cooldownTicks()));
        if (fire(s, a, type, stats, owner, muzzle, targets, weapon) == 0) {
            rt.setNextAction(now + Math.min(stats.cooldownTicks(), scan));
        }
    }

    private List<LivingEntity> handTarget(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                          LockState lock, long now, DroneWeapon weapon) {
        LivingEntity target = lock.manual();
        Check c = check(s, a, type, stats, muzzle, target, Phase.FIRE, weapon);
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

    /** Friends to heal: chosen again by the weapon for every action, the most hurt first (a full one is never kept). */
    private List<LivingEntity> friendTargets(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                             LockState lock, long now, DroneWeapon weapon) {
        int max = Math.max(1, stats.values().maxTargets());
        List<LivingEntity> found = List.copyOf(weapon.choose(new ShotContext(core, s, a, type, stats, muzzle, List.of(), null), max));
        lock.lock(found, now);
        return found;
    }

    private List<LivingEntity> autoTargets(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                           LockState lock, long now, int scan, DroneWeapon weapon) {
        List<LivingEntity> kept = new ArrayList<>();
        List<LivingEntity> waiting = new ArrayList<>(); // behind a wall for a moment: still locked, not acted on
        Map<UUID, Integer> foes = core.guard().foes(s.player());
        for (LivingEntity e : lock.targets()) {
            if (core.guard().holdsBack(a.drone(), s.player(), e) || core.guard().calm(e, foes)) {
                lock.drop(e);
                continue;
            }
            Check c = check(s, a, type, stats, muzzle, e, Phase.FIRE, weapon);
            if (c.verdict().allowed()) {
                lock.seen(e);
                kept.add(e);
            } else if (c.hidden() && lock.hidden(e, now)) {
                waiting.add(e);
            } else {
                lock.drop(e);
            }
        }
        boolean fresh = !lock.isEmpty() && lock.lockedAt() != Long.MIN_VALUE && now < lock.lockedAt() + scan;
        if (fresh) {
            return kept;
        }
        int max = Math.max(1, stats.values().maxTargets());
        boolean guard = GuardDuty.guards(a.drone());
        Comparator<LivingEntity> order = GuardDuty.order(foes, kept);
        List<LivingEntity> found = guard
                ? core.guard().targets(s.player(), muzzle, max, foes, order,
                        e -> check(s, a, type, stats, muzzle, e, Phase.SELECT, weapon).verdict().allowed())
                : core.turrets().selector().finder().select(new DroneShooter(a.drone(), type, s, stats.range()), muzzle, max, lock,
                        e -> !core.guard().calm(e, foes), order);
        List<LivingEntity> locked = LockState.relock(lock.targets(), waiting, found,
                !guard && type.targeting().keepTarget(), max);
        lock.lock(locked, now);
        return locked.stream().filter(e -> !waiting.contains(e)).toList();
    }

    /**
     * Pays for one action and lets the weapon do it (plan 4.3): rounds for as many targets as the drone can pay for
     * are set aside, the weapon reports each action that really happened, and exactly those are paid for, the rest
     * given back, and the drone worn by the rounds really used, even when the weapon fails half-way. Returns the
     * actions really taken.
     */
    private int fire(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, Location muzzle,
                     List<LivingEntity> targets, DroneWeapon weapon) {
        DroneSpend spend = DroneSpend.begin(core, s, a, stats, owner, targets.size());
        if (spend == null) {
            return 0;
        }
        List<LivingEntity> acting = targets.size() > spend.allowed() ? List.copyOf(targets.subList(0, spend.allowed())) : targets;
        try {
            weapon.fire(new ShotContext(core, s, a, type, stats, muzzle, acting, spend));
        } finally {
            spend.finish();
        }
        if (spend.fired() > 0) {
            core.fired(s, a, acting);
        }
        return spend.fired();
    }
}
