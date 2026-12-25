package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityTargetEvent.TargetReason;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import tw.sunlittown.turrets.combat.TurretDamage;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Mobs that go for drones (config.yml {@code drones.mobs}): those a drone shot, and with {@code hostile} also monsters
 * that see one. The game does the chasing and shooting once a mob has the drone's body for a target; this keeps it there,
 * since a drone's damage is dealt in its owner's name and the mob would turn to them. Main thread only.
 *
 * <p>With the game rule {@code mobGriefing} off the game never lets a mob hurt an armour stand, which a body is, so then
 * the hits are counted here.
 */
public final class MobGrudges implements Listener {

    private static final int CHECK_TICKS = 10, SIGHT_TICKS = 20, STRIKE_TICKS = 20;
    /** Without a new shot from the drone a mob gives up after this long. */
    private static final int FORGET_TICKS = 15 * 20;
    private static final double SIGHT = 16, FAR = 40, REACH = 1.6;
    /** What a projectile that says nothing about its damage does. */
    private static final double PLAIN_SHOT = 5;

    private static final class Hunt {
        final Mob mob;
        UUID unit;
        /** The tick it ends, or MAX_VALUE for one that lasts. */
        long until;
        long struck;

        Hunt(Mob mob) {
            this.mob = mob;
        }
    }

    private final DronesCore core;
    private final Map<UUID, Hunt> hunts = new HashMap<>();
    /** The mob whose target is being set here, whose event is not looked at. */
    private Mob setting;

    MobGrudges(DronesCore core) {
        this.core = core;
    }

    private DroneSettings.Mobs mode() {
        return core.settings().mobs();
    }

    void clear() {
        hunts.clear();
    }

    /** This mob is no longer after a drone. */
    public void forget(UUID mob) {
        hunts.remove(mob);
    }

    /** A drone hurt this one, which is still alive. */
    void provoked(ActiveDrone a, LivingEntity victim) {
        if (mode() != DroneSettings.Mobs.IGNORE && victim instanceof Mob m && !(m instanceof Tameable pet && pet.isTamed())) {
            hunt(a, m, core.clock().now() + FORGET_TICKS);
        }
    }

    private void hunt(ActiveDrone a, Mob mob, long until) {
        LivingEntity body = a.body().entity();
        if (body == null || a.dying()) {
            return;
        }
        Hunt h = hunts.computeIfAbsent(mob.getUniqueId(), k -> new Hunt(mob));
        h.unit = a.drone().id();
        h.until = Math.max(h.until, until);
        aim(mob, body);
    }

    private void aim(Mob mob, LivingEntity target) {
        Mob before = setting;
        setting = mob;
        try {
            mob.setTarget(target);
        } finally {
            setting = before;
        }
    }

    void tick() {
        long now = core.clock().now();
        if (now % CHECK_TICKS == 0) {
            for (Iterator<Hunt> it = hunts.values().iterator(); it.hasNext(); ) {
                if (!goesOn(it.next(), now)) {
                    it.remove();
                }
            }
        }
        if (now % SIGHT_TICKS == 0 && mode() == DroneSettings.Mobs.HOSTILE) {
            for (PlayerDrones s : core.players()) {
                if (s.active() != null && s.active().body().valid()) {
                    seen(s.active());
                }
            }
        }
    }

    private boolean goesOn(Hunt h, long now) {
        Mob mob = h.mob;
        if (!mob.isValid() || mob.isDead()) {
            return false;
        }
        LivingEntity target = mob.getTarget();
        boolean onDrone = target != null && core.platform().droneBodies().tagOf(target) != null;
        ActiveDrone a = core.active(h.unit);
        LivingEntity body = a == null || a.dying() ? null : a.body().entity();
        if (body == null || mode() == DroneSettings.Mobs.IGNORE || now > h.until || !Worlds.same(mob.getLocation(), body.getLocation())
                || mob.getLocation().distanceSquared(body.getLocation()) > FAR * FAR) {
            if (onDrone) {
                aim(mob, null);
            }
            return false;
        }
        if (target != null && !onDrone) {
            return false; // it has found somebody else
        }
        if (target == null || !target.getUniqueId().equals(body.getUniqueId())) {
            aim(mob, body); // the drone has got a new body
        }
        if (!griefing(mob.getWorld())) {
            strike(h, body, now);
        }
        return true;
    }

