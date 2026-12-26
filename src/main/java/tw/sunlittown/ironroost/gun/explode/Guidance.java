package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.target.Aim;

/**
 * How a guided missile finds its way: pushed out of its tube with the motor still off, it then lights up, gathers speed and
 * turns towards what it was locked onto: up in a curve and steeply down on it, or there in a low arc. It never slows down on
 * the way. It flies on to where somebody was last seen once they are gone. Main thread only.
 */
public final class Guidance {

    /**
     * All in blocks, ticks and radians.
     *
     * @param ejectSpeed   how fast it leaves the tube
     * @param ejectTicks   how long it flies before its motor lights
     * @param acceleration what its speed gains each tick from then on
     * @param turn         the most it turns in a tick (more on a short way from above, which has no room for a wide curve)
     * @param topHeight    how high above its target (or its start, if that is higher) it climbs at most before it dives
     * @param arc          how high it arches on the direct way, as a share of the distance (0 = straight)
     */
    public record Rules(double ejectSpeed, int ejectTicks, double acceleration, double turn, double topHeight, double arc) {
    }

    /** With the motor off: the share of its speed it keeps each tick, and what it sinks by. */
    private static final double GLIDES = 0.95, SINKS = 0.015;
    /** How far above the way it is aimed it is pushed out (as a slope), from above and directly: it sinks before it lights. */
    private static final double TOSSED_TOP = Math.tan(Math.toRadians(15)), TOSSED = Math.tan(Math.toRadians(8));
    /** From above: how high it climbs, as a share of the distance, and the least that is aimed for (blocks). */
    private static final double HEIGHT = 1 / 3.0, LEAST_HEIGHT = 12;
    /** The share of that height over which the climb flattens out, and how much steeper than needed it is before. */
    private static final double FLATTENS = 0.6, SPARE = 1.5;
    /** How steeply it comes down (the slope of 60 degrees). */
    private static final double DIVE = Math.toRadians(60), DIVE_SLOPE = Math.tan(DIVE);
    /**
     * Its turning circle is at most this share of the height it climbs to, or there would be no room for the curve: the
     * least on a short way, the most from {@link #WIDE} blocks on.
     */
    private static final double LEAST_CIRCLE = 0.2, MOST_CIRCLE = 0.4, WIDE = 45;
    private static final double MOST_TURN = Math.toRadians(150);
    /** Directly: the share of its turning rate it uses until it is this near (blocks), and the points the arc is checked at. */
    private static final double GENTLY = 0.6, GENTLY_UNTIL = 30;
    private static final int ARC_POINTS = 16;
    /** Nearer than this (blocks) it turns at once instead of circling what is inside its turning circle. */
    private static final double MOST_CLOSE_IN = 6;
    private static final double THERE = 0.3;
    /** Somebody who moved further than this in one tick was teleported: it doesn't follow them. */
    private static final double TELEPORTED = 16;

    private final Rules rules;
    private final double fullSpeed;
    private final boolean top;
    private final Vector aim;
    private LivingEntity target;
    private double speed;
    private double height, cruise, circle;
    /** How far above the target it aims on the direct way, for each block it is still away. */
    private double lift;
    private boolean lit;
    private boolean diving;

    /**
     * @param fullSpeed blocks a tick with the motor on
     * @param target    who it follows, or null for a place
     * @param aim       the place, or where the target is now
     * @param top       true to come down on it from above
     */
    public Guidance(Rules rules, double fullSpeed, LivingEntity target, Vector aim, boolean top) {
        this.rules = rules;
        this.fullSpeed = fullSpeed;
        this.target = target;
        this.aim = aim.clone();
        this.top = top;
        this.speed = rules.ejectSpeed();
    }

    /** True once its motor burns. */
    public boolean lit() {
        return lit;
    }

    /** True while it comes down on its target from above. */
    public boolean diving() {
        return diving;
    }

    /** Where it is going in the end. */
    public Vector aim() {
        return aim.clone();
    }

