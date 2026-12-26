package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.UnitDamage;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.platform.Damager;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.platform.Casing;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The drone loop's side of a {@link DroneShot}: one action of one drone. Damage and healing check first that the
 * drone which started the action is still the one out (same unit, same generation), so a projectile from a drone
 * that was put away, destroyed or moved to a new body lands without effect. Main thread only.
 */
class ShotContext implements DroneShot {

    /** Steps a projectile takes from where it is seen to start to its real path. */
    private static final int SEEN_JOIN_STEPS = 5;

    final DronesCore core;
    final PlayerDrones pilot;
    final ActiveDrone drone;
    final DroneType type;
    final ResolvedStats stats;
    final Location muzzle;
    private final List<LivingEntity> targets;
    private final DroneSpend spend;
    private final long generation;
    private final DroneDamage.Source source;
    private Vector seenOffset;

    ShotContext(DronesCore core, PlayerDrones pilot, ActiveDrone drone, DroneType type, ResolvedStats stats, Location muzzle,
                List<LivingEntity> targets, DroneSpend spend) {
        this.core = core;
        this.pilot = pilot;
        this.drone = drone;
        this.type = type;
        this.stats = stats;
        this.muzzle = muzzle.clone();
        this.targets = targets;
        this.spend = spend;
        this.generation = drone.generation();
        Drone d = drone.drone();
        this.source = new DroneDamage.Source(d.id(), d.owner(), d.typeId());
    }

    DroneShooter shooter() {
        return shooter(drone.chosen());
    }

    /** The drone as the rules see it when it asks about this one. */
    DroneShooter shooter(LivingEntity target) {
        return new DroneShooter(drone.drone(), type, pilot, stats.range(), drone.chosen());
    }

    public UUID unitId() { return drone.drone().id(); }
    public String weaponId() { return stats.weaponId(); }
    public Player owner() { return core.platform().player(pilot.player()); }
    public String typeId() { return type.id(); }

    @Override
    public int level() { return drone.drone().level(); }
    public StatValues values() { return stats.values(); }
    public Location muzzle() { return muzzle.clone(); }

    /** Where the shot is seen to start: the front of the drone's body, or the muzzle once it has none. */
    private Location seenMuzzle() {
        DroneBodies.Body body = drone.body();
        Location front = body == null || !body.valid() ? null : body.front();
        return front == null || !Worlds.same(front, muzzle) ? muzzle : front;
    }

    @Override
    public Location seenAt(Location at, int step) {
        if (seenOffset == null) {
            seenOffset = seenMuzzle().toVector().subtract(muzzle.toVector());
        }
        double left = 1 - (double) step / SEEN_JOIN_STEPS;
        return left <= 0 ? at : at.clone().add(seenOffset.clone().multiply(left));
    }

    public Location front() { return seenMuzzle(); }

    public List<LivingEntity> held() {
        var rt = core.runtimes().find(drone.drone().id());
        return rt == null ? List.of() : List.copyOf(rt.lock().targets());
    }

    public List<LivingEntity> targets() { return targets; }
    public RandomGenerator random() { return core.random(); }

    @Override
    public LivingEntity chosen() { return drone.chosen(); }

    public java.util.Map<String, String> choices() {
        return drone.drone().settings();
    }

    public ConfigurationSection section(String name) {
        ConfigurationSection s = type.def().settings().getConfigurationSection(name);
        return s == null ? new MemoryConfiguration() : s;
    }

    public double number(String behavior, String key, double fallback) {
        Double v = stats.values().extra().get(key);
        if (v != null) {
            return v;
        }
        ConfigurationSection s = type.def().settings().getConfigurationSection(behavior);
        return s != null && s.isSet(key) ? s.getDouble(key, fallback) : fallback;
    }

    public void fired() {
        if (spend != null) {
            spend.act();
        }
    }

    public boolean current() {
        return core.runtimes().current(drone.drone().id(), generation) && pilot.active() == drone && !drone.dying();
    }

    public DamageResult strike(LivingEntity target, double damage, Location from) {
        if (Double.isNaN(damage)) {
            return DamageResult.CANCELLED;
        }
        if (damage <= 0) {
            return DamageResult.NONE;
        }
        if (!current()) {
            return DamageResult.CANCELLED;
        }
        Player now = owner();
        if (now == null) {
            return DamageResult.CANCELLED;
        }
        double scaled = damage * core.damageScale(type.id()).of(target, core.platform().droneSeats());
        if (scaled <= 0) {
            return DamageResult.NONE;
        }
        double asked = UnitDamage.ask(core.platform(), () -> core.view(pilot, drone.drone()), target, scaled);
        if (Double.isNaN(asked)) {
            return DamageResult.CANCELLED;
        }
        Damager damager = core.platform().damager();
        java.util.function.Supplier<DamageResult> hit = () -> damager.damageBy(target, asked, now, from, type.damageType());
        boolean always = type.def().settings().getBoolean(Damager.IGNORE_HURT_COOLDOWN, false);
        DamageResult r = DroneDamage.run(source, () -> always ? damager.ignoringHurtCooldown(target, hit) : hit.get());
        if (r == null) {
            return DamageResult.UNKNOWN;
        }
        if (r.landed()) {
            core.hit(pilot, drone, target, r);
        }
        return r;
    }

