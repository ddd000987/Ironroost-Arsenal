package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;

import java.util.UUID;

/**
 * A grenade or rocket in flight: it flies like a simulated bullet (gravity, then drag, then the move; see
 * {@link tw.sunlittown.ironroost.gun.projectile.Bullet}), but it can bounce off blocks, roll along the ground and lie
 * still, and it carries a fuse. Rewritten from WeaponMechanics' {@code WeaponProjectile} and {@code Bouncy} (MIT, see
 * NOTICE); no file was copied whole.
 *
 * @param <S> what the throw or shot knows, handed back with each event
 */
public final class Explosive<S> {

    /** What one tick came to. */
    public enum Event {
        /** Nothing new: it flew, bounced, rolled or lies still. */
        NONE,
        /** It hit a living entity (and stopped there). */
        ENTITY,
        /** It hit a block (it bounced or stopped; see {@link #resting}). */
        BLOCK,
        /** Its fuse ran out: it explodes where it is now. */
        BLAST,
        /** It flew its range or its time with no fuse running: it is gone without exploding. */
        GONE,
        /** It came to a chunk that isn't loaded: it is gone without exploding, whatever it is. */
        LOST
    }

    /** Backs a stopped projectile this far off the face it hit, so the blast isn't inside the block. */
    static final double BACK_OFF = 0.05;
    /** Rolling slower than this (blocks a tick) stops it. */
    static final double STOP_SPEED = 0.05;
    /** One that would come up off the ground slower than this (blocks a tick) rolls on instead of hopping. */
    static final double LEAST_HOP = 0.1;

    private final long id;
    private final World world;
    private final UUID shooter;
    private final ProjectileSpec spec;
    private final ThrowSpec flight;
    private final S shot;
    private Vector position;
    private Vector motion;
    private double travelled;
    private int ticks;
    private int fuse = -1;
    private boolean resting;
    private boolean rolling;
    private int bounces;
    private BulletHit lastHit;
    /** The entity a sticky projectile stuck to, and where on it. */
    private org.bukkit.entity.LivingEntity stuckTo;
    private Vector stuckOffset;
    /** What steers a guided missile, or null. */
    private Guidance guidance;

    public Explosive(long id, World world, UUID shooter, Vector start, Vector direction, ProjectileSpec spec,
                     ThrowSpec flight, S shot) {
        this.id = id;
        this.world = world;
        this.shooter = shooter;
        this.spec = spec;
        this.flight = flight;
        this.shot = shot;
        this.position = start.clone();
        this.motion = direction.clone().normalize().multiply(spec.speedPerTick());
    }

    public long id() { return id; }
    public World world() { return world; }
    public UUID shooter() { return shooter; }
    public S shot() { return shot; }
    public Vector position() { return position.clone(); }
    public Vector motion() { return motion.clone(); }
    public double travelled() { return travelled; }
    public int ticks() { return ticks; }
    public boolean resting() { return resting; }
    public boolean rolling() { return rolling; }
    public int bounces() { return bounces; }
    /** Ticks left on the fuse, or -1 when none is running. */
    public int fuse() { return fuse; }
    /** What the last {@link Event#ENTITY} or {@link Event#BLOCK} hit. */
    public BulletHit lastHit() { return lastHit; }
    /** The living entity a sticky projectile is stuck to and moves with, or null. */
    public org.bukkit.entity.LivingEntity stuckTo() { return stuckTo; }

    /** What steers it, or null for one that only falls. */
    public Guidance guidance() { return guidance; }
    public void guide(Guidance by) { this.guidance = by; }

    /** What its vertical speed loses each tick (blocks). */
    public double gravityPerTick() { return guidance != null ? 0 : spec.gravity() / 200; }

    /** Lights the fuse: it explodes {@code ticks} ticks from now (a fuse already running is kept). */
    public void light(int ticks) {
        if (fuse < 0) {
            fuse = Math.max(1, ticks);
        }
    }

    /** Stops it where it is (it waits for its fuse). */
    public void stop() {
        resting = true;
        rolling = false;
        motion = new Vector();
    }

