package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.drone.weapon.HomingMissileWeapon;
import tw.sunlittown.ironroost.drone.weapon.ShieldWeapon;
import tw.sunlittown.ironroost.gun.GunFiring;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.combat.SiegeAttack;

import java.util.List;

/**
 * The weapon of a drone flown by hand: it fires for as long as its pilot holds the use key, and a missile drone locks onto
 * whom they attack. It needs no target; what it costs and how often it fires is as ever. One for each flight.
 */
final class PilotGun {

    /** How near to somebody the pilot must look to lock onto them, or for a weapon that needs somebody to work on them (blocks). */
    private static final double NEAR = 0.6;
    /** How far away the pilot is told the distance of what they look at (blocks). */
    private static final double SEES = 64;
    /** Ticks between two looks at whom it is locked onto, and how long they may stay out of sight. */
    private static final int LOOK_EVERY = 5, HIDDEN_TICKS = 40;
    /** Ticks until a key that is held is tried again when there was nobody to help, or no ammo. */
    private static final int AGAIN = 3, EMPTY_AGAIN = 20;

    private final DronesCore core;
    /** When the use key was last heard of: the game sends it again and again while it is held. */
    private long pressed;
    /** A key still held from before they took off does nothing until it is let go. */
    private boolean may;
    private boolean lock;
    private long seen;

    PilotGun(DronesCore core) {
        this.core = core;
        this.pressed = core.clock().now();
    }

    /** The use key was pressed, or is still held. */
    void press() {
        pressed = core.clock().now();
    }

    /** The attack key was pressed. */
    void attack() {
        lock = true;
    }

    /** Its numbers when it is flown by hand: it reaches {@code pilot.range} times as far (2 unless its file says so). */
    private static ResolvedStats byHand(DroneType type, ResolvedStats stats) {
        double times = type.def().settings().getDouble("pilot.range", 2);
        return stats.reaching(times >= 0.1 ? Math.min(times, 10) : 2); // NaN too
    }

    /** One tick. {@code eyes}: where the pilot looks from, and which way. */
    void step(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats own, Player p, Location eyes, long now) {
        ResolvedStats stats = byHand(type, own);
        boolean held = now - pressed <= GunFiring.holdTicks(p);
        may |= !held;
        DroneWeapon weapon = core.weapon(stats);
        if (weapon == null) {
            return;
        }
        PilotShot sight = new PilotShot(core, s, a, type, stats, eyes, List.of(), null);
        if (weapon instanceof HomingMissileWeapon) {
            keepLock(a, stats, p, sight, now);
        }
        lock = false;
        UnitRuntime rt = core.runtimes().get(a.drone().id(), now);
        if (!held || !may || now < a.dazedUntil() || a.dying()) {
            return;
        }
        weapon.held(sight);
        if (now < rt.nextAction()) {
            return;
        }
        if (weapon instanceof ShieldWeapon shield) {
            boolean paid = core.shields().giveByHand(s, a, type, stats, p, shield, sight, now);
            rt.setNextAction(now + (paid ? AGAIN : EMPTY_AGAIN));
            if (!paid) {
                core.pilots().sound(p, "empty");
            }
            return;
        }
        List<LivingEntity> targets = List.of();
        if (a.chosen() != null) {
            targets = List.of(a.chosen());
        } else if (!weapon.firesAhead()) {
            LivingEntity e = lookedAt(sight, stats, weapon);
            if (e == null) {
                return;
            }
            targets = List.of(e);
        }
        DroneSpend spend = DroneSpend.begin(core, s, a, stats, p, 1);
        if (spend == null) {
            rt.setNextAction(now + EMPTY_AGAIN);
            core.pilots().sound(p, "empty");
            return;
        }
        // before firing: the shot itself can put the drone away
        rt.setNextAction(now + Math.max(1, weapon.actionTicks(stats.cooldownTicks())));
        try {
            weapon.fire(new PilotShot(core, s, a, type, stats, eyes, targets, spend));
        } finally {
            spend.finish();
        }
        if (spend.fired() > 0) {
            core.fired(s, a, targets);
        }
    }

    /** What the pilot should know of the weapon: how far away what they look at is, or how long their shield rests. */
    Component status(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats own, Location eyes, long now) {
        ResolvedStats stats = byHand(type, own);
        DroneWeapon weapon = core.weapon(stats);
        if (weapon == null) {
            return Component.empty();
        }
        PilotShot sight = new PilotShot(core, s, a, type, stats, eyes, List.of(), null);
        if (weapon instanceof ShieldWeapon) {
            long rests = core.shields().rests(a, now);
            return rests > 0 ? core.lang().get("drone.pilot.shield-rests", "seconds", (rests + 19) / 20)
                    : core.lang().get("drone.pilot.shield-ready", "count", core.shields().around(sight).size());
        }
        double range = stats.range();
        BulletHit hit = sight.ahead(sight.way(), Math.max(SEES, range), 0);
        if (hit == null) {
            return core.lang().get("drone.pilot.range", "range", DronesCore.fmt(range));
        }
        double far = hit.point().distance(eyes.toVector());
        boolean reaches = far <= range;
        return core.lang().get(reaches ? "drone.pilot.aim" : "drone.pilot.aim-far", "range", DronesCore.fmt(range),
                "aim", (long) (reaches ? Math.floor(far) : Math.ceil(far)));
    }

    /** Whom a weapon that needs somebody would work on where the pilot looks, or null. */
    private static LivingEntity lookedAt(DroneShot sight, ResolvedStats stats, DroneWeapon weapon) {
        BulletHit hit = sight.ahead(sight.way(), stats.range(), NEAR);
        LivingEntity e = hit == null ? null : hit.entity();
        if (e == null || weapon.refusal(sight, e) != null) {
            return null;
        }
        return weapon.purpose() != Purpose.DAMAGE || mayHurt(sight, e) ? e : null;
    }

    private static boolean mayHurt(DroneShot sight, LivingEntity e) {
        return sight.mayHit(e, e.getLocation(), SiegeAttack.Splash.VALID_TARGETS, e);
    }

    /** Locks onto whom the pilot attacks (nobody: lets go), and lets go of one who is gone, too far away or hidden too long. */
    private void keepLock(ActiveDrone a, ResolvedStats stats, Player p, DroneShot sight, long now) {
        if (lock) {
            BulletHit hit = sight.ahead(sight.way(), stats.range(), NEAR);
            LivingEntity e = hit == null ? null : hit.entity();
            boolean ok = e != null && mayHurt(sight, e);
            if (ok || a.chosen() != null) {
                core.pilots().sound(p, ok ? "lock" : "unlock");
            }
            a.choose(ok ? e : null);
            seen = now;
            return;
        }
        LivingEntity e = a.chosen();
        if (e == null || now % LOOK_EVERY != 0) {
            return;
        }
        Location at = Aim.point(e);
        boolean there = !e.isDead() && e.isValid() && Worlds.same(at, sight.muzzle())
                && at.distanceSquared(sight.muzzle()) <= stats.range() * stats.range() && mayHurt(sight, e);
        if (there && sight.clear(sight.muzzle(), at)) {
            seen = now;
        }
        if (!there || now - seen > HIDDEN_TICKS) {
            a.choose(null);
            core.pilots().sound(p, "unlock");
        }
    }
}
