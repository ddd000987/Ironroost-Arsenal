package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.UnitDamage;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.TowerWorld;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.combat.HealBeams;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Tracer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.DoubleSupplier;

/**
 * One action of a drone that its owner flies by hand: it goes where they look. What they hit was their own choice, so the
 * drone's target switches don't count; who may be hurt at all (PvP, protection plugins, friends) does, as for a target they
 * lock it onto. As a gun in their hands would, it also hurts turrets, other players' drones, and the body another pilot
 * left behind. Main thread only.
 */
final class PilotShot extends ShotContext {

    /** How far in front of the pilot's eyes and below their crosshair they see the gun (blocks). */
    private static final double GUN_AHEAD = 0.6, GUN_DOWN = 0.18;

    private final Vector way;
    private final double power;

    /** {@code eyes}: where the pilot looks from, and which way. */
    PilotShot(DronesCore core, PlayerDrones pilot, ActiveDrone drone, DroneType type, ResolvedStats stats, Location eyes,
              List<LivingEntity> targets, DroneSpend spend) {
        super(core, pilot, drone, type, stats, eyes, targets, spend);
        this.way = eyes.getDirection();
        double factor = type.def().settings().getDouble("pilot.damage", 1);
        this.power = factor >= 0 ? Math.min(factor, 100) : 1; // NaN too
    }

    @Override
    public Vector way() {
        return way.clone();
    }

    @Override
    public BulletHit ahead(Vector along, double reach, double width) {
        return new TowerWorld(core.platform().guns().bulletWorld(), core.turrets())
                .trace(muzzle.getWorld(), muzzle.toVector(), along, reach, width, pilot.player());
    }

    @Override
    public Location floor(Location from) {
        Location floor = loaded(from) ? core.platform().droneBodies().floor(from) : null;
        return floor == null ? from : floor;
    }

    /** Where the pilot sees their gun: their view is a little behind the drone, so {@link #front} drifts off while it flies. */
    private Location gun() {
        Vector up = way.getCrossProduct(new Vector(0, 1, 0)); // to the right
        up = up.lengthSquared() < 1e-6 ? new Vector() : up.normalize().crossProduct(way);
        return muzzle.clone().add(way.clone().multiply(GUN_AHEAD)).subtract(up.multiply(GUN_DOWN));
    }

    @Override
    void flash(Location front, double size) {
        visuals().flash(unitId(), front, size, pilot.player());
        core.pilots().flash(owner(), unitId(), gun(), size);
    }

    @Override
    public void beam(Location to) {
        int color = Tracer.color(type.effects().particle());
        Player me = owner();
        World world = muzzle.getWorld();
        if (color < 0 || me == null || world == null) {
            core.platform().effects().beam(type.effects(), type.file(), front(), to, true);
            return;
        }
        Vector line = to.toVector().subtract(muzzle.toVector());
        double length = line.length();
        if (length < 1e-6) {
            return;
        }
        List<Player> others = Tracer.near(world.getPlayers(), muzzle, line.multiply(1 / length), length);
        others.removeIf(p -> p.getUniqueId().equals(me.getUniqueId()));
        Tracer.fly(visuals(), others, world, front().toVector(), to.toVector(), color, Tracer.DOTS);
        Tracer.fly(visuals(), List.of(me), world, gun().toVector(), to.toVector(), color, Tracer.DOTS);
    }

    @Override
    public UUID pilot() {
        return pilot.player();
    }

    @Override
    public void healBeam(Location to) {
        Player me = owner();
        String particle = type.effects().particle();
        if (me != null && !(HealBeams.modelled(particle) && core.pilots().healBeam(me, muzzle, to.distance(muzzle)))) {
            HealBeams.dots(visuals(), List.of(me), gun(), to, particle, core.clock().now());
        }
    }

    @Override
    public LivingEntity patient(LivingEntity e, boolean foes) {
        if (e.isDead() || !e.isValid() || e instanceof ArmorStand || drone(e) || core.pilots().flies(e)) {
            return null;
        }
        UUID left = core.platform().droneSeats().standsFor(e);
        LivingEntity who = left == null ? e : core.platform().player(left);
        if (foes || who == null || pilot.player().equals(left)) {
            return who;
        }
        boolean monster = who instanceof Enemy || Categorizer.of(who, type.targeting()) == TargetCategory.MONSTERS;
        return monster || core.guard().fights(pilot.player(), who) ? null : who;
    }

    // ------------------------------------------------------------------ whom it may hurt

    @Override
    DroneShooter shooter(LivingEntity target) {
        return new DroneShooter(drone.drone(), type, pilot, stats.range(), target); // whoever it is, they pointed at them
    }

