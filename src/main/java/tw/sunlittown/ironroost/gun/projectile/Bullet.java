package tw.sunlittown.ironroost.gun.projectile;

import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.UUID;

/**
 * One bullet in flight (WeaponMechanics' {@code AProjectile#tick}, MIT, see NOTICE). Each tick, before it moves, its
 * vertical speed drops by the gravity and its speed is multiplied by the drag (WeaponMechanics updates the motion
 * first, its issue #339); then the path of this tick is traced and the bullet stops at the first thing on it.
 *
 * @param <S> what the shot that fired it knows (who, which gun), handed back with each hit
 */
public final class Bullet<S> {

    private final long id;
    private final World world;
    private final UUID shooter;
    private final ProjectileSpec spec;
    private final S shot;
    private final Vector origin;
    private Vector position;
    private Vector motion;
    private double travelled;
    private int ticks;
    /** Entities this bullet went through (piercing). */
    private final java.util.Set<UUID> passed = new java.util.HashSet<>();
    private int pierced;
    private int ricochets;
    private double damageScale = 1;

    /**
     * @param direction a unit vector; the bullet starts at {@code spec.speedPerTick()} along it
     */
    public Bullet(long id, World world, UUID shooter, Vector start, Vector direction, ProjectileSpec spec, S shot) {
        this.id = id;
        this.world = world;
        this.shooter = shooter;
        this.spec = spec;
        this.shot = shot;
        this.origin = start.clone();
        this.position = start.clone();
        this.motion = direction.clone().normalize().multiply(spec.speedPerTick());
    }

    public long id() { return id; }
    public World world() { return world; }
    public UUID shooter() { return shooter; }
    public ProjectileSpec spec() { return spec; }
    public S shot() { return shot; }
    public Vector origin() { return origin.clone(); }
    public Vector position() { return position.clone(); }
    public Vector motion() { return motion.clone(); }
    /** Blocks flown so far. */
    public double travelled() { return travelled; }
    public int ticks() { return ticks; }
    /** Share of the damage left after the entities it went through. */
    public double damageScale() { return damageScale; }
    public int ricochets() { return ricochets; }

    /** An entity the bullet went through on its way, with the blocks flown and the damage share at that point. */
    public record Passed(BulletHit hit, double distance, double damageScale) {
    }

    /**
     * What one tick of flight came to: {@code passed} are the entities it went through this tick (each hurt as a hit);
     * {@code hit} is what stopped it, or null.
     */
    public record Step(Vector from, Vector to, BulletHit hit, boolean over, java.util.List<Passed> passed) {
        public Step(Vector from, Vector to, BulletHit hit, boolean over) {
            this(from, to, hit, over, java.util.List.of());
        }
    }

    /**
     * One tick: gravity and drag change the motion, the path of the tick is traced, and the bullet moves to the end of
     * it or to what it hit. {@link Step#over} is true when the bullet is done (it hit something, flew its range or its
     * time, came to a chunk that isn't loaded, or stopped with no gravity to bring it down).
     */
    public Step tick(BulletWorld trace) {
        Vector from = position.clone();
        double g = spec.gravityPerTick();
        if (g != 0) {
            motion.setY(motion.getY() - g);
        }
        motion.multiply(spec.drag());
        double length = motion.length();
        ticks++;
        if (length < 1e-6) {
            return new Step(from, from, null, g == 0 || ticks >= spec.maxTicks());
        }
        double left = Math.min(length, Math.max(0, spec.range() - travelled));
        java.util.List<Passed> through = new java.util.ArrayList<>();
        // a piercing bullet goes on through the entities it may pass, a ricochet turns it off a block, within this
        // tick's length; every other hit ends it
        for (int guard = 0; left > 0 && guard < 64; guard++) {
            Vector dir = motion.clone().normalize();
            BulletHit hit = trace.trace(world, position, dir, left, spec.size(), shooter, passed);
            if (hit == null) {
                double reach = trace.reach(world, position, dir, left);
                travelled += reach;
                position.add(dir.multiply(reach));
                if (reach < left) {
                    return new Step(from, position.clone(), null, true, java.util.List.copyOf(through));
                }
                break;
            }
            double along = Math.max(0, Math.min(left, hit.along()));
            travelled += along;
            left -= along;
            position = position.clone().add(dir.clone().multiply(along));
            if (hit.isEntity() && pierced < spec.pierce()) {
                through.add(new Passed(hit, travelled, damageScale));
                passed.add(hit.entity().getUniqueId());
                pierced++;
                damageScale *= spec.pierceDamage();
                continue;
            }
            if (!hit.isEntity() && hit.face() != null && ricochets < spec.ricochet()) {
                ricochets++;
                Vector face = hit.face();
                motion = reflect(motion, face).multiply(spec.ricochetSpeed());
                left *= spec.ricochetSpeed();
                position.add(face.clone().multiply(0.01)); // off the face, so the next trace doesn't start inside it
                continue;
            }
            return new Step(from, position.clone(), hit, true, java.util.List.copyOf(through));
        }
        boolean over = travelled >= spec.range() - 1e-9 || ticks >= spec.maxTicks();
        return new Step(from, position.clone(), null, over, java.util.List.copyOf(through));
    }

    /** {@code v} mirrored off a face with this outward normal (one axis). */
    public static Vector reflect(Vector v, Vector face) {
        Vector out = v.clone();
        if (Math.abs(face.getY()) > 0.5) {
            out.setY(-out.getY());
        } else if (Math.abs(face.getX()) > 0.5) {
            out.setX(-out.getX());
        } else {
            out.setZ(-out.getZ());
        }
        return out;
    }
}
