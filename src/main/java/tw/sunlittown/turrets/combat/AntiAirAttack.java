package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.ironroost.target.AirThreats;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Motor;
import tw.sunlittown.turrets.platform.ProjectileLook;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToLongBiFunction;

/**
 * The anti-air turret: a gun for targets within {@code gun-range}, and four launch tubes whose missiles follow targets
 * further away, creatures and other players' drones alike. The tubes are fired one after the other and loaded again
 * together. The gun also shoots down rockets, shells and the like before they land near the turret
 * ({@link Interceptor}). Main thread only.
 */
public final class AntiAirAttack implements Interceptor {

    public static final String ID = "anti_air";
    /** The weapon name its missiles sound like. */
    public static final String MISSILE_SOUNDS = "anti_air_missile";
    public static final int TUBES = 4;
    /** Ticks without a shot after which the gun has stopped. */
    private static final int PAUSE = 2;
    public static final int ALL_LOADED = (1 << TUBES) - 1;

    /** A target this much further away than the gun reaches is left to the missiles again (blocks). */
    static final double GUN_HOLD = 2;
    /** Without a target for this long, the tubes are filled up. */
    static final int LOST_TICKS = 20;
    /** Ticks between two missiles sliding into their tubes. */
    static final int SLIDE_TICKS = 5;
    /** The turret turns to a threat from this many times the gun's range on. */
    static final double WATCH = 2;
    /** Steps in which a missile is seen to join its real path, which starts at the muzzle and not at its tube. */
    private static final int JOIN_STEPS = 5;
    private static final double MOST_CLOSE_IN = 4;
    /** A missile that lost its target looks this far around itself for another one (blocks). */
    static final double NEXT_TARGET = 24;
    /** Without another target it flies on and only blows up this far from its turret (blocks). */
    static final double SAFE_DISTANCE = 20;
    /** How wide a drone is to a missile (blocks). */
    private static final double DRONE_WIDTH = 0.6;

    private static final Visuals.BlastStyle SHOT_DOWN =
            new Visuals.BlastStyle("EXPLOSION", 1, "minecraft:entity.firework_rocket.blast", 1f, 0.8f);
    /** An EMP grenade that is shot down only gives a few sparks. */
    private static final Visuals.BlastStyle FIZZLED =
            new Visuals.BlastStyle("ELECTRIC_SPARK", 12, "minecraft:entity.firework_rocket.blast", 0.7f, 1.4f);

    public record MissileRules(double speed, double turn, int intervalTicks, int rounds, int perTarget, int maxFlightTicks,
                               double triggerDistance, String trail, Visuals.ShellStyle shell, Visuals.BlastStyle blast,
                               TurretType.Effects launch) {
    }

    /** {@code hits}: bullets it takes to shoot one down; a kind that isn't there is left alone. */
    public record InterceptRules(boolean enabled, double radius, int cooldownTicks, Map<AirThreat.Kind, Integer> hits,
                                 boolean enemyDrones) {
        boolean shootsDrones() {
            return enabled && enemyDrones;
        }
    }

    public record Rules(MissileRules missile, InterceptRules intercept) {
    }

    /** One turret's launch tubes. */
    private static final class Rack {
        /** Bit n: tube n has a missile. */
        int loaded = ALL_LOADED;
        long nextLaunch;
        /** The tubes are being filled up; a missile slides in at every {@link #nextSlide}. */
        boolean filling;
        long nextSlide;
        long lastLaunch;
        long engagedAt = Long.MIN_VALUE / 2;
        int reloadTicks;
        /** The creature the gun has taken over from the missiles. */
        UUID gunTarget;
        /** When the gun began to fire, and its last shot. */
        long firingSince;
        long lastShot = Long.MIN_VALUE / 2;
        /** Tells that the gun has stopped; null while it is silent. */
        Runnable stopped;
        /** What the volley that is about to be fired uses. */
        boolean missileNext;

        int next() {
            return loaded == 0 ? -1 : Integer.numberOfTrailingZeros(loaded);
        }
    }