    @Override
    public boolean mayHit(LivingEntity e, Location at, SiegeAttack.Splash mode, LivingEntity aimedAt) {
        Player me = owner();
        if (me == null || e == null || e.isDead() || !e.isValid() || !Worlds.same(e.getLocation(), at)
                || mode == SiegeAttack.Splash.TARGET_ONLY && e != aimedAt) {
            return false;
        }
        DroneBodies.Tag body = core.platform().droneBodies().tagOf(e);
        if (body != null) {
            ActiveDrone other = core.active(body.unitId());
            return other != null && other.generation() == body.generation() && !other.dying() && foe(me, body.owner(), e, at);
        }
        UUID left = core.platform().droneSeats().standsFor(e);
        if (left != null) {
            return me.hasPermission(DronesCore.PERM_TARGET_PLAYERS) && !spared(core.platform().player(left)) && foe(me, left, e, at);
        }
        return !(e instanceof Player && !me.hasPermission(DronesCore.PERM_TARGET_PLAYERS)) && super.mayHit(e, at, mode, aimedAt);
    }

    /** True for a pilot no drone may shoot, so the figure they left behind isn't shot either. */
    private boolean spared(Player p) {
        var rules = type.targeting();
        return p != null && (rules.bypassPermission() && p.hasPermission(tw.sunlittown.ironroost.target.BuiltinFilters.BYPASS_PERMISSION)
                || rules.ignoreCreative() && p.getGameMode() == org.bukkit.GameMode.CREATIVE);
    }

    /** True if the pilot may hurt what is this player's. */
    private boolean foe(Player me, UUID other, LivingEntity e, Location at) {
        return other != null && !other.equals(me.getUniqueId())
                && !core.turrets().friends().isFriend(shooter(), other, Friends.Who.DEFAULT)
                && core.turrets().protection().pvpRefusal(me.getUniqueId(), muzzle, at, e.getLocation()) == null;
    }

    @Override
    public DamageResult strike(LivingEntity target, double damage, Location from) {
        DroneBodies.Tag body = core.platform().droneBodies().tagOf(target);
        return body == null ? super.strike(target, damage * power, from) : strikeDrone(target, body, damage * power, false);
    }

    @Override
    public DamageResult shoot(LivingEntity target, double damage, Location from) {
        DroneBodies.Tag body = core.platform().droneBodies().tagOf(target);
        if (body == null) {
            return strike(target, damage, from);
        }
        return strikeDrone(target, body, damage * power * core.settings().bulletDamage(), true);
    }

    /** A hit on somebody's drone: a bullet or direct hit ({@code shot}), else a blow or blast. */
    private DamageResult strikeDrone(LivingEntity target, DroneBodies.Tag body, double damage, boolean shot) {
        Player me = owner();
        if (!current() || me == null
                || !(shot ? core.hits().shotWouldCount(body, me) : core.hits().bodyHitWouldCount(body, me))) {
            return DamageResult.NONE;
        }
        double dealt = UnitDamage.ask(core.platform(), () -> core.view(pilot, drone.drone()), target, damage);
        if (Double.isNaN(dealt)) {
            return DamageResult.CANCELLED;
        }
        boolean counted = shot ? core.hits().shot(body, me, dealt) : core.hits().bodyHit(body, me, dealt);
        return counted ? DamageResult.dealt(dealt) : DamageResult.NONE;
    }

    /** Other players' drones, too, but not the body its pilot left. */
    @Override
    public Collection<LivingEntity> nearby(Location at, double radius) {
        List<LivingEntity> out = new ArrayList<>(super.nearby(at, radius));
        out.removeIf(e -> pilot.player().equals(core.platform().droneSeats().standsFor(e)));
        for (PlayerDrones s : core.withDroneOut()) { // a search for creatures leaves drones out
            ActiveDrone other = s.active();
            if (s != pilot && other != null && other.body().valid() && Worlds.same(other.body().location(), at)
                    && other.body().location().distanceSquared(at) <= (radius + 1) * (radius + 1)) {
                LivingEntity body = core.platform().living(other.body().entityId());
                if (body != null) {
                    out.add(body);
                }
            }
        }
        return out;
    }

    @Override
    public boolean drone(LivingEntity e) {
        return core.platform().droneBodies().tagOf(e) != null;
    }

    @Override
    public void strikeBlock(BulletHit hit, Vector along, double damage) {
        Player me = owner();
        if (me == null || !current()) {
            return;
        }
        Vector in = hit.point().clone().add(hit.face() == null ? along.clone().multiply(0.01) : hit.face().clone().multiply(-0.01));
        core.turrets().shotAt(hit.turret() != null ? hit.turret() : block(in.toLocation(muzzle.getWorld())), me, damage * power);
    }

    @Override
    public void blastTurrets(Location at, double radius, DoubleSupplier damage) {
        Player me = owner();
        if (me == null || !current()) {
            return;
        }
        for (Turret t : core.turrets().turrets().near(block(at), radius + 2)) {
            // (breaking one in a chunk that isn't loaded would load it)
            if (core.turrets().towers().distance(t, at) <= radius && core.platform().worlds().isLoaded(t.pos())) {
                core.turrets().blownAt(t.pos(), me, damage.getAsDouble() * power);
            }
        }
    }

    private static BlockPos block(Location at) {
        return new BlockPos(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }
}