    /** Monsters that see the drone and are after nobody go for it. */
    private void seen(ActiveDrone a) {
        Location at = a.body().location();
        for (LivingEntity e : core.platform().worlds().nearby(at, SIGHT)) {
            if (e instanceof Mob m && e instanceof Enemy && m.getTarget() == null && !hunts.containsKey(m.getUniqueId())
                    && m.getLocation().distanceSquared(at) <= SIGHT * SIGHT
                    && !core.settings().spareCalm().contains(m.getType().name())
                    && core.platform().worlds().clearLine(a.body().eye(), m)) {
                hunt(a, m, Long.MAX_VALUE);
            }
        }
    }

    // ------------------------------------------------------------------ whom it goes for

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        Hunt h = hunts.get(e.getEntity().getUniqueId());
        if (h == null || h.mob == setting || e.getTarget() == null
                || core.platform().droneBodies().tagOf(e.getTarget()) != null) {
            return;
        }
        ActiveDrone a = core.active(h.unit);
        LivingEntity body = a == null || a.dying() ? null : a.body().entity();
        if (body == null) {
            return;
        }
        TargetReason why = e.getReason();
        if (why == TargetReason.CLOSEST_PLAYER || why == TargetReason.CLOSEST_ENTITY) {
            e.setCancelled(true);
        } else if (why == TargetReason.TARGET_ATTACKED_ENTITY && e.getTarget().getUniqueId().equals(a.drone().owner())) {
            e.setTarget(body); // it takes the drone's shot for its owner's
        }
    }

    /** Whoever hits it by hand gets its attention instead. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!hunts.isEmpty() && DroneDamage.current() == null && TurretDamage.current() == null
                && GuardDuty.attacker(e) instanceof Player) {
            hunts.remove(e.getEntity().getUniqueId());
        }
    }

    // ------------------------------------------------------------------ hits the game doesn't count (mobGriefing off)

    boolean griefing(World world) {
        return core.platform().worlds().mobGriefing(world);
    }

    private void strike(Hunt h, LivingEntity body, long now) {
        var power = h.mob.getAttribute(Attribute.ATTACK_DAMAGE);
        double reach = h.mob.getWidth() / 2 + REACH;
        if (power == null || h.mob instanceof com.destroystokyo.paper.entity.RangedEntity || h.mob instanceof org.bukkit.entity.Creeper
                || now - h.struck < STRIKE_TICKS
                || !h.mob.getBoundingBox().expand(reach).contains(body.getLocation().toVector()) || !h.mob.hasLineOfSight(body)) {
            return;
        }
        h.struck = now;
        h.mob.swingMainHand();
        core.hits().struck(core.platform().droneBodies().tagOf(body), h.mob, power.getValue());
    }

    /** What a mob's projectile does to a drone. */
    static double shot(Projectile p) {
        return p instanceof AbstractArrow arrow ? Math.ceil(arrow.getVelocity().length() * arrow.getDamage()) : PLAIN_SHOT;
    }

    /** A creeper's or fireball's explosion, as the game reckons it. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosion(ExplosionPrimeEvent e) {
        LivingEntity by = e.getEntity() instanceof Mob m ? m
                : e.getEntity() instanceof Projectile p && p.getShooter() instanceof Mob m ? m : null;
        if (by == null || mode() == DroneSettings.Mobs.IGNORE || griefing(e.getEntity().getWorld())) {
            return;
        }
        Location at = e.getEntity().getLocation();
        double wide = e.getRadius() * 2;
        for (PlayerDrones s : new java.util.ArrayList<>(core.players())) {
            ActiveDrone a = s.active();
            if (a == null || !Worlds.same(a.body().location(), at)) {
                continue;
            }
            double near = 1 - a.body().location().distance(at) / wide;
            if (near > 0 && core.platform().droneBodies().clearPath(at.clone().add(0, 0.5, 0), a.body().eye())) {
                core.hits().struck(new DroneBodies.Tag(a.drone().id(), a.generation(), a.drone().owner()), by,
                        Math.floor((near * near + near) / 2 * 7 * wide + 1));
            }
        }
    }
}
