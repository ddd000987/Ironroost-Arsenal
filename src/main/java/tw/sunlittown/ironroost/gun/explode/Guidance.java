package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.target.Aim;

/**
 * How a guided missile finds its way: pushed out of its tube with the motor still off, it then lights up, gathers speed and
 * turns towards what it was locked onto. Straight there, or first up and over it and then down on it. It flies on to where
 * somebody was last seen once they are gone. Main thread only.
 */
public final class Guidance {

    /**
     * All in blocks, ticks and radians.
     *
     * @param ejectSpeed   how fast it leaves the tube
     * @param ejectTicks   how long it flies before its motor lights
     * @param acceleration what its speed gains each tick from then on
     * @param turn         the most it turns in a tick
     * @param topHeight    how high above its target (or its start, if that is higher) it flies before it dives
     */
    public record Rules(double ejectSpeed, int ejectTicks, double acceleration, double turn, double topHeight) {
    }

    /** With the motor off: the share of its speed it keeps each tick, and what it sinks by. */
    private static final double GLIDES = 0.95, SINKS = 0.015;
    /** How steeply it climbs at least before it flies over its target. */
    private static final double CLIMB = Math.toRadians(60);
    /** It tips over slowly and at once, so that it comes down right on the spot. */
    private static final double DIVE_SPEED = 0.8, DIVE_TURN = Math.toRadians(45);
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
    private double cruise = Double.NaN;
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
    Vector steer(World world, Vector at, Vector motion, int tick) {
        follow(world);
        if (tick == 1) {
            cruise = Math.max(at.getY(), aim.getY()) + rules.topHeight();
            return motion.clone().normalize().multiply(rules.ejectSpeed());
        }
        if (tick <= rules.ejectTicks()) {
            Vector on = motion.clone().multiply(GLIDES);
            return on.setY(on.getY() - SINKS);
        }
        lit = true;
        speed = Math.min(fullSpeed, speed + rules.acceleration());
        if (top && !diving) {
            Vector flat = new Vector(aim.getX() - at.getX(), 0, aim.getZ() - at.getZ());
            double far = flat.length(), up = cruise - at.getY();
            if (far <= speed && at.getY() - aim.getY() > rules.topHeight() / 2) {
                diving = true;
                speed = DIVE_SPEED;
                if (far > THERE) {
                    return flat; // the last bit to right above it
                }
            } else {
                return on(motion, up > 1 && Math.atan2(up, far) < CLIMB
                        ? flat.multiply(Math.cos(CLIMB) / far).setY(Math.sin(CLIMB)).multiply(up)
                        : flat.setY(up), rules.turn());
            }
        }
        Vector way = aim.clone().subtract(at);
        return way.length() < THERE ? null : on(motion, way, diving ? DIVE_TURN : rules.turn());
    }

    /** One tick's step from the last direction towards {@code way}. */
    private Vector on(Vector motion, Vector way, double turn) {
        double left = way.length();
        Vector to = way.clone().multiply(1 / left);
        Vector heading = left < Math.min(MOST_CLOSE_IN, 2 * speed / turn) || motion.lengthSquared() < 1e-9 ? to
                : Aim.turned(motion.clone().normalize(), to, turn);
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
