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

    /** What one tick of flight came to. */
    public record Step(Vector from, Vector to, BulletHit hit, boolean over) {
    }

    /**
     * One tick: gravity and drag change the motion, the path of the tick is traced, and the bullet moves to the end of
     * it or to what it hit. {@link Step#over} is true when the bullet is done (it hit something, flew its range or its
     * time, or stopped with no gravity to bring it down).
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
        double left = spec.range() - travelled;
        double step = Math.min(length, Math.max(0, left));
        Vector dir = motion.clone().multiply(1.0 / length);
        BulletHit hit = step > 0 ? trace.trace(world, from, dir, step, spec.size(), shooter) : null;
        if (hit != null) {
            double along = Math.max(0, Math.min(step, hit.along()));
            travelled += along;
            position = from.clone().add(dir.clone().multiply(along));
            return new Step(from, position.clone(), hit, true);
        }
        travelled += step;
        position = from.clone().add(dir.multiply(step));
        boolean over = travelled >= spec.range() - 1e-9 || ticks >= spec.maxTicks();
        return new Step(from, position.clone(), null, over);
    }
}