    /** One tick. */
    public Event tick(BulletWorld trace) {
        ticks++;
        if (fuse > 0 && --fuse == 0) {
            return Event.BLAST;
        }
        if (resting) {
            if (stuckTo != null) {
                org.bukkit.Location there = stuckTo.isDead() || !stuckTo.isValid() ? null : stuckTo.getLocation();
                if (there == null || there.getWorld() != null && !there.getWorld().equals(world)) {
                    // what it stuck to is gone, or went to another world (a portal): it stays where it was last, and
                    // never goes off at their new place in this world
                    stuckTo = null;
                } else {
                    position = there.toVector().add(stuckOffset);
                }
            }
            return fuse < 0 && ticks >= spec.maxTicks() ? Event.GONE : Event.NONE;
        }
        if (rolling) {
            BulletHit ground = trace.traceBlocks(world, position, new Vector(0, -1, 0), 0.1);
            if (ground == null) {
                rolling = false; // rolled off an edge: it falls again
            } else {
                motion.setY(0);
                motion.multiply(flight.bounce().rollSpeedKept());
                if (motion.length() < STOP_SPEED) {
                    stop();
                    return Event.NONE;
                }
            }
        }
        if (guidance != null) {
            Vector next = guidance.steer(trace, world, position, motion, ticks);
            if (next == null) {
                return Event.BLAST; // it is there
            }
            motion = next;
        } else if (!rolling) {
            double g = spec.gravityPerTick();
            if (g != 0) {
                motion.setY(motion.getY() - g);
            }
            motion.multiply(spec.drag());
        }
        double length = motion.length();
        if (length < 1e-6) {
            if (spec.gravityPerTick() == 0) {
                stop();
            }
            return over() ? Event.GONE : Event.NONE;
        }
        Vector dir = motion.clone().multiply(1.0 / length);
        double step = Math.min(length, Math.max(0, spec.range() - travelled));
        BulletHit hit = null;
        if (step > 0) {
            hit = flight.entityCollisions() ? trace.trace(world, position, dir, step, spec.size(), shooter)
                    : trace.traceBlocks(world, position, dir, step);
        }
        if (hit == null) {
            double reach = trace.reach(world, position, dir, step);
            travelled += reach;
            position.add(dir.clone().multiply(reach));
            if (reach < step) {
                return Event.LOST;
            }
            return over() ? Event.GONE : Event.NONE;
        }
        double along = Math.max(0, Math.min(step, hit.along()));
        travelled += along;
        lastHit = hit;
        if (hit.isEntity()) {
            position = position.clone().add(dir.clone().multiply(along));
            stop();
            if (flight.sticky()) {
                stuckTo = hit.entity(); // it moves with them from now on
                stuckOffset = position.clone().subtract(stuckTo.getLocation().toVector());
            }
            return Event.ENTITY;
        }
        position = position.clone().add(dir.clone().multiply(Math.max(0, along - BACK_OFF)));
        if (flight.sticky()) {
            stop(); // stuck to the block it hit
        } else {
            bounce(hit.face());
        }
        return Event.BLOCK;
    }

    private boolean over() {
        return fuse < 0 && (travelled >= spec.range() - 1e-9 || ticks >= spec.maxTicks());
    }

    /**
     * Off the face it hit: with no bounce left (or none set) it stops; landing on top of a block slowly, or too flat to
     * come up again, it starts rolling; otherwise the speed into the face turns round. It keeps one share of that speed
     * and another of the speed along the face (after WeaponMechanics' {@code Bouncy#handleBounce}, {@code #handleRolling}).
     */
    void bounce(Vector face) {
        ThrowSpec.Bounce b = flight.bounce();
        if (!b.enabled() || face == null || b.maxBounces() >= 0 && bounces >= b.maxBounces()) {
            stop();
            return;
        }
        boolean slow = motion.length() < b.rollStartPerTick();
        boolean flat = b.rollSpeedKept() > 0 && -motion.getY() * b.reboundKept() < LEAST_HOP;
        if (face.getY() > 0.5 && !rolling && (slow || flat)) {
            if (b.rollSpeedKept() <= 0) {
                stop();
                return;
            }
            rolling = true;
            motion.setY(0);
            motion.multiply(b.speedKept());
            if (motion.length() < STOP_SPEED) {
                stop();
            }
            return;
        }
        Vector into = motion.clone();
        motion.multiply(b.speedKept());
        if (Math.abs(face.getY()) > 0.5) {
            motion.setY(-into.getY() * b.reboundKept());
        } else if (Math.abs(face.getX()) > 0.5) {
            motion.setX(-into.getX() * b.reboundKept());
        } else {
            motion.setZ(-into.getZ() * b.reboundKept());
        }
        bounces++;
        // off a wall or a ceiling it falls on, however slow it is
        boolean falls = !rolling && face.getY() <= 0.5 && spec.gravityPerTick() > 0;
        if (!falls && motion.length() < STOP_SPEED) {
            stop();
        }
    }
}
