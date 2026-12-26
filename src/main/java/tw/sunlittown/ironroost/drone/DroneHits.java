package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.IronroostApiImpl;
import tw.sunlittown.ironroost.UnitDamage;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.UUID;

/**
 * Hits on the drones that are out, what a flash does to them, and how they are destroyed.
 */
public final class DroneHits {

    static final String DESTROY_SPARK_PARTICLE = "ELECTRIC_SPARK";
    static final int DESTROY_SPARK_COUNT = 6;
    /** Ticks between two chat messages about hits: bullets come many a second. */
    static final int TELL_EVERY_TICKS = 10;
    static final double DESTROY_SPARK_SPREAD = 0.35;

    private final DronesCore core;

    DroneHits(DronesCore core) {
        this.core = core;
    }

    /**
     * Something hurt the body of a drone that is out: {@code by} is who is behind it, or null (an explosion nobody
     * lit). Returns true if it counted.
     */
    boolean struck(DroneBodies.Tag tag, LivingEntity by, double damage) {
        if (by instanceof Player p) {
            return bodyHit(tag, p, damage);
        }
        UUID master = by instanceof org.bukkit.entity.Tameable pet ? pet.getOwnerUniqueId() : null;
        ActiveDrone a = core.active(tag.unitId());
        PlayerDrones s = core.ownerOfActive(tag.unitId());
        if (by instanceof org.bukkit.entity.Mob && core.settings().mobs() == DroneSettings.Mobs.IGNORE || !hittable(tag, a, s) || !(damage > 0)
                || master != null && (master.equals(s.player())
                || core.turrets().protection().pvpRefusal(master, a.body().location()) != null)) {
            return false;
        }
        a.setLastHitTick(core.clock().now());
        hurt(s, a, by, damage);
        return true;
    }

    /**
     * A player hit a drone body (in melee, with a projectile or a blast). Counts only for another player than the owner, where
     * players may fight (the protection plugins and the world's pvp setting decide), and not within
     * {@code hit-cooldown-ticks} of the last hit that counted. Returns true if it counted.
     */
    public boolean bodyHit(DroneBodies.Tag tag, Player attacker, double damage) {
        if (!(damage > 0) || !bodyHitWouldCount(tag, attacker)) {
            return false;
        }
        ActiveDrone a = core.active(tag.unitId());
        a.setLastHitTick(core.clock().now());
        hurt(core.ownerOfActive(tag.unitId()), a, attacker, damage);
        return true;
    }

    /** {@link #bodyHit} for a bullet or a rocket's direct hit: every one counts, and none starts the cooldown. */
    public boolean shot(DroneBodies.Tag tag, Player attacker, double damage) {
        if (!(damage > 0) || !shotWouldCount(tag, attacker)) {
            return false;
        }
        hurt(core.ownerOfActive(tag.unitId()), core.active(tag.unitId()), attacker, damage);
        return true;
    }