    private final WorldBridge worlds;
    private final Visuals visuals;
    private final TargetSelector selector;
    private final Friends friends;
    private final AirThreats threats;
    private final LongSupplier clock;
    private final BurstAttack gun = new BurstAttack();
    private final Map<UUID, Rack> racks = new HashMap<>();
    private final List<Missile> flying = new ArrayList<>();
    private Map<String, Rules> rules = Map.of();
    /** Shots a turret has ammo for. */
    private ToLongBiFunction<Turret, TurretType> affordable = (t, type) -> Long.MAX_VALUE;

    public AntiAirAttack(WorldBridge worlds, Visuals visuals, TargetSelector selector, Friends friends, AirThreats threats,
                         LongSupplier clock) {
        this.worlds = worlds;
        this.visuals = visuals;
        this.selector = selector;
        this.friends = friends;
        this.threats = threats;
        this.clock = clock;
        threats.add(to -> flying.forEach(to));
    }

    @Override
    public String id() {
        return ID;
    }

    /** How the attack asks what a turret has ammo for. */
    public void ammo(ToLongBiFunction<Turret, TurretType> affordable) {
        this.affordable = affordable;
    }

    // ------------------------------------------------------------------ settings

    public void load(Collection<TurretType> types, List<String> problems) {
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            if (ID.equals(t.attack())) {
                m.put(t.id(), read(t.section(), problems, "turrets/" + t.id()));
            }
        }
        rules = Map.copyOf(m);
    }

    public Rules rules(TurretType type) {
        Rules r = rules.get(type.id());
        return r != null ? r : read(type.section(), new ArrayList<>(), "");
    }

    private static ConfigurationSection part(ConfigurationSection s, String key) {
        ConfigurationSection part = s == null ? null : s.getConfigurationSection(key);
        return part == null ? new MemoryConfiguration() : part;
    }

    static Rules read(ConfigurationSection section, List<String> problems, String where) {
        ConfigurationSection s = part(section, "missile");
        String w = where + ".missile";
        ConfigurationSection shell = part(s, "shell"), blast = part(s, "blast");
        String item = shell.getString("item", ProjectileLook.MISSILE.item());
        String model = shell.getString("item-model", "");
        String trail = s.getString("trail-particle", "SMOKE");
        MissileRules missile = new MissileRules(
                Merge.clamp(s, "speed", 3, 0.05, 4, problems, w),
                Math.toRadians(Merge.clamp(s, "turn-degrees", 25, 5, 180, problems, w)),
                (int) Merge.clamp(s, "interval-ticks", 20, 1, 1200, problems, w),
                (int) Merge.clamp(s, "rounds", 30, 1, 10000, problems, w),
                (int) Merge.clamp(s, "per-target", 2, 1, TUBES, problems, w),
                (int) Merge.clamp(s, "max-flight-ticks", 100, 1, 1200, problems, w),
                Merge.clamp(s, "trigger-distance", 1, 0, 8, problems, w),
                trail == null || trail.isBlank() ? "NONE" : trail.trim(),
                new Visuals.ShellStyle(item, model, ProjectileLook.MISSILE.unlessChanged(item, model),
                        (float) Merge.clamp(shell, "scale", 0.6, 0.05, 4, problems, w + ".shell"), "NONE"),
                new Visuals.BlastStyle(blast.getString("particle", "EXPLOSION"),
                        (int) Merge.clamp(blast, "particle-count", 2, 0, 100, problems, w + ".blast"),
                        blast.getString("sound", "minecraft:entity.dragon_fireball.explode"),
                        (float) blast.getDouble("volume", 1), (float) blast.getDouble("pitch", 1.2)),
                TurretType.Effects.read(part(s, "effects")));
        ConfigurationSection i = part(section, "intercept");
        w = where + ".intercept";
        ConfigurationSection h = part(i, "hits");
        Map<AirThreat.Kind, Integer> hits = new EnumMap<>(AirThreat.Kind.class);
        for (Map.Entry<AirThreat.Kind, Integer> e : Map.of(AirThreat.Kind.ROCKET, 3, AirThreat.Kind.EMP, 6, AirThreat.Kind.MISSILE, 3,
                AirThreat.Kind.SHELL, 5, AirThreat.Kind.TNT, 8, AirThreat.Kind.FIREBALL, 3).entrySet()) {
            int n = (int) Merge.clamp(h, e.getKey().name().toLowerCase(java.util.Locale.ROOT), e.getValue(), 0, 1000, problems, w + ".hits");
            if (n > 0) {
                hits.put(e.getKey(), n);
            }
        }
        return new Rules(missile, new InterceptRules(i.getBoolean("enabled", true),
                Merge.clamp(i, "radius", 16, 0, 64, problems, w),
                (int) Merge.clamp(i, "cooldown-ticks", 1, 1, 200, problems, w),
                hits, i.getBoolean("enemy-drones", true)));
    }

    static double gunRange(LevelStats stats) {
        return Math.min(stats.range(), stats.extra("gun-range", 16));
    }

    private static double distance(Location muzzle, LivingEntity e) {
        return Math.sqrt(TargetPolicy.distanceSquared(muzzle, e));
    }

    // ------------------------------------------------------------------ creatures: the gun near, missiles far away

    /** What other turrets deal with comes last; of the rest those the gun reaches first, each in the turret's own order. */
    @Override
    public List<LivingEntity> chooseTargets(TargetRequest request) {
        int max = request.stats().maxTargets();
        List<LivingEntity> found = new ArrayList<>(request.enemies().apply(Math.max(max, 8)));
        double reach = gunRange(request.stats());
        found.sort(Comparator.<LivingEntity, Boolean>comparing(request.taken()::test)
                .thenComparing(e -> distance(request.muzzle(), e) > reach)); // keeps the order within each part
        return found.size() > max ? List.copyOf(found.subList(0, max)) : found;
    }

    /** A target within the gun's reach comes before one the missiles have to deal with. */
    @Override
    public boolean staysOn(LivingEntity held, LevelStats stats, Location muzzle, List<LivingEntity> others) {
        double reach = gunRange(stats);
        return others.isEmpty() || distance(muzzle, held) <= reach || distance(muzzle, others.getFirst()) > reach;
    }

    /** The slower of its two weapons: it says little about which of them will do the work. */
    @Override
    public double damagePerSecond(LevelStats stats) {
        return Math.min(Interceptor.super.damagePerSecond(stats), stats.extra("missile-damage", 12) * TUBES * 20 / Math.max(1, reloadTicks(stats)));
    }

    @Override
    public double onTheWay(Turret turret, LivingEntity target) {
        double damage = 0;
        for (Missile f : flying) {
            if (f.target == target && f.ctx.turret().owner().equals(turret.owner())) {
                damage += f.ctx.stats().extra("missile-damage", 12)
                        * f.ctx.hooks().damageScale.applyAsDouble(f.ctx.type(), target);
            }
        }
        return damage;
    }

    @Override
    public int shotCost(Turret turret, TurretType type, LevelStats stats, Location muzzle, List<LivingEntity> targets) {
        long now = clock.getAsLong();
        MissileRules m = rules(type).missile();
        Rack r = racks.computeIfAbsent(turret.id(), id -> new Rack());
        LivingEntity target = targets.getFirst();
        r.engagedAt = now;
        double reach = gunRange(stats) + (target.getUniqueId().equals(r.gunTarget) ? GUN_HOLD : 0);
        if (distance(muzzle, target) <= reach) {
            r.gunTarget = target.getUniqueId();
            r.missileNext = false;
            return 1;
        }
        r.gunTarget = null;
        r.missileNext = true;
        r.reloadTicks = reloadTicks(stats);
        boolean ready = ready(turret, r, m, now, f -> f.target == target)
                && !(Teamwork.on(turret, type) && onTheWay(turret, target) >= Teamwork.health(target));
        return ready ? m.rounds() : 0;
    }

    /** True if a missile can be launched now at what the missiles {@code same} is true for follow already. */
    private boolean ready(Turret turret, Rack r, MissileRules m, long now, Predicate<Missile> same) {
        return r.next() >= 0 && !r.filling && now >= r.nextLaunch
                && flying.stream().filter(f -> f.ctx.turret().id().equals(turret.id()) && same.test(f)).count() < m.perTarget();
    }

    private static int reloadTicks(LevelStats stats) {
        return (int) Math.clamp(stats.extra("missile-reload-ticks", 180), 0, 12000);
    }

    @Override
    public int fire(FireContext ctx) {
        Rack r = racks.computeIfAbsent(ctx.turret().id(), id -> new Rack());
        if (!r.missileNext) {
            firing(r, ctx);
            return gun.fire(ctx);
        }
        launch(r, ctx, ctx.targets().getFirst(), null);
        return 0;
    }

    /** Fires the next tube at a creature or a drone. */
    private void launch(Rack r, FireContext ctx, LivingEntity target, AirDrone drone) {
        int tube = r.next();
        if (tube < 0) {
            return;
        }
        long now = clock.getAsLong();
        MissileRules m = rules(ctx.type()).missile();
        ctx.fromTube(tube);
        r.loaded &= ~(1 << tube);
        r.lastLaunch = now;
        r.nextLaunch = now + m.intervalTicks();
        Location from = ctx.barrelEnd();
        ctx.effects().shoot(MISSILE_SOUNDS, m.launch(), from);
        flying.add(new Missile(ctx, m, target, drone, from));
        ctx.fired();
    }

    /** Which tubes have a missile now: bit n for tube n (left upper, right upper, left lower, right lower). */
    public int loaded(UUID turret) {
        Rack r = racks.get(turret);
        return r == null ? ALL_LOADED : r.loaded;
    }

    /** Moves the missiles and fills the tubes; every tick. {@code find} gives a turret's type and itself while it stands. */
    public void tick(java.util.function.Function<UUID, Turret> find, java.util.function.Function<String, TurretType> types) {
        long now = clock.getAsLong();
        for (Missile f : List.copyOf(flying)) {
            if (flying.contains(f) && f.step()) {
                f.end();
            }
        }
        for (Iterator<Map.Entry<UUID, Rack>> it = racks.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Rack r = e.getValue();
            if (r.stopped != null && now - r.lastShot > PAUSE) {
                r.stopped.run();
                r.stopped = null;
            }
            if (r.loaded == ALL_LOADED && !r.filling && now - r.engagedAt > LOST_TICKS && now >= r.nextLaunch) {
                it.remove(); // as good as new
                continue;
            }
            if (r.loaded == ALL_LOADED) {
                r.filling = false;
                continue;
            }
            Turret t = find.apply(e.getKey());
            TurretType type = t == null ? null : types.apply(t.typeId());
            if (type != null) {
                fill(r, t, type, now);
            }
        }
    }

    /**
     * An empty rack is filled so that it is full when its reload time ends. Without a target a half empty one is filled
     * at once, but its next missile has to wait as long as loading that many takes.
     */
    private void fill(Rack r, Turret t, TurretType type, long now) {
        int empty = TUBES - Integer.bitCount(r.loaded);
        if (!r.filling) {
            boolean lost = now - r.engagedAt > LOST_TICKS;
            if (r.loaded != 0 && !lost) {
                return;
            }
            r.nextLaunch = Math.max(r.nextLaunch, r.lastLaunch + (long) r.reloadTicks * empty / TUBES);
            if (!lost && now < r.nextLaunch - (long) SLIDE_TICKS * empty) {
                return;
            }
            r.filling = true;
            r.nextSlide = now;
        }
        if (now < r.nextSlide || affordable.applyAsLong(t, type) < rules(type).missile().rounds()) {
            return; // tubes stay empty while there isn't enough ammo for a missile
        }
        r.loaded |= Integer.lowestOneBit(~r.loaded & ALL_LOADED);
        r.nextSlide = now + SLIDE_TICKS;
        if (r.loaded == ALL_LOADED) {
            r.filling = false;
            r.nextLaunch = Math.max(r.nextLaunch, now + SLIDE_TICKS);
        }
    }

    /** The turret is gone, and with it its missiles in the air. */
    public void forget(UUID turret) {
        racks.remove(turret);
        for (Missile f : List.copyOf(flying)) {
            if (f.ctx.turret().id().equals(turret)) {
                f.end();
            }
        }
    }

    public void clear() {
        List.copyOf(flying).forEach(Missile::end);
        racks.clear();
    }

    /** Missiles in the air. */
    public int flying() {
        return flying.size();
    }

    /**
     * A missile follows its target and explodes at it, at a wall, or when its time is up. Only valid targets are hurt.
     * When its target is gone it takes another one near it, or flies straight on until it is well away from the turret.
     */
    private final class Missile implements AirThreat {

        final FireContext ctx;
        /** The creature or the drone it follows; both null while there is nothing. */
        LivingEntity target;
        AirDrone drone;
        private final MissileRules m;
        /** From its real path to where it is seen at first. */
        private final Vector beside;
        private final Impact impact;
        private Location at;
        private Vector heading;
        private int age;
        private Visuals.Shown shown;

        Missile(FireContext ctx, MissileRules m, LivingEntity target, AirDrone drone, Location tube) {
            this.ctx = ctx;
            this.m = m;
            this.target = target;
            this.drone = drone;
            this.at = ctx.muzzle().clone();
            this.beside = tube.toVector().subtract(at.toVector());
            this.impact = new Impact(ctx.nextProjectile());
            this.heading = way();
        }

        private boolean follows() {
            return drone != null ? mayShoot(ctx, drone) && Worlds.same(at, drone.at()) : target != null && follows(target);
        }

        /** The middle of what it follows. */
        private Location goal() {
            return drone != null ? drone.at() : Aim.point(target);
        }

        private Vector way() {
            Vector way = goal().toVector().subtract(at.toVector());
            return way.lengthSquared() < 1e-9 ? new Vector(0, 1, 0) : way.normalize();
        }

        /** One tick. True when it is over. */
        boolean step() {
            if (!ctx.sourceStillThere()) {
                return true;
            }
            if (!follows()) {
                drone = null;
                target = another();
            }
            boolean led = target != null || drone != null;
            Vector before = heading.clone().multiply(m.speed());
            double left = m.speed();
            if (led) {
                Vector way = way();
                left = goal().distance(at);
                double closeIn = Math.min(MOST_CLOSE_IN, 2 * m.speed() / m.turn());
                heading = left < closeIn ? way : Aim.turned(heading, way, m.turn());
            } else if (at.distanceSquared(ctx.muzzle()) >= SAFE_DISTANCE * SAFE_DISTANCE) {
                return burst(false); // nothing left to follow
            }
            Location to = at.clone().add(heading.clone().multiply(Math.min(m.speed(), left)));
            if (!worlds.isLoaded(new BlockPos(to.getWorld() == null ? ctx.turret().pos().world()
                    : to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ()))) {
                return true;
            }
            if (!worlds.clear(at, to)) {
                return burst(led);
            }
            at = to;
            age++;
            if (age >= m.maxFlightTicks() || led && reached()) {
                return burst(led);
            }
            Location seen = at.clone().add(beside.clone().multiply(Math.max(0, 1 - age / (double) JOIN_STEPS)));
            if (shown == null) {
                shown = visuals.show(seen, heading, m.shell());
                if (Motor.is(m.trail())) {
                    shown.burn();
                }
            } else {
                shown.move(seen);
            }
            Motor.trail(visuals, m.trail(), seen, heading.clone().multiply(Math.min(m.speed(), left)),
                    before, at.distance(ctx.muzzle()));
            return false;
        }

        private boolean reached() {
            double near = m.triggerDistance() + (drone != null ? DRONE_WIDTH : target.getWidth()) / 2;
            return goal().distanceSquared(at) <= near * near;
        }

        private boolean follows(LivingEntity e) {
            return !e.isDead() && e.isValid() && Worlds.same(at, e.getLocation())
                    && selector.allowed(ctx.turret(), ctx.type(), ctx.stats(), e, at, ctx.muzzle());
        }

        /**
         * The nearest creature around it that the turret may shoot and nothing is in front of, or null. One that other
         * missiles are going to kill is only taken when there is nothing else.
         */
        private LivingEntity another() {
            double range = ctx.stats().range(), nearest = NEXT_TARGET * NEXT_TARGET;
            LivingEntity best = null;
            boolean bestTaken = true;
            for (LivingEntity e : worlds.nearby(at, NEXT_TARGET)) {
                double d = TargetPolicy.distanceSquared(at, e);
                boolean taken = onTheWay(ctx.turret(), e) >= Teamwork.health(e);
                if ((taken == bestTaken ? d <= nearest : bestTaken && d <= NEXT_TARGET * NEXT_TARGET) && TargetPolicy.distanceSquared(ctx.muzzle(), e) <= range * range && follows(e)
                        && worlds.clear(at, Aim.point(e))) {
                    best = e;
                    bestTaken = taken;
                    nearest = d;
                }
            }
            return best;
        }

        private boolean burst(boolean hurts) {
            if (!impact.land()) {
                return true;
            }
            double radius = Math.max(0.5, ctx.stats().extra("splash-radius", 2.5));
            visuals.blast(MISSILE_SOUNDS, at, radius, m.blast());
            if (hurts) {
                double damage = ctx.stats().extra("missile-damage", 12);
                for (LivingEntity e : worlds.nearby(at, radius)) {
                    if (!e.isDead() && e.isValid() && TargetPolicy.distanceSquared(at, e) <= radius * radius
                            && impact.first(e.getUniqueId())
                            && selector.allowed(ctx.turret(), ctx.type(), ctx.stats(), e, at, ctx.muzzle())) {
                        ctx.strike(e, damage, at);
                    }
                }
                if (rules(ctx.type()).intercept().shootsDrones()) {
                    for (AirThreat a : threats.all(clock.getAsLong())) {
                        if (a instanceof AirDrone d && mayShoot(ctx, d) && Worlds.same(at, d.at())
                                && d.at().distanceSquared(at) <= radius * radius) {
                            d.hit(ctx.turret(), damage);
                        }
                    }
                }
            }
            return true;
        }

        void end() {
            flying.remove(this);
            if (shown != null) {
                shown.remove();
                shown = null;
            }
        }

        public Kind kind() { return Kind.MISSILE; }
        public Object key() { return this; }
        public UUID owner() { return ctx.turret().owner(); }
        public Location at() { return at.clone(); }
        public boolean comesNear(Location place, double radius) {
            Location to = drone != null ? drone.at() : target != null ? target.getLocation() : null;
            return to != null && Worlds.same(place, to) && to.distanceSquared(place) <= radius * radius
                    || AirThreat.passes(at, heading.clone().multiply(m.speed()), 0, 1, place, radius);
        }
        public void shotDown() { end(); }
    }

    // ------------------------------------------------------------------ rockets, shells, TNT, drones

    @Override
    public AirThreat threat(Turret turret, TurretType type, LevelStats stats, Location muzzle, long now) {
        InterceptRules r = rules(type).intercept();
        if (!r.enabled()) {
            return null;
        }
        // what threatens the turret comes first
        List<AirThreat> all = threats.all(now);
        if (all.isEmpty()) {
            return null;
        }
        double watch = gunRange(stats) * WATCH, nearest = watch * watch;
        TurretShooter shooter = new TurretShooter(turret, type, stats);
        AirThreat best = null;
        for (AirThreat a : all) {
            if (!r.hits().containsKey(a.kind())) {
                continue;
            }
            Location at = a.at();
            if (!Worlds.same(at, muzzle)) {
                continue;
            }
            double d = at.distanceSquared(muzzle);
            if (d < nearest && (a.owner() == null || !friends.isFriend(shooter, a.owner(), Friends.Who.DEFAULT))
                    && a.comesNear(muzzle, r.radius()) && worlds.clear(muzzle, at)) {
                best = a;
                nearest = d;
            }
        }
        return best != null || !r.shootsDrones() ? best : drone(turret, type, stats, shooter, muzzle, all);
    }

    /** The nearest drone it may shoot and sees, as far as the missiles reach; without one to launch, as far as the gun does. */
    private AirDrone drone(Turret turret, TurretType type, LevelStats stats, TurretShooter shooter, Location muzzle,
                           List<AirThreat> all) {
        Rack r = racks.get(turret.id());
        MissileRules m = rules(type).missile();
        // while the tubes are loaded again it has time for something else
        boolean missiles = (r == null || r.loaded != 0 && !r.filling && r.nextLaunch - clock.getAsLong() <= m.intervalTicks())
                && affordable.applyAsLong(turret, type) >= m.rounds();
        double reach = missiles ? stats.range() : gunRange(stats), nearest = reach * reach;
        AirDrone best = null;
        for (AirThreat a : all) {
            if (a instanceof AirDrone drone && Worlds.same(drone.at(), muzzle)) {
                double d = drone.at().distanceSquared(muzzle);
                if (d <= nearest && mayShoot(turret, shooter, drone) && worlds.clear(muzzle, drone.at())) {
                    best = drone;
                    nearest = d;
                }
            }
        }
        return best;
    }

    private boolean mayShoot(FireContext ctx, AirDrone drone) {
        return mayShoot(ctx.turret(), new TurretShooter(ctx.turret(), ctx.type(), ctx.stats()), drone);
    }

    private boolean mayShoot(Turret turret, TurretShooter shooter, AirDrone drone) {
        return !friends.isFriend(shooter, drone.owner(), Friends.Who.DEFAULT) && drone.open(turret);
    }

    private static boolean gunReaches(LevelStats stats, Location muzzle, AirThreat threat) {
        double reach = gunRange(stats);
        return threat.at().distanceSquared(muzzle) <= reach * reach;
    }

    @Override
    public int interceptCost(Turret turret, TurretType type, LevelStats stats, Location muzzle, AirThreat threat) {
        if (gunReaches(stats, muzzle, threat)) {
            return 1;
        }
        if (!(threat instanceof AirDrone)) {
            return 0;
        }
        long now = clock.getAsLong();
        MissileRules m = rules(type).missile();
        Rack r = racks.computeIfAbsent(turret.id(), id -> new Rack());
        r.engagedAt = now;
        r.reloadTicks = reloadTicks(stats);
        return ready(turret, r, m, now, f -> f.drone != null && f.drone.key().equals(threat.key())) ? m.rounds() : 0;
    }

    @Override
    public int interceptTicks(TurretType type) {
        return rules(type).intercept().cooldownTicks();
    }

    /** Tells how long the gun has been firing; a pause of more than {@link #PAUSE} ticks starts it over. */
    private void firing(Rack r, FireContext ctx) {
        long now = clock.getAsLong();
        if (now - r.lastShot > PAUSE) {
            r.firingSince = now;
        }
        r.lastShot = now;
        Location at = ctx.barrelEnd();
        r.stopped = () -> ctx.effects().stopped(ctx.type(), at);
        ctx.firingFor((int) Math.min(now - r.firingSince, Integer.MAX_VALUE));
    }

    @Override
    public void intercept(FireContext ctx, AirThreat threat) {
        if (threat instanceof AirDrone far && !gunReaches(ctx.stats(), ctx.muzzle(), far)) {
            launch(racks.computeIfAbsent(ctx.turret().id(), id -> new Rack()), ctx, null, far);
            return;
        }
        boolean hit = ctx.stats().accuracy() >= 1 || ctx.random().nextDouble() < ctx.stats().accuracy();
        Location at = threat.at();
        firing(racks.computeIfAbsent(ctx.turret().id(), id -> new Rack()), ctx);
        ctx.shootEffect();
        ctx.effects().beam(ctx.type(), ctx.barrelEnd(), at, hit);
        ctx.fired();
        if (!hit) {
            return;
        }
        if (threat instanceof AirDrone drone) {
            drone.hit(ctx.turret(), ctx.stats().rollDamage(ctx.random()));
        } else if (threats.hit(threat, rules(ctx.type()).intercept().hits().getOrDefault(threat.kind(), 1))) {
            visuals.blast(at, 1, threat.kind() == AirThreat.Kind.EMP ? FIZZLED : SHOT_DOWN);
        }
    }

    /** Somebody's drone: bullets and missiles wear down its own health instead of being counted. */
    public interface AirDrone extends AirThreat {

        void hit(Turret by, double damage);

        /** True while it is out and this turret may hurt it where it is. */
        default boolean open(Turret by) { return true; }

        @Override
        default Kind kind() { return Kind.DRONE; }

        @Override
        default boolean comesNear(Location place, double radius) { return true; }

        @Override
        default void shotDown() {
        }
    }
}
