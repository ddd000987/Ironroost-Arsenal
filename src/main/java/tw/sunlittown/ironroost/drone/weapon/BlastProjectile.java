package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.Impact;

import java.util.UUID;

/**
 * What the mortar's shell and the missile share: a point that flies and explodes once ({@link Hits#blast}). Each
 * kind works out where a tick takes it and hands that to {@link #fly}, which goes there or ends the flight:
 * quietly at an unloaded chunk; with an explosion in front of a wall, close to a creature, and after
 * {@code max-flight-ticks}.
 */
abstract class BlastProjectile implements DroneShot.Projectile {

    /** Halvings of the last step when a wall is in it, to find the point just in front of the wall. */
    private static final int WALL_STEPS = 5;

    protected final DroneShot shot;
    protected final LivingEntity target;
    /** Where it is now. */
    protected Location at;
    private final String behavior;
    private final boolean hurts;
    private final UUID owner;
    private final double triggerDistance;
    private final int maxTicks;
    private final String trail;
    private final Impact impact = new Impact(0);
    private int age;

    protected BlastProjectile(DroneShot shot, String behavior, LivingEntity target, boolean hurts) {
        this.shot = shot;
        this.behavior = behavior;
        this.target = target;
        this.hurts = hurts;
        this.at = shot.muzzle();
        Player p = shot.owner();
        this.owner = p == null ? null : p.getUniqueId();
        this.triggerDistance = setting(shot, behavior, "trigger-distance", 0.8, 0, 8);
        this.maxTicks = (int) setting(shot, behavior, "max-flight-ticks", 120, 1, 1200);
        String particle = shot.section(behavior).getString("trail-particle", "SMOKE");
        this.trail = particle == null || particle.isBlank() || particle.trim().equalsIgnoreCase("NONE") ? null : particle.trim();
    }

    /** A number of the weapon ({@link DroneShot#number}), kept within what makes sense; {@code fallback} if it isn't a number. */
    static double setting(DroneShot shot, String behavior, String key, double fallback, double min, double max) {
        double v = shot.number(behavior, key, fallback);
        return Double.isNaN(v) ? fallback : Math.max(min, Math.min(max, v));
    }

    @Override
    public Location location() {
        return at.clone();
    }

    /**
     * Flies straight to {@code to}, where this tick takes it, or as far as it gets. {@code arrives}: that is the end of
     * its way, so it explodes there. Returns true when it is over.
     */
    protected final boolean fly(Location to, boolean arrives) {
        if (!loadedUpTo(to)) {
            return true; // before any other look at the world there
        }
        if (!shot.clear(at, to)) {
            return explode(inFrontOfWall(to));
        }
        Location met = closestCreature(to);
        if (met != null) {
            return explode(met);
        }
        at = to;
        age++;
        if (arrives || age >= maxTicks) {
            return explode(at);
        }
        if (trail != null) {
            shot.visuals().particle(shot.seenAt(at, age), trail, 1, 0.02);
        }
        return false;
    }

    /** Explodes at a point, once. Always true: it is over. */
    protected final boolean explode(Location where) {
        at = where;
        if (impact.land() && shot.current()) {
            Hits.blast(shot, behavior, where.clone(), target, impact, hurts);
        }
        return true;
    }

    /** True if every chunk the way to {@code to} may touch is loaded (a step over a corner can touch a third one). */
    private boolean loadedUpTo(Location to) {
        if (!shot.loaded(to)) {
            return false;
        }
        boolean corner = at.getBlockX() >> 4 != to.getBlockX() >> 4 && at.getBlockZ() >> 4 != to.getBlockZ() >> 4;
        return !corner || shot.loaded(new Location(to.getWorld(), to.getX(), to.getY(), at.getZ()))
                && shot.loaded(new Location(to.getWorld(), at.getX(), to.getY(), to.getZ()));
    }

    /** The last point on the way to {@code to} that is still clear. */
    private Location inFrontOfWall(Location to) {
        Vector way = to.toVector().subtract(at.toVector());
        double clear = 0, blocked = 1;
        for (int i = 0; i < WALL_STEPS; i++) {
            double middle = (clear + blocked) / 2;
            if (shot.clear(at, along(way, middle))) {
                clear = middle;
            } else {
                blocked = middle;
            }
        }
        return along(way, clear);
    }

    private Location along(Vector way, double share) {
        return new Location(at.getWorld(), at.getX() + way.getX() * share, at.getY() + way.getY() * share,
                at.getZ() + way.getZ() * share);
    }

    /**
     * The point on the way to {@code to} where it first passes within {@code trigger-distance} of a creature that sets
     * it off, or null. The owner, armour stands, spectators and drones never do.
     */
    private Location closestCreature(Location to) {
        Vector way = to.toVector().subtract(at.toVector());
        double length2 = way.lengthSquared();
        double first = Double.POSITIVE_INFINITY;
        for (LivingEntity e : shot.nearby(along(way, 0.5), triggerDistance + Math.sqrt(length2) / 2)) {
            if (e instanceof ArmorStand || e.getUniqueId().equals(owner)
                    || e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            Location feet = e.getLocation();
            double height = e.getHeight();
            double x = feet.getX() - at.getX(), y = feet.getY() - at.getY(), z = feet.getZ() - at.getZ();
            // how far along the way it is nearest to the middle of the creature
            double share = length2 < 1e-12 ? 0
                    : Math.max(0, Math.min(1, (x * way.getX() + (y + height / 2) * way.getY() + z * way.getZ()) / length2));
            if (share >= first) {
                continue;
            }
            double dy = y - way.getY() * share;
            double above = Math.max(0, Math.max(dy, -dy - height));
            double beside = Math.max(0, Math.hypot(x - way.getX() * share, z - way.getZ() * share) - e.getWidth() / 2);
            if (above * above + beside * beside <= triggerDistance * triggerDistance) {
                first = share;
            }
        }
        return first <= 1 ? along(way, first) : null;
    }
}