    private void hurt(PlayerDrones s, ActiveDrone a, LivingEntity by, double damage) {
        Drone d = a.drone();
        d.setLastHitMillis(core.platform().nowMillis());
        d.setDamageTaken(d.damageTaken() + damage);
        Player owner = core.platform().player(s.player());
        if (by != null) {
            core.guard().attacked(s.player(), by);
        }
        hitFeedback(a.body().eye(), damage, owner, by instanceof Player p ? p : null);
        double max = core.maxHealth(s, d);
        if (d.health(max) <= 0) {
            destroy(s, a);
        } else if (owner != null && core.clock().now() >= a.tellAgainAt()) {
            a.setTellAgainAt(core.clock().now() + TELL_EVERY_TICKS);
            core.lang().send(owner, "drone.hit", "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max));
        }
    }

    /** A flash blinds a drone: it lets go of its target, comes back if it was sent after one, and aims at nothing until then. */
    public void daze(DroneBodies.Tag tag, int ticks) {
        ActiveDrone a = core.active(tag.unitId());
        if (a == null || a.generation() != tag.generation() || a.dying() || ticks <= 0) {
            return;
        }
        DroneType type = core.type(a.drone().typeId());
        DroneWeapon weapon = type == null ? null : core.weapon(core.stats(core.ownerOfActive(tag.unitId()), a.drone()));
        if (weapon == null || weapon.aiming() == DroneWeapon.Aiming.PASSIVE) {
            return; // a shield needs no eyes
        }
        a.setDazedUntil(Math.max(a.dazedUntil(), core.clock().now() + ticks));
        if (a.chosen() != null) {
            core.release(a);
        }
        core.runtimes().get(a.drone().id(), core.clock().now()).lock().clear();
        a.setFacing(null, false);
    }

    /** True if a hit by this player on this body would count now ({@link #bodyHit}'s checks, changing nothing). */
    public boolean bodyHitWouldCount(DroneBodies.Tag tag, Player attacker) {
        ActiveDrone a = core.active(tag.unitId());
        PlayerDrones s = core.ownerOfActive(tag.unitId());
        return hittable(tag, a, s) && shotWouldCount(tag, attacker);
    }

    /** The same for {@link #shot}. */
    public boolean shotWouldCount(DroneBodies.Tag tag, Player attacker) {
        ActiveDrone a = core.active(tag.unitId());
        PlayerDrones s = core.ownerOfActive(tag.unitId());
        return attacker != null && there(tag, a, s) && !attacker.getUniqueId().equals(s.player())
                && core.turrets().protection().pvpRefusal(attacker.getUniqueId(), a.body().location()) == null;
    }

    /** The drones that are out, for turrets that may shoot them ({@code intercept.enemy-drones}). */
    public void airThreats(java.util.function.Consumer<tw.sunlittown.ironroost.target.AirThreat> to) {
        for (PlayerDrones s : core.withDroneOut()) {
            ActiveDrone a = s.active();
            if (a != null && !a.dying() && !a.down()) { // one without power lies on the ground
                to.accept(new AirDrone(s, a));
            }
        }
    }

    private final class AirDrone implements tw.sunlittown.turrets.combat.AntiAirAttack.AirDrone {
        private final PlayerDrones s;
        private final ActiveDrone a;

        AirDrone(PlayerDrones s, ActiveDrone a) {
            this.s = s;
            this.a = a;
        }

        public Object key() { return a; }
        public UUID owner() { return s.player(); }
        public Location at() { return a.body().middle(); }

        public boolean open(tw.sunlittown.turrets.model.Turret by) {
            return s.active() == a && !a.dying() && !a.down()
                    && core.turrets().protection().pvpRefusal(by.owner(), core.platform().worlds().muzzle(by.pos(), 0.5),
                            a.body().location()) == null;
        }

        public void hit(tw.sunlittown.turrets.model.Turret by, double damage) {
            var tag = new DroneBodies.Tag(a.drone().id(), a.generation(), s.player());
            if (!(damage > 0) || !open(by) || !there(tag, a, s)) {
                return;
            }
            LivingEntity body = core.platform().living(a.body().entityId());
            double dealt = body == null ? damage : UnitDamage.ask(core.platform(),
                    () -> IronroostApiImpl.view(core.turrets(), by), body, damage);
            if (!Double.isNaN(dealt) && there(tag, a, s)) {
                hurt(s, a, null, dealt);
            }
        }
    }

    private static boolean there(DroneBodies.Tag tag, ActiveDrone a, PlayerDrones s) {
        return a != null && s != null && a.generation() == tag.generation() && !a.dying();
    }

    private boolean hittable(DroneBodies.Tag tag, ActiveDrone a, PlayerDrones s) {
        return there(tag, a, s) && (core.settings().hitCooldownTicks() <= 0 || a.lastHitTick() == Long.MIN_VALUE
                || core.clock().now() - a.lastHitTick() >= core.settings().hitCooldownTicks());
    }

    /** A counted hit: the hit sound and the floating damage number, as on a turret. */
    private void hitFeedback(Location at, double damage, Player owner, Player attacker) {
        DroneSettings.Feedback f = core.settings().feedback();
        core.platform().visuals().sound(at, f.hitSound(), f.hitVolume(), f.hitPitch());
        core.turrets().numbers().droneHit(at.clone().add(0, 0.5, 0), damage, owner, attacker);
    }

    /** The drone's health is gone: it breaks down once, and falls to the ground ({@link LooseDrones#breakDown}). */
    void destroy(PlayerDrones s, ActiveDrone a) {
        if (a.dying()) {
            return;
        }
        a.setDying();
        DroneSettings.Feedback f = core.settings().feedback();
        if (f.destroyEffect()) { // looks and sounds only: nothing really explodes
            Location at = a.body().middle();
            core.platform().visuals().blast(at, 1.5, new Visuals.BlastStyle("EXPLOSION", 1, f.destroySound(), 1f, 1f));
            if (at != null) {
                core.platform().visuals().farParticle(at, DESTROY_SPARK_PARTICLE, DESTROY_SPARK_COUNT, DESTROY_SPARK_SPREAD);
            }
        }
        if (!a.drone().ammo().busy()) {
            fallDown(s, a);
        } // while rounds are set aside (a volley in flight), it falls once the volley is paid (afterVolley)
    }

    /** After a volley is paid ({@link DroneSpend#finish}): a drone whose health went meanwhile falls now. */
    void afterVolley(PlayerDrones s, ActiveDrone a) {
        if (a.dying() && s.active() == a && !a.drone().ammo().busy()) {
            fallDown(s, a);
        }
    }

    private void fallDown(PlayerDrones s, ActiveDrone a) {
        Location from = a.body().location();
        core.retract(s, null);
        s.setResumeRequested(false);
        core.loose().breakDown(s, a.drone(), core.type(a.drone().typeId()), from);
        core.capture(s);
        core.turrets().storage().requestDrain();
    }
}
