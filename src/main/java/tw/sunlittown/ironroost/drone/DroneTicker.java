package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.drone.weapon.ShieldWeapon;
import tw.sunlittown.ironroost.target.Gunsight;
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
 * (beside its owner, where it was sent, or near the target it is locked onto) and every projectile in the air moves. What the drone does is
 * its weapon's {@link DroneWeapon}, found by the weapon's behavior; whatever it is, ammo is set aside and paid through
 * the one {@link DroneSpend} (the shared {@link AmmoLedger}), wear and death follow the rounds really used, and damage
 * goes through the platform in the owner's name, where only a hit the server really dealt counts.
 */
public final class DroneTicker implements Runnable {

    static final int EMPTY_SCANS_BEFORE_IDLE = 4;

    /** Told when a target the owner locked a drone onto is let go (it died, left, became a friend …). */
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
                core.control().tell(p, DronesCore.Answer.no("controller.lost", "reason", core.control().why(reason)));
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
        core.shields().tick(now);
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

    /** A drone this near to its owner is back; one that gives no shots keeps up with whom it was sent to while this near. */
    private static final double HOME = 3, ESCORTED = 6;
    /** A returning drone this many times farther away than drones may be sent is put beside its owner at once. */
    private static final double FAR_BEHIND = 1.5;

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
        if (a.mode() == ActiveDrone.Mode.RETURN) {
            comeHome(a, type, stats, owner);
        } else if (a.mode() != ActiveDrone.Mode.FOLLOW && !type.stationary() && tooFar(a, owner)) {
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                lose(s, a, "far");
            } else {
                core.release(a);
                core.control().tell(owner, DronesCore.Answer.no("controller.came-back"));
            }
        } else if (a.chosen() != null && gone(a, a.chosen())) {
            lose(s, a, "dead");
        } else if (a.chosen() != null && !type.stationary() && outrun(a, stats, core.weapon(stats))) {
            lose(s, a, "outrun");
        }
        UnitRuntime rt = core.runtimes().get(a.drone().id(), now);
        DroneWeapon weapon = core.weapon(stats);
        LivingEntity called = null;
        if (weapon instanceof ShieldWeapon shield) {
            called = core.shields().step(s, a, type, stats, owner, shield, now);
            if (s.active() != a) {
                return; // that shield wore it out
            }
        }
        fly(a, type, stats, owner, rt.lock(), called, weapon);
        core.control().mark(a, owner, weapon, now);
        if (weapon != null && weapon.aiming() != DroneWeapon.Aiming.PASSIVE) {
            shoot(s, a, type, stats, owner, rt, now, weapon);
        }
    }

    /** A drone away on an order comes back once its owner is this far from it, or from its target. */
    private boolean tooFar(ActiveDrone a, Player owner) {
        double most = core.settings().controller().maxDistance();
        Location at = owner.getLocation();
        return at.distanceSquared(a.body().location()) > most * most
                || a.chosen() != null && Worlds.same(at, a.chosen().getLocation())
                && at.distanceSquared(a.chosen().getLocation()) > most * most;
    }

    /** True once the target has been out of reach for a while and the drone, with nothing in its way, gets no nearer. */
    private boolean outrun(ActiveDrone a, ResolvedStats stats, DroneWeapon weapon) {
        double gap = a.body().location().distance(a.chosen().getLocation());
        if (gap <= (passive(weapon) ? ESCORTED : stats.range())) {
            a.caughtUp();
            return false;
        }
        return !a.course().hindered() && a.behind(gap) > core.settings().controller().loseTicks();
    }

    /** A drone on its way back: beside its owner it follows them again, and one that can't get there is put there. */
    private void comeHome(ActiveDrone a, DroneType type, ResolvedStats stats, Player owner) {
        double gap = a.body().location().distance(owner.getLocation());
        if (type.stationary() || gap <= HOME) {
            a.setMode(ActiveDrone.Mode.FOLLOW);
            a.course().comesAt(type.speed(stats) / 20);
        } else if (a.behind(gap) > core.settings().controller().loseTicks()
                || gap > core.settings().controller().maxDistance() * FAR_BEHIND) {
            a.body().move(Flight.spawnPoint(owner.getLocation(), false, type.flight(), core.platform().droneBodies()::room));
            a.setMode(ActiveDrone.Mode.FOLLOW);
        }
    }

    private static boolean passive(DroneWeapon weapon) {
        return weapon == null || weapon.aiming() == DroneWeapon.Aiming.PASSIVE;
    }

    private static boolean gone(ActiveDrone a, LivingEntity e) {
        return !e.isValid() || e.isDead() || !Worlds.same(a.body().location(), e.getLocation());
    }

    /** The target the drone was locked onto is out of the question: it goes back to its owner. */
    private void lose(PlayerDrones s, ActiveDrone a, String reason) {
        LivingEntity target = a.chosen();
        core.release(a);
        for (LockLost l : lockListeners) {
            l.lost(s, a, target, reason);
        }
    }

    /** {@code called}: whom it hurries to with a shield, or null. */
    private void fly(ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, LockState lock, LivingEntity called,
                     DroneWeapon weapon) {
        DroneBodies.Body body = a.body();
        Location head = body.location();
        LivingEntity target = called != null ? called : a.chosen() != null ? a.chosen()
                : a.facing() != null && lock.holds(a.facing()) ? a.facing() : lock.first();
        if (target != null && gone(a, target)) {
            target = null;
        }
        Flight.PathCheck room = core.platform().droneBodies()::room;
        double speed = type.speed(stats) / 20;
        Location next;
        if (type.stationary()) {
            next = head;
        } else if (a.mode() == ActiveDrone.Mode.PARK) {
            next = a.post() == null ? head : Flight.station(head, a.post(), type.flight(), speed, a.course(), room);
        } else if (a.chosen() != null) {
            next = passive(weapon) ? Flight.escort(head, a.chosen(), type.flight(), speed, a.course(), room)
                    : Flight.pursue(head, a.chosen(), stats.range() / 2, type.flight(), speed, a.course(), room);
        } else if (called != null) {
            next = Flight.rush(head, called, type.flight(), speed, room);
        } else if (a.mode() == ActiveDrone.Mode.RETURN) {
            next = Flight.escort(head, owner, type.flight(), speed, a.course(), room);
        } else {
            next = Flight.follow(head, owner.getLocation(), onGround(owner), core.settings().leash(), type.flight(),
                    a.course(), room);
        }
        if ((a.chosen() != null || a.post() != null) && a.course().stuck()) {
            core.control().tell(owner, DronesCore.Answer.no("controller.stuck"));
        }
        if (target != null) {
            next = Flight.facing(next, tw.sunlittown.ironroost.target.Aim.point(target));
            body.lookAt(tw.sunlittown.ironroost.target.Aim.point(target));
        } else {
            Location to = a.mode() == ActiveDrone.Mode.RETURN ? owner.getLocation() : a.post();
            if (to != null && next.distanceSquared(to) > 1) { // on its way: it looks where it goes
                next = Flight.facing(next, to);
                next.setPitch(0);
            }
            body.lookAt(null);
            a.setFacing(null, false);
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

    /**
     * A check of one candidate at one phase: allowed, hidden only by a wall, or refused. {@code passing}: what keeps
     * it from being acted on is only where it and the drone are, and passes when they move.
     */
    record Check(TargetPolicy.Verdict verdict, boolean hidden, boolean passing) {
        Check(TargetPolicy.Verdict verdict, boolean hidden) {
            this(verdict, hidden, hidden);
        }
    }

    /**
     * Why the owner can't lock the drone onto {@code e}. For hurting, every rule counts but the switches of the target
     * groups; how far away it is and what stands in between don't matter yet. Anybody and any pet may be healed or
     * given a shield.
     */
    TargetPolicy.Verdict mayLock(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, LivingEntity e,
                                 DroneWeapon weapon) {
        if (e.isDead() || !e.isValid() || !Worlds.same(a.body().location(), e.getLocation())) {
            return TargetPolicy.Verdict.refuse("dead");
        }
        if (weapon.purpose() != Purpose.DAMAGE) {
            boolean pet = e instanceof org.bukkit.entity.Tameable t && t.getOwnerUniqueId() != null;
            return !(e instanceof Player) && !pet ? TargetPolicy.Verdict.refuse("not-friend")
                    : ShieldWeapon.needsNone(e) ? TargetPolicy.Verdict.refuse("game-mode") : TargetPolicy.Verdict.ALLOW;
        }
        if (playersForbidden(s, e)) {
            return TargetPolicy.Verdict.refuse("no-permission");
        }
        Location muzzle = a.body().eye();
        DroneShooter shooter = new DroneShooter(a.drone(), type, s, stats.range(), e);
        TargetPolicy policy = core.turrets().selector().policy();
        TargetPolicy.Verdict v = policy.evaluate(TargetPolicy.context(shooter, e, muzzle, muzzle, Purpose.DAMAGE, Phase.SELECT));
        return !v.allowed() && "line-of-sight".equals(v.reason())
                ? policy.evaluate(TargetPolicy.context(shooter, e, muzzle, muzzle, Purpose.DAMAGE, Phase.IMPACT)) : v;
    }

    /** True for a player whom the owner may not let their drone shoot. */
    private boolean playersForbidden(PlayerDrones s, LivingEntity e) {
        Player owner = e instanceof Player ? core.platform().player(s.player()) : null;
        return e instanceof Player && (owner == null || !owner.hasPermission(DronesCore.PERM_TARGET_PLAYERS));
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
        DroneShooter shooter = new DroneShooter(a.drone(), type, s, stats.range(), a.chosen());
        Purpose purpose = weapon == null ? Purpose.DAMAGE : weapon.purpose();
        TargetContext ctx = TargetPolicy.context(shooter, e, muzzle, muzzle, purpose, phase);
        if (ctx.distanceSquared() > stats.range() * stats.range()) {
            return new Check(TargetPolicy.Verdict.refuse("range"), false, true);
        }
        TargetPolicy.Verdict v = core.turrets().selector().policy().evaluate(ctx);
        if (v.allowed() && (core.guard().forbidden(a.drone(), s.player(), e)
                || purpose == Purpose.DAMAGE && shooter.ordered(e) && playersForbidden(s, e))) {
            v = TargetPolicy.Verdict.refuse("no-permission");
        }
        if (v.allowed() && weapon != null) {
            String own = weapon.refusal(new ShotContext(core, s, a, type, stats, muzzle, List.of(), null), e);
            if (own != null) {
                return new Check(TargetPolicy.Verdict.refuse(own), "line-of-sight".equals(own), true);
            }
        }
        return new Check(v, !v.allowed() && "line-of-sight".equals(v.reason()));
    }

    private void shoot(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, UnitRuntime rt, long now,
                       DroneWeapon weapon) {
        LockState lock = rt.lock();
        boolean byHand = a.chosen() != null;
        if (!byHand && core.mode(a.drone()) == AttackMode.HOLD && weapon.aiming() == DroneWeapon.Aiming.ENEMIES) {
            if (!lock.isEmpty()) {
                lock.lock(List.of(), now);
            }
            return;
        }
        if (now < a.dazedUntil() || now < rt.nextAction()) {
            return;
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
        List<LivingEntity> targets = byHand ? handTarget(s, a, type, stats, muzzle, weapon)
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
        if (!pointed(a, targets.getFirst())) {
            return; // still turning: nothing is paid, and it looks again on the next tick
        }
        // the rest is set before firing: the shot itself can put the drone away (its wear, its owner dying), and the
        // cooldown is taken from here then
        int wait = weapon.actionTicks(stats.cooldownTicks());
        rt.setNextAction(now + Math.max(1, wait));
        if (fire(s, a, type, stats, owner, muzzle, targets, weapon) == 0 && wait >= stats.cooldownTicks()) {
            rt.setNextAction(now + Math.min(stats.cooldownTicks(), scan));
        }
    }

    /** True once the drone faces the target; {@link #fly} turns it there a little on every tick. */
    private static boolean pointed(ActiveDrone a, LivingEntity target) {
        boolean following = a.aimed() && a.facing() == target;
        boolean on = Gunsight.on(a.body().off(tw.sunlittown.ironroost.target.Aim.point(target)), following);
        a.setFacing(target, on);
        return on;
    }

    /** The target its owner locked it onto, if it can act on it now. */
    private List<LivingEntity> handTarget(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Location muzzle,
                                          DroneWeapon weapon) {
        LivingEntity target = a.chosen();
        Check c = check(s, a, type, stats, muzzle, target, Phase.FIRE, weapon);
        if (c.verdict().allowed()) {
            return List.of(target);
        }
        if (!c.passing()) {
            lose(s, a, c.verdict().reason());
        }
        return List.of(); // the drone flies to where it can act; never swapped for another target on its own
    }

    /** Friends to heal: chosen by the weapon for every action, which may stay with those it held (a full one is never kept). */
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
