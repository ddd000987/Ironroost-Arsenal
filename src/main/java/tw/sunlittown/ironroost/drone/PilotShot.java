package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;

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
        return core.platform().guns().bulletWorld().trace(muzzle.getWorld(), muzzle.toVector(), along, reach, width, pilot.player());
    }

    @Override
    public Location floor(Location from) {
        Location floor = loaded(from) ? core.platform().droneBodies().floor(from) : null;
        return floor == null ? from : floor;
    }

    @Override
    public void beam(Location to) {
        core.platform().effects().beam(type.effects(), type.file(), front(), to, true);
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
            return me.hasPermission(DronesCore.PERM_TARGET_PLAYERS) && foe(me, left, e, at);
        }
        return !(e instanceof Player && !me.hasPermission(DronesCore.PERM_TARGET_PLAYERS)) && super.mayHit(e, at, mode, aimedAt);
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
        if (body == null) {
            return super.strike(target, damage * power, from);
        }
        Player me = owner();
        return current() && me != null && core.hits().bodyHit(body, me, damage * power) ? DamageResult.dealt(damage * power) : DamageResult.NONE;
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
        core.turrets().shotAt(block(in.toLocation(muzzle.getWorld())), me, damage * power);
    }

    @Override
    public void blastTurrets(Location at, double radius, DoubleSupplier damage) {
        Player me = owner();
        if (me == null || !current()) {
            return;
        }
        for (Turret t : core.turrets().turrets().near(block(at), radius + 1)) {
            Location middle = new Location(at.getWorld(), t.pos().x() + 0.5, t.pos().y() + 0.5, t.pos().z() + 0.5);
            if (middle.distanceSquared(at) <= radius * radius) {
                core.turrets().shotAt(t.pos(), me, damage.getAsDouble() * power);
            }
        }
    }

    private static BlockPos block(Location at) {
        return new BlockPos(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }
}
