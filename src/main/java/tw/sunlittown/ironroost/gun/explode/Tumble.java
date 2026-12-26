package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.SplittableRandom;

/**
 * How a thrown weapon is turned: it tumbles through the air, changes its spin at every bounce, rolls along the ground
 * on its side and comes to lie there. Only looks; where it flies is the {@link Explosive}'s business. Its model stands
 * upright: the long axis is y.
 */
public final class Tumble {

    /** Degrees a tick it turns when it leaves the hand: the least, and how much more at most. */
    private static final double SPIN = 22, MORE_SPIN = 12;
    /** Share of its spin it keeps at a bounce, and how much more at most. */
    private static final double KEEP = 0.55, MORE_KEEP = 0.25;
    /** Fastest it is seen to roll (degrees a tick): faster looks like it turns the other way. */
    private static final double MOST_ROLL = 60;
    /** How fast it falls on its side (degrees a tick). */
    private static final double FALL_OVER = 30;
    /** A turn smaller than this (degrees) isn't sent on its own. */
    private static final double UNSEEN = 2;

    private final SplittableRandom random;
    private final double radius;
    private final boolean lies;
    private final Quaternionf turn;
    private final Vector3f axis;
    private final Quaternionf sent;
    private double spin;
    /** The way it lies: along this, on the ground. Null in the air. */
    private Vector3f side;
    private boolean rolling;
    private boolean done;

    /**
     * @param seed   what its small differences come from
     * @param radius half its thickness (blocks): how far it gets with one roll
     * @param lies   false = it stays the way it was when it stopped (it sticks to what it hit)
     */
    public Tumble(long seed, Vector motion, double radius, boolean lies) {
        this.random = new SplittableRandom(seed);
        this.radius = radius;
        this.lies = lies;
        this.axis = across(motion, new Vector3f(1, 0, 0));
        wobble(0.5f);
        this.spin = SPIN + random.nextDouble() * MORE_SPIN;
        this.turn = new Quaternionf().rotationAxis((float) Math.toRadians(random.nextDouble() * 40), axis);
        this.sent = new Quaternionf(turn);
    }

    /** Half the thickness of a bundled thrown weapon, between those of the two packs' models. */
    public static double radius(String gunType) {
        return switch (gunType) {
            case "cluster-grenade" -> 0.13;
            case "flashbang" -> 0.09;
            default -> 0.1;
        };
    }

    public double radius() {
        return radius;
    }

    /** The way it is turned now. */
    public Quaternionf turn() {
        return new Quaternionf(turn);
    }

    /**
     * One tick, after it moved.
     *
     * @param motion  where it goes on to
     * @param hit     true if it just hit something
     * @return true if its turn is worth showing
     */
    public boolean step(Vector motion, boolean hit, boolean rolls, boolean rests) {
        if (done) {
            return false;
        }
        if (rests) {
            if (!lies) {
                done = true;
                return false;
            }
            if (side == null) {
                side = flat(new Vector3f(0, 1, 0).rotate(turn));
            }
            done = layDown();
        } else if (rolls) {
            if (!rolling) {
                side = across(motion, axis).rotateY((float) (random.nextDouble() - 0.5));
                if (new Vector3f(0, 1, 0).rotate(turn).dot(side) < 0) {
                    side.negate(); // the nearer way to lie down
                }
            }
            axis.set(across(motion, axis));
            layDown();
            spin = Math.min(MOST_ROLL, Math.toDegrees(motion.length() / radius));
            // about its own length, the way that takes it forward
            spinAbout(side.dot(axis) < 0 ? new Vector3f(side).negate() : side);
        } else {
            side = null;
            if (hit) {
                axis.set(across(motion, axis));
                wobble(0.9f);
                spin *= KEEP + random.nextDouble() * MORE_KEEP;
            }
            spinAbout(axis);
        }
        rolling = rolls;
        turn.normalize();
        if (!done && Math.toDegrees(angle(sent, turn)) < UNSEEN) {
            return false;
        }
        sent.set(turn);
        return true;
    }

    private void spinAbout(Vector3f about) {
        turn.premul(new Quaternionf().rotationAxis((float) Math.toRadians(spin), about));
    }

    /** Turns its length a bit further towards {@link #side}. True when it lies. */
    private boolean layDown() {
        Vector3f now = new Vector3f(0, 1, 0).rotate(turn);
        double left = now.angle(side);
        Quaternionf all = new Quaternionf().rotationTo(now, side);
        double most = Math.toRadians(FALL_OVER);
        turn.premul(left <= most ? all : new Quaternionf().slerp(all, (float) (most / left)));
        return left <= most;
    }

    /** Tilts the axis a little, so no two throws look the same. */
    private void wobble(float most) {
        axis.add((float) (random.nextDouble() - 0.5) * most, (float) (random.nextDouble() - 0.5) * most,
                (float) (random.nextDouble() - 0.5) * most).normalize();
    }

    /** The level axis something moving this way turns forward about; {@code otherwise} if it goes straight up or down. */
    private static Vector3f across(Vector motion, Vector3f otherwise) {
        Vector3f a = new Vector3f((float) motion.getZ(), 0, (float) -motion.getX());
        return a.lengthSquared() < 1e-6f ? flat(otherwise) : a.normalize();
    }

    private static Vector3f flat(Vector3f v) {
        Vector3f a = new Vector3f(v.x, 0, v.z);
        return a.lengthSquared() < 1e-6f ? new Vector3f(1, 0, 0) : a.normalize();
    }

    private static double angle(Quaternionf a, Quaternionf b) {
        return 2 * Math.acos(Math.min(1, Math.abs(a.dot(b))));
    }
}
