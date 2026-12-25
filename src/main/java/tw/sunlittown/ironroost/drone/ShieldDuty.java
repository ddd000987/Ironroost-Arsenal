package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules.Priority;
import tw.sunlittown.ironroost.drone.weapon.ShieldWeapon;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What shield drones do. When a mob or a player hits someone a drone protects, close enough to its owner, the drone
 * flies there and gives everyone it protects around it a shield ({@link ShieldWeapon}), then rests. The hit itself is
 * never softened. While a shield lasts, hits on whoever has it are seen and heard landing on it. Main thread only.
 */
public final class ShieldDuty {

    /** The drone's head this near to the middle of whoever was hit is there (blocks). */
    private static final double THERE = 2.5;
    /** After this many ticks it does with being in reach, and after this many it gives up. */
    private static final int LATE = 40;
    private static final int LOST = 60;
    /** Whoever was hit may get this much farther away than the range before the drone lets them go (blocks). */
    private static final double SLACK = 4;
    /** Ticks a new shield's ring spreads, and between two hits that are shown on one shield. */
    private static final int SPREAD = 10;
    private static final int SHOW_PAUSE = 6;
    /** Ticks between the dots around someone with a shield. */
    private static final int SHIMMER = 15;
    private static final String RESISTANCE = "RESISTANCE";

    /** A drone on its way. {@code interrupts}: it goes although its shield is still resting. */
    private record Trip(LivingEntity to, long since, boolean interrupts) {
    }

    /** A shield somebody has. {@code resists}: it came with Resistance, so without that it is gone (milk). */
    private static final class Shield {
        final LivingEntity who;
        final long given, until;
        final boolean resists;
        /** The drone that gave it. */
        final UUID from;
        final ShieldRules.Look look;
        long shown = Long.MIN_VALUE;

        Shield(LivingEntity who, long given, long until, boolean resists, UUID from, ShieldRules.Look look) {
            this.from = from;
            this.who = who;
            this.given = given;
            this.until = until;
            this.resists = resists;
            this.look = look;
        }
    }

    /** The ring that shows how far a shield reached. */
    private record Ring(Location middle, double radius, long since, String particle) {
    }

    private final DronesCore core;
    /** By drone. */
    private final Map<UUID, Trip> trips = new HashMap<>();
    /** Drones that owe the one they are locked onto a shield: at first, and whenever that one is hit. */
    private final java.util.Set<UUID> owed = new java.util.HashSet<>();
    /** The tick from which a drone may give a shield again; kept while it is put away, which doesn't recharge it. */
    private final Map<UUID, Long> ready = new HashMap<>();
    /** Drones whose last shield didn't reach their owner, who may interrupt this rest once: until when. */
    private final Map<UUID, Long> ownerWithout = new HashMap<>();
    /** By whoever has it. */
    private final Map<UUID, Shield> shields = new HashMap<>();
    private final List<Ring> rings = new ArrayList<>();

    ShieldDuty(DronesCore core) {
        this.core = core;
    }

    void clear() {
        trips.clear();
        owed.clear();
        ready.clear();
        ownerWithout.clear();
        shields.clear();
        rings.clear();
    }

    /** True while this entity has a shield. */
    public boolean shielded(LivingEntity e) {
        Shield sh = shields.get(e.getUniqueId());
        return sh != null && core.clock().now() < sh.until
                && !(sh.resists && core.platform().actions().effectLevel(e, RESISTANCE) < 0);
    }

    // ------------------------------------------------------------------ somebody is hit