    /** Its way on this tick of its flight (the first is 1), or null once it is there. {@code motion}: the last tick's. */
    Vector steer(BulletWorld blocks, World world, Vector at, Vector motion, int tick) {
        follow(world);
        if (tick == 1) {
            height = Math.min(rules.topHeight(), Math.max(LEAST_HEIGHT, flat(at) * HEIGHT));
            cruise = Math.max(at.getY(), aim.getY()) + height;
            circle = height * Math.clamp(MOST_CIRCLE * flat(at) / WIDE, LEAST_CIRCLE, MOST_CIRCLE);
            Vector out = motion.clone().normalize();
            return out.setY(out.getY() + (top ? TOSSED_TOP : TOSSED)).normalize().multiply(rules.ejectSpeed());
        }
        if (tick <= rules.ejectTicks()) {
            Vector on = motion.clone().multiply(GLIDES);
            return on.setY(on.getY() - SINKS);
        }
        if (!lit) {
            lit = true;
            lift = top ? 0 : lift(blocks, world, at);
        }
        speed = Math.min(fullSpeed, speed + rules.acceleration());
        double turn = top ? Math.max(rules.turn(), speed / circle) : rules.turn();
        if (top && !diving) {
            if (!divesNow(at, motion, turn)) {
                return on(motion, climb(at), Double.POSITIVE_INFINITY, turn);
            }
            diving = true;
        }
        Vector way = aim.clone().subtract(at);
        double left = way.length();
        if (left < THERE) {
            return null;
        }
        if (left > MOST_CLOSE_IN) {
            way.setY(way.getY() + lift * flat(at));
        }
        return on(motion, way, left, !top && left > GENTLY_UNTIL ? turn * GENTLY : turn);
    }

    /** How far it still is, seen from above. */
    private double flat(Vector at) {
        return Math.hypot(aim.getX() - at.getX(), aim.getZ() - at.getZ());
    }

    /** The way up: as steep as it must be to get up there before the dive, flatter and flatter near the top. */
    private Vector climb(Vector at) {
        double up = cruise - at.getY(), far = flat(at);
        double room = far - (cruise - aim.getY()) / DIVE_SLOPE;
        double slope = (room > 1 ? Math.max(1, SPARE * up / room) : 20) * Math.clamp(up / (FLATTENS * height), -1, 1);
        Vector way = far < 0.5 ? new Vector(0.05, 0, 0)
                : new Vector((aim.getX() - at.getX()) / far, 0, (aim.getZ() - at.getZ()) / far);
        return way.setY(slope);
    }

    /** True once turning down now, at this rate, brings it onto a line that meets the target at the dive's angle. */
    private boolean divesNow(Vector at, Vector motion, double turn) {
        double above = at.getY() - aim.getY();
        if (above < (cruise - aim.getY()) / 2) {
            return false;
        }
        double pitch = Math.atan2(motion.getY(), Math.hypot(motion.getX(), motion.getZ()));
        double lead = speed / turn * Math.tan(Math.clamp(pitch + DIVE, 0, MOST_TURN) / 2);
        return above + lead * Math.sin(pitch) >= Math.max(0, flat(at) - lead * Math.cos(pitch)) * DIVE_SLOPE;
    }

    /**
     * How far above the target to aim for each block that is left. Aiming at {@code lift * left} above it all the way makes
     * an arc that is {@code lift * left * ln(far / left)} above the straight line, at most {@code lift * far / e}. 0 if a
     * block is in the way of that arc: under a roof it flies straight.
     */
    private double lift(BulletWorld blocks, World world, Vector at) {
        double k = rules.arc() * Math.E, far = flat(at);
        if (k <= 0 || far < 1) {
            return 0;
        }
        Vector way = aim.clone().subtract(at), from = at;
        for (int i = 1; i < ARC_POINTS; i++) {
            double left = 1 - (double) i / ARC_POINTS;
            Vector to = at.clone().add(way.clone().multiply(1 - left));
            to.setY(to.getY() + k * far * left * Math.log(1 / left));
            Vector step = to.clone().subtract(from);
            double length = step.length();
            if (blocks.traceBlocks(world, from, step.multiply(1 / length), length) != null) {
                return 0;
            }
            from = to;
        }
        return k;
    }

    /** One tick's step from the last direction towards {@code way}, with {@code left} blocks to go. */
    private Vector on(Vector motion, Vector way, double left, double turn) {
        boolean near = left < Math.min(MOST_CLOSE_IN, 2 * speed / turn);
        Vector to = way.clone().normalize();
        Vector heading = near || motion.lengthSquared() < 1e-9 ? to : Aim.turned(motion.clone().normalize(), to, turn);
        return heading.clone().multiply(Math.min(speed, left));
    }

    private void follow(World world) {
        if (target == null) {
            return;
        }
        org.bukkit.Location now = target.isValid() && !target.isDead() ? Aim.point(target) : null;
        if (now == null || !world.equals(now.getWorld()) || now.toVector().distanceSquared(aim) > TELEPORTED * TELEPORTED) {
            target = null;
            return;
        }
        aim.copy(now.toVector());
    }
}