    public double heal(LivingEntity target, double amount) {
        if (amount <= 0 || !current() || target.isDead() || !target.isValid()) {
            return 0;
        }
        return core.platform().damager().heal(target, amount);
    }

    public boolean mayHit(LivingEntity e, Location at, SiegeAttack.Splash mode, LivingEntity aimedAt) {
        if (e == null || e.isDead() || !e.isValid() || !Worlds.same(e.getLocation(), at)) {
            return false;
        }
        if (core.ticker().playersForbidden(pilot, e)) {
            return false;
        }
        TargetPolicy policy = core.turrets().selector().policy();
        DroneShooter shooter = shooter(e);
        var ctx = TargetPolicy.context(shooter, e, at, muzzle, Purpose.DAMAGE, Phase.IMPACT);
        return switch (mode) {
            case TARGET_ONLY -> e == aimedAt && policy.evaluate(ctx).allowed();
            case VALID_TARGETS -> (e == aimedAt || !core.guard().holdsBack(drone.drone(), pilot.player(), e))
                    && policy.evaluate(ctx).allowed();
            case EVERYONE_EXCEPT_FRIENDS -> Categorizer.of(e, type.targeting()) != null
                    && !core.turrets().friends().isFriend(shooter, e, Friends.Who.DEFAULT)
                    && policy.evaluate(ctx, TargetPolicy.Scope.SAFETY_ONLY).allowed();
        };
    }

    public boolean stillTarget(LivingEntity e, Location at) {
        return mayHit(e, at, SiegeAttack.Splash.VALID_TARGETS, e);
    }

    /** True if {@code e} is one of the owner's friends by these rules (healing). */
    public boolean friend(LivingEntity e, Friends.Who who) {
        return core.turrets().friends().isFriend(shooter(), e, who);
    }

    /** True if the drone sees {@code e} (no wall in between). */
    public boolean sees(LivingEntity e) {
        return core.platform().worlds().clearLine(muzzle, e);
    }

    public Collection<LivingEntity> nearby(Location at, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : core.platform().worlds().nearby(at, radius)) {
            if (!e.isDead() && e.isValid() && core.platform().droneBodies().tagOf(e) == null) {
                out.add(e);
            }
        }
        return out;
    }

    public boolean clear(Location from, Location to) {
        return Worlds.same(from, to) && core.platform().droneBodies().clearPath(from, to);
    }

    public boolean loaded(Location at) {
        return at.getWorld() != null && core.platform().worlds().isLoaded(new tw.sunlittown.turrets.model.BlockPos(
                at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ()));
    }

    public boolean launch(Projectile projectile) {
        return current() && core.projectiles().launch(drone.drone().id(), generation, projectile);
    }

    /** Where the drone's gun throws out empty cases, or null for one that has none. */
    private Location breech() {
        DroneBodies.Body body = drone.body();
        return body == null || !body.valid() ? null : body.breech();
    }

    /** The fire at the muzzle. */
    void flash(Location front, double size) {
        visuals().flash(unitId(), front, size);
    }

    public void shootEffect() {
        Location front = seenMuzzle();
        core.platform().effects().shoot(type.effects(), type.file(), front);
        flash(front, type.effects().flash());
        visuals().light(unitId(), front, type.effects().light(), stats.cooldownTicks());
        visuals().puff(front, type.effects().smoke());
        if (drone.body() != null) {
            drone.body().fired();
        }
        Location breech = breech();
        if (breech != null) {
            visuals().casing(unitId(), Casing.DRONE_RIFLE, breech);
        }
    }

    public void struckEffect(LivingEntity target) {
        core.platform().effects().struck(type.effects(), type.file(), target);
    }

    public void humEffect(int piece) {
        core.platform().effects().hum(type.effects(), type.file(), seenMuzzle(), piece);
    }

    public void stoppedEffect() {
        core.platform().effects().stopped(type.effects(), type.file(), seenMuzzle());
    }

    public void beam(LivingEntity target, boolean hit) {
        core.platform().effects().beam(type.effects(), type.file(), seenMuzzle(), target, hit);
    }

    public String particle() { return type.effects().particle(); }
    public String damageType() { return type.damageType(); }
    public Visuals visuals() { return core.platform().visuals(); }
    public EntityActions actions() { return core.platform().actions(); }
}