    /**
     * An entity's hit really hurt somebody.
     *
     * @param attacker who is behind it, or null if nobody is
     * @param from     where it came from
     * @param damage   how much health it takes
     */
    public void struck(LivingEntity victim, LivingEntity attacker, Location from, double damage) {
        if (shielded(victim)) {
            show(shields.get(victim.getUniqueId()), from);
            return;
        }
        boolean pet = victim instanceof Tameable t && t.getOwnerUniqueId() != null;
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId()) || ShieldWeapon.needsNone(victim)) {
            return;
        }
        boolean cared = victim instanceof Player || pet; // of anybody else only a drone locked onto them takes notice
        for (PlayerDrones s : core.players()) {
            ActiveDrone a = s.active();
            if (a != null && (cared || victim.equals(a.chosen())) && !a.dying() && a.body().valid() && Worlds.same(a.body().location(), victim.getLocation())) {
                call(s, a, victim, attacker, damage);
            }
        }
    }

    /** Sends one drone, if it is a shield drone that protects the victim and may give a shield now. */
    private void call(PlayerDrones s, ActiveDrone a, LivingEntity victim, LivingEntity attacker, double damage) {
        Drone d = a.drone();
        DroneType type = core.type(d.typeId());
        ResolvedStats stats = core.stats(s, d);
        Player owner = core.platform().player(s.player());
        if (type == null || stats == null || owner == null || a.mode() == ActiveDrone.Mode.MANUAL
                || !(core.weapon(stats) instanceof ShieldWeapon)) {
            return;
        }
        if (a.chosen() != null) { // locked: it is there for that one only
            if (victim.equals(a.chosen()) && core.clock().now() >= ready.getOrDefault(d.id(), Long.MIN_VALUE)) {
                owed.add(d.id());
            }
            return;
        }
        ShotContext shot = context(s, a, type, stats, List.of(), null);
        ShieldRules rules = rules(shot);
        if (!near(a, type, owner, victim, shot, 0) || !shot.friend(victim, rules.whom().who(shot.choices()))
                || onOurSide(shot, rules, attacker)) {
            return;
        }
        long now = core.clock().now();
        Priority first = rules.priority(shot.choices());
        boolean isOwner = victim.getUniqueId().equals(s.player());
        boolean resting = now < ready.getOrDefault(d.id(), Long.MIN_VALUE);
        if (resting && !(isOwner && first == Priority.OWNER && rules.interrupt()
                && now < ownerWithout.getOrDefault(d.id(), Long.MIN_VALUE))) {
            return;
        }
        Trip trip = trips.get(d.id());
        if (trip != null && now - trip.since() <= LOST && !trip.to().isDead() && trip.to().isValid()) {
            boolean better = switch (first) {
                case OWNER -> isOwner && !trip.to().getUniqueId().equals(s.player());
                case HURT -> !trip.to().getUniqueId().equals(victim.getUniqueId()) && left(victim, damage) < left(trip.to(), 0);
                case FIRST -> false;
            };
            if (!better) {
                return;
            }
        }
        if (d.health(core.maxHealth(s, d)) <= 0 || core.usesAmmo(owner, d) && AmmoLedger.affordableShots(d.ammo(),
                core.shotRules(d, stats), core.turrets().ammo().catalog()) <= 0) {
            return;
        }
        trips.put(d.id(), new Trip(victim, now, resting));
    }

    /** True for an attacker who is one of those the drone protects: a stray hit among friends calls nobody. */
    private static boolean onOurSide(ShotContext shot, ShieldRules rules, LivingEntity attacker) {
        Friends.Who who = rules.whom().who(shot.choices());
        return shot.friend(attacker, new Friends.Who(true, who.trusted(), who.sameTown(), who.sameNation(), who.allies(),
                true, false)); // "every player" protects from other players, too
    }

    /** The share of its health the entity has left after losing {@code damage}. */
    private double left(LivingEntity e, double damage) {
        return (e.getHealth() - damage) / Math.max(1, core.platform().actions().maxHealth(e));
    }

    private static boolean stays(ActiveDrone a, DroneType type) {
        return type.stationary() || a.mode() == ActiveDrone.Mode.PARK;
    }

    /** In range of the owner, so that the drone is never led away; of one that stays in its place, in reach of its shield. */
    private static boolean near(ActiveDrone a, DroneType type, Player owner, LivingEntity e, ShotContext shot, double slack) {
        if (stays(a, type)) {
            return inReach(shot, e);
        }
        Location home = owner.getLocation(), at = e.getLocation();
        double range = shot.values().range() + slack;
        return Worlds.same(home, at) && home.distanceSquared(at) <= range * range;
    }

    private static boolean inReach(ShotContext shot, LivingEntity e) {
        double radius = ShieldWeapon.radius(shot);
        Location at = Aim.point(e);
        return Worlds.same(at, shot.muzzle()) && at.distanceSquared(shot.muzzle()) <= radius * radius;
    }

    private ShotContext context(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, List<LivingEntity> targets,
                                DroneSpend spend) {
        return new ShotContext(core, s, a, type, stats, a.body().eye(), targets, spend);
    }

    private static ShieldRules rules(ShotContext shot) {
        return ShieldRules.read(shot.section(ShieldWeapon.ID));
    }

    // ------------------------------------------------------------------ the drone

    /**
     * One tick of a shield drone: once it is with whoever was hit, it gives its shield (which can wear it out).
     * Returns whom it flies to now, or null if it has nowhere to go.
     */
    LivingEntity step(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, ShieldWeapon weapon,
                      long now) {
        UUID id = a.drone().id();
        if (a.chosen() != null) {
            attend(s, a, type, stats, owner, weapon, now);
            return null;
        }
        Trip trip = trips.get(id);
        if (trip == null) {
            return null;
        }
        LivingEntity to = trip.to();
        ShotContext shot = context(s, a, type, stats, List.of(), null);
        long took = now - trip.since();
        boolean reach = inReach(shot, to);
        if (to.isDead() || !to.isValid() || shielded(to) || ShieldWeapon.needsNone(to)
                || !near(a, type, owner, to, shot, SLACK) || took > LOST && !reach) {
            home(a);
            return null;
        }
        boolean there = reach && (stays(a, type) || took >= LATE
                || Aim.point(to).distanceSquared(shot.muzzle()) <= THERE * THERE);
        if (!there) {
            return to;
        }
        home(a);
        give(s, a, type, stats, owner, weapon, trip, now);
        return null;
    }

    /** The owner locked the drone onto somebody, who gets a shield as soon as it is there and may give one. */
    void locked(ActiveDrone a) {
        trips.remove(a.drone().id());
        owed.add(a.drone().id());
    }

    /** The drone has another order now. */
    void released(ActiveDrone a) {
        trips.remove(a.drone().id());
        owed.remove(a.drone().id());
    }

    /** The drone has lost its power, and the shields it gave go out with it. */
    void cut(ActiveDrone a) {
        released(a);
        UUID id = a.drone().id();
        shields.values().removeIf(sh -> {
            if (!sh.from.equals(id)) {
                return false;
            }
            core.platform().actions().endPotion(sh.who, ShieldWeapon.ABSORPTION);
            if (sh.resists) {
                core.platform().actions().endPotion(sh.who, RESISTANCE);
            }
            return true;
        });
    }

    /** One tick of a drone that is locked onto somebody: it gives them the shield it owes them once it can. */
    private void attend(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, ShieldWeapon weapon,
                        long now) {
        UUID id = a.drone().id();
        LivingEntity to = a.chosen();
        if (!owed.contains(id) || now < ready.getOrDefault(id, Long.MIN_VALUE)) {
            return;
        }
        if (shielded(to) || ShieldWeapon.needsNone(to)) {
            owed.remove(id);
        } else if (inReach(context(s, a, type, stats, List.of(), null), to) && (type.stationary()
                || Aim.point(to).distanceSquared(a.body().eye()) <= THERE * THERE)) {
            owed.remove(id);
            give(s, a, type, stats, owner, weapon, new Trip(to, now, false), now);
        }
    }

    /** The trip is over: the drone goes back to its owner. */
    private void home(ActiveDrone a) {
        trips.remove(a.drone().id());
        a.newCourse(); // it finds its place anew
    }

    private void give(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, ShieldWeapon weapon,
                      Trip trip, long now) {
        ShotContext shot = context(s, a, type, stats, List.of(), null);
        Location middle = shot.muzzle();
        middle.setY(trip.to().getLocation().getY() + 0.15);
        give(s, a, type, stats, owner, weapon, trip, weapon.choose(shot, Integer.MAX_VALUE), middle, ShieldWeapon.radius(shot), now);
    }

    /** How many more ticks this drone's shield rests. */
    long rests(ActiveDrone a, long now) {
        return Math.max(0, ready.getOrDefault(a.drone().id(), now) - now);
    }

    /** Whom a shield given by hand reaches now: everyone around the drone but monsters and those its pilot is fighting. */
    List<LivingEntity> around(PilotShot shot) {
        Location middle = shot.muzzle();
        double radius = ShieldWeapon.radius(shot);
        java.util.Set<LivingEntity> out = new java.util.LinkedHashSet<>();
        for (LivingEntity e : core.platform().worlds().nearby(middle, radius)) {
            Location at = Aim.point(e);
            LivingEntity who = Worlds.same(at, middle) && at.distanceSquared(middle) <= radius * radius ? shot.patient(e, false) : null;
            if (who != null && !ShieldWeapon.needsNone(who)) {
                out.add(who);
            }
        }
        return List.copyOf(out);
    }

    /** The owner, who flies the drone by hand, gives everyone around it a shield. False if it has no ammo for that. */
    boolean giveByHand(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, ShieldWeapon weapon,
                       PilotShot shot, long now) {
        List<LivingEntity> targets = around(shot);
        if (rests(a, now) > 0 || targets.stream().allMatch(this::shielded)) {
            return true; // nothing to do now
        }
        double radius = ShieldWeapon.radius(shot);
        Location middle = shot.muzzle(), floor = shot.floor(middle);
        if (middle.getY() - floor.getY() <= radius) {
            middle.setY(floor.getY() + 0.15);
        }
        return give(s, a, type, stats, owner, weapon, new Trip(targets.getFirst(), now, false), targets, middle, radius, now);
    }

    /** {@code middle}, {@code radius}: the ring that shows it. */
    private boolean give(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player owner, ShieldWeapon weapon,
                         Trip trip, List<LivingEntity> targets, Location middle, double radius, long now) {
        DroneSpend spend = targets.contains(trip.to()) ? DroneSpend.begin(core, s, a, stats, owner, 1) : null;
        if (spend == null) {
            return false;
        }
        UUID id = a.drone().id();
        ShotContext shot = context(s, a, type, stats, targets, spend);
        ShieldRules rules = rules(shot);
        // before the shield itself, which can put the drone away (its wear)
        long rested = now + Math.max(0, stats.cooldownTicks());
        ready.values().removeIf(t -> t <= now);
        ownerWithout.values().removeIf(t -> t <= now);
        ready.put(id, rested);
        if (trip.interrupts() || targets.contains(owner)) {
            ownerWithout.remove(id);
        } else {
            ownerWithout.put(id, rested);
        }
        try {
            weapon.fire(shot);
        } finally {
            spend.finish();
        }
        core.fired(s, a, targets);
        boolean resists = ShieldWeapon.resistance(shot) > 0;
        for (LivingEntity e : targets) {
            shields.put(e.getUniqueId(), new Shield(e, now, now + ShieldWeapon.ticks(shot), resists, id, rules.look()));
        }
        rings.add(new Ring(middle, radius, now, rules.look().ring()));
        return true;
    }

    // ------------------------------------------------------------------ what is seen

    /** Every tick, whether or not any drone is out: the shields that are there. */
    void tick(long now) {
        if (!rings.isEmpty()) {
            rings.removeIf(ring -> !spread(ring, now));
        }
        if (!shields.isEmpty()) {
            shields.values().removeIf(sh -> now >= sh.until || sh.who.isDead() || !sh.who.isValid());
            shields.values().forEach(sh -> shimmer(sh, now));
        }
    }

    /** One tick of a ring. False once it is over. */
    private boolean spread(Ring ring, long now) {
        double radius = ring.radius() * (now - ring.since()) / SPREAD;
        if (radius > ring.radius()) {
            return false;
        }
        int dots = (int) Math.max(6, Math.round(radius * 6));
        for (int i = 0; i < dots; i++) {
            double angle = 2 * Math.PI * i / dots;
            core.platform().visuals().particle(ring.middle().clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius),
                    ring.particle(), 1, 0);
        }
        return true;
    }

    /** Dots wind up around somebody who just got a shield; later there is one now and then. */
    private void shimmer(Shield sh, long now) {
        long age = now - sh.given;
        Visuals visuals = core.platform().visuals();
        if (age <= SPREAD) {
            double round = sh.who.getWidth() / 2 + 0.35;
            for (int side = 0; side < 2; side++) {
                double angle = Math.PI * (2.0 * age / SPREAD + side);
                visuals.particle(sh.who.getLocation().clone().add(Math.cos(angle) * round, sh.who.getHeight() * age / SPREAD,
                        Math.sin(angle) * round), sh.look.ring(), 1, 0);
            }
        } else if (age % SHIMMER == 0 && shielded(sh.who)) {
            visuals.particle(Aim.point(sh.who), sh.look.ring(), 1, 0.35);
        }
    }

    /** A hit lands on a shield: the shield is seen on that side of whoever has it, with sparks and a clear ring. */
    private void show(Shield sh, Location from) {
        long now = core.clock().now();
        if (sh.shown != Long.MIN_VALUE && now - sh.shown < SHOW_PAUSE) {
            return;
        }
        sh.shown = now;
        Location middle = Aim.point(sh.who);
        Vector way = Worlds.same(from, middle) ? from.toVector().subtract(middle.toVector()).setY(0) : new Vector();
        if (way.lengthSquared() < 1e-6) {
            way = middle.getDirection().setY(0);
        }
        if (way.lengthSquared() < 1e-6) {
            way = new Vector(0, 0, 1);
        }
        way.normalize();
        Location at = middle.clone().add(way.clone().multiply(sh.who.getWidth() / 2 + 0.5)).setDirection(way);
        Visuals visuals = core.platform().visuals();
        visuals.barrier(at, Math.max(0.5, Math.min(2, sh.who.getHeight() * 0.55)), sh.who.getUniqueId());
        visuals.particle(at, sh.look.spark(), 6, 0.2);
        visuals.sound(at, sh.look.sound(), sh.look.volume(), (float) (sh.look.pitch() * (0.94 + 0.12 * core.random().nextDouble())));
    }
}
