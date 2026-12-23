package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;

/**
 * Where a drone flies: where it appears, how it keeps its owner company, how it pursues a target and which way it
 * faces. {@link DroneTicker} asks once every tick and moves the body there; nothing here touches the world, it only
 * asks the {@link PathCheck} it is given.
 *
 * <p>Following: the drone has a spot beside its owner, fixed to the way they face. Each tick it closes a share of the
 * gap to that spot. The spot itself swings around the owner when they turn, and the drone slides around their body
 * rather than through it. It keeps the height of the ground they stand on, not of their feet: while they hop about it
 * flies on level, and a step up or down only moves it gently. Pursuing: the drone keeps a circle around its target and flies along it; a way that isn't
 * clear is tried the other way round, then upwards, and otherwise it waits.
 */
public final class Flight {

    /** Closer to the owner's middle than this (blocks, sideways) the drone would be inside them. */
    private static final double CLEARANCE = 0.75;
    /** The drone's own position is this far above the owner's feet when its head is clear above theirs … */
    private static final double ABOVE_OWNER = 1.5;
    /** … and this far below them when it is clear under their feet. */
    private static final double BELOW_OWNER = 1.0;
    /** The most the drone slides around its owner in one tick (radians). */
    private static final double SLIDE = Math.toRadians(30);
    /** The most the spot beside the owner swings around them in one tick (degrees). */
    private static final double SWING = 20;
    /** However fast the owner goes, the drone falls no further behind its spot than about this (blocks). */
    private static final double MAX_LAG = 4;
    /** Nearer to its spot than this, the drone is there and rests. */
    private static final double THERE = 0.01;

    /** An owner in the air this close to the height they left the ground at (blocks) is only jumping. */
    private static final double JUMP = 1.35;
    /** An owner in the air who stays at one height for this many ticks is treated as standing there. */
    private static final int HOVER_TICKS = 10;
    /** The share of a change of ground the drone's height takes over each tick … */
    private static final double LEVELLING = 0.3;
    /** … and how far it may be behind an owner who really flies or falls (blocks). */
    private static final double MAX_LEVEL_LAG = 0.4;

    /** From the drone's own position up to its head, which must fit through wherever it flies. */
    private static final double HEAD = 0.9;
    /** A pursuing drone keeps this far away from the wall in front of it. */
    private static final double WALL_MARGIN = 0.3;
    /** How far above its usual height a pursuing drone climbs to get over something in its way. */
    private static final double CLIMB = 6;
    /** Ticks a pursuing drone waits when no way was clear. */
    private static final int WAIT_TICKS = 5;

    /**
     * A drone type's own flight settings, read from {@code flight:} in its file. Only this class knows what is in it;
     * the rest of the plugin just hands it back.
     *
     * @param side        blocks to the owner's right (negative = left)
     * @param behind      blocks behind the owner (negative = in front)
     * @param height      blocks above the owner's feet; the head is seen a little higher
     * @param hoverHeight the same for a stationary drone, straight above the place it was called to
     * @param smoothing   the share of the gap to its spot it closes each tick
     * @param catchUp     how many blocks a tick faster than its owner it may fly to get back to them
     */
    public record Settings(double side, double behind, double height, double hoverHeight, double smoothing,
                           double catchUp, Pursuit pursuit) {

        /**
         * @param distance    radius of the circle around the target (blocks)
         * @param height      blocks above the target's feet
         * @param speed       blocks a tick at most
         * @param circleSpeed blocks a tick along the circle
         */
        public record Pursuit(double distance, double height, double speed, double circleSpeed) {
        }

        /** For a type that sets nothing. */
        public static final Settings DEFAULTS = new Settings(1.25, 0.35, 1.25, 2.2, 0.4, 0.9, new Pursuit(5, 2.5, 0.7, 0.3));

        /** Reads the section (null when the file has none); anything wrong is added to {@code problems}. */
        public static Settings read(ConfigurationSection flight, List<String> problems, String file) {
            if (flight == null) {
                return DEFAULTS;
            }
            Settings d = DEFAULTS;
            Reader r = new Reader(flight, problems, file);
            double side = r.number("side", d.side, -8, 8);
            double behind = r.number("behind", d.behind, -8, 8);
            double height = r.number("height", d.height, 0, 16);
            if (Math.hypot(side, behind) < CLEARANCE && height < ABOVE_OWNER) {
                problems.add(ConfigProblems.format(file, "flight.side", side, "puts the drone inside its owner; side or behind"
                        + " must be at least " + CLEARANCE + ", or height at least " + ABOVE_OWNER + ". Using side " + d.side
                        + " and behind " + d.behind));
                side = d.side;
                behind = d.behind;
            }
            return new Settings(side, behind, height,
                    r.number("hover-height", d.hoverHeight, ABOVE_OWNER, 16),
                    r.number("smoothing", d.smoothing, 0.05, 1),
                    r.number("catch-up-speed", d.catchUp, 0.1, 4),
                    new Pursuit(r.number("pursue.distance", d.pursuit.distance, 1, 32),
                            r.number("pursue.height", d.pursuit.height, 0, 16),
                            r.number("pursue.speed", d.pursuit.speed, 0.05, 1.4),
                            r.number("pursue.circle-speed", d.pursuit.circleSpeed, 0.02, 1.4)));
        }

        /** Reads numbers of one section, reporting and replacing the ones that can't be used. */
        private record Reader(ConfigurationSection flight, List<String> problems, String file) {
            double number(String key, double fallback, double min, double max) {
                if (!flight.isSet(key)) {
                    return fallback;
                }
                Object raw = flight.get(key);
                double v = raw instanceof Number n ? n.doubleValue() : Double.NaN;
                if (v >= min && v <= max) {
                    return v;
                }
                problems.add(ConfigProblems.format(file, "flight." + key, raw, "must be a number from " + min + " to " + max
                        + "; using " + fallback));
                return fallback;
            }
        }
    }

    /**
     * What one drone in the air remembers from tick to tick. A new one is made whenever the drone gets a new body or
     * changes between following, parked and pursuing.
     */
    public static final class Course {
        /** Following: where the owner was a tick ago (null at first), and the direction the drone's spot goes by. */
        private Vector ownerWas;
        private double heading;
        /** Following: the height of the ground the owner is taken to be on, and how much of it the drone took over. */
        private double ground;
        private double level;
        /** Following: true while the owner flies or falls, and for how many ticks they have kept their height. */
        private boolean aloft;
        private int hovering;
        /** Pursuing: which way round it circles (1 or -1), and the ticks it still waits for a clear way. */
        private int way = 1;
        private int wait;
    }

    /** Checks the straight line between two points for blocks. */
    @FunctionalInterface
    public interface PathCheck {
        boolean clear(Location from, Location to);
    }

    private Flight() {
    }

    /** Where a drone called by {@code owner} appears; a {@code stationary} one stays there. */
    public static Location spawnPoint(Location owner, boolean stationary, Settings settings) {
        return stationary ? owner.clone().add(0, settings.hoverHeight(), 0) : spot(owner, owner.getYaw(), settings);
    }

    /** The drone's spot beside its owner when they face {@code heading} (degrees, as a yaw). */
    private static Location spot(Location owner, double heading, Settings s) {
        double a = Math.toRadians(heading);
        double sin = Math.sin(a), cos = Math.cos(a);
        // facing is (-sin, cos), the right hand (-cos, -sin)
        return owner.clone().add(-cos * s.side() + sin * s.behind(), s.height(), -sin * s.side() - cos * s.behind());
    }

    /**
     * Where a drone at {@code drone} is one tick later while it keeps its owner company.
     *
     * @param grounded whether the owner stands on something
     */
    public static Location follow(Location drone, Location owner, boolean grounded, Settings settings, Course course) {
        if (!Worlds.same(drone, owner)) {
            return drone.clone();
        }
        Vector ownerNow = owner.toVector();
        double ownerMoved = 0;
        if (course.ownerWas == null) {
            course.heading = owner.getYaw();
            course.ground = course.level = owner.getY();
        } else {
            ownerMoved = ownerNow.distance(course.ownerWas);
            double turn = Math.IEEEremainder(owner.getYaw() - course.heading, 360);
            course.heading += Math.abs(turn) < 0.5 ? turn : clamp(turn * settings.smoothing(), SWING);
            level(owner.getY(), grounded, course);
        }
        course.ownerWas = ownerNow;

        Location next = spot(owner, course.heading, settings);
        next.setY(course.level + settings.height());
        Vector way = next.toVector().subtract(drone.toVector());
        double gap = way.length();
        if (gap > THERE) {
            double step = Math.min(Math.max(gap * settings.smoothing(), gap - MAX_LAG), settings.catchUp() + ownerMoved);
            if (step < gap) {
                double spotAngle = Math.atan2(next.getZ() - owner.getZ(), next.getX() - owner.getX());
                next.subtract(way.multiply(1 - step / gap));
                slideAround(next, owner, spotAngle);
            }
        }
        next.setWorld(drone.getWorld());
        next.setYaw(owner.getYaw());
        next.setPitch(owner.getPitch());
        return next;
    }

    /** Works out the height the drone goes by for an owner whose feet are at {@code y} now. */
    private static void level(double y, boolean grounded, Course course) {
        course.hovering = Math.abs(y - course.ownerWas.getY()) < 0.01 ? course.hovering + 1 : 0;
        if (grounded || course.hovering >= HOVER_TICKS) {
            course.aloft = false;
            course.ground = y;
        } else if (course.aloft || Math.abs(y - course.ground) > JUMP) {
            course.aloft = true;
            course.ground = y;
        }
        double gap = course.ground - course.level;
        double rest = gap * (1 - LEVELLING);
        course.level = course.ground - (course.aloft ? clamp(rest, MAX_LEVEL_LAG) : rest);
    }

    /** Moves a point inside the owner's body out to its edge, and on around them towards the drone's spot. */
    private static void slideAround(Location at, Location owner, double spotAngle) {
        double dx = at.getX() - owner.getX(), dy = at.getY() - owner.getY(), dz = at.getZ() - owner.getZ();
        if (dy <= -BELOW_OWNER || dy >= ABOVE_OWNER || dx * dx + dz * dz >= CLEARANCE * CLEARANCE) {
            return;
        }
        double angle = Math.atan2(dz, dx);
        angle += clamp(Math.IEEEremainder(spotAngle - angle, 2 * Math.PI), SLIDE);
        at.setX(owner.getX() + Math.cos(angle) * CLEARANCE);
        at.setZ(owner.getZ() + Math.sin(angle) * CLEARANCE);
    }

    /** Where a drone at {@code drone} is one tick later while it pursues a live target in the same world. */
    public static Location pursue(Location drone, LivingEntity target, Settings settings, Course course, PathCheck path) {
        Location middle = target.getLocation();
        if (!Worlds.same(drone, middle)) {
            return drone.clone();
        }
        if (course.wait > 0) {
            course.wait--;
            return drone.clone();
        }
        Settings.Pursuit p = settings.pursuit();
        double angle = Math.atan2(drone.getZ() - middle.getZ(), drone.getX() - middle.getX());
        double lead = Math.min(1, p.circleSpeed() / p.distance());
        double height = middle.getY() + p.height();
        for (int turn = 0; turn < 2; turn++) {
            double a = angle + course.way * lead;
            Location next = towards(drone, middle.getX() + Math.cos(a) * p.distance(), height,
                    middle.getZ() + Math.sin(a) * p.distance(), p.speed());
            if (fits(drone, next, path)) {
                return next;
            }
            course.way = -course.way;
        }
        if (drone.getY() < height + CLIMB) {
            Location up = towards(drone, drone.getX(), height + CLIMB, drone.getZ(), p.speed());
            if (fits(drone, up, path)) {
                return up;
            }
        }
        course.wait = WAIT_TICKS;
        return drone.clone();
    }

    /** {@code from} moved at most {@code step} towards a point. */
    private static Location towards(Location from, double x, double y, double z, double step) {
        Vector way = new Vector(x - from.getX(), y - from.getY(), z - from.getZ());
        double length = way.length();
        return from.clone().add(length > step ? way.multiply(step / length) : way);
    }

    /** True if the way, and a little beyond it, is clear for the drone's position and for its head above it. */
    private static boolean fits(Location from, Location to, PathCheck path) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        Location end = to.clone();
        if (length > 1e-6) {
            end.add(way.multiply(WALL_MARGIN / length));
        }
        return path.clear(from.clone(), end) && path.clear(from.clone().add(0, HEAD, 0), end.clone().add(0, HEAD, 0));
    }

    /** {@code from} turned to look at {@code target}. */
    public static Location facing(Location from, Location target) {
        Location out = from.clone();
        if (!Worlds.same(from, target)) {
            return out;
        }
        double dx = target.getX() - from.getX(), dy = target.getY() - from.getY(), dz = target.getZ() - from.getZ();
        double flat = Math.hypot(dx, dz);
        if (flat > 1e-6) {
            out.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        }
        if (flat > 1e-6 || Math.abs(dy) > 1e-6) {
            out.setPitch((float) -Math.toDegrees(Math.atan2(dy, flat)));
        }
        return out;
    }

    private static double clamp(double v, double most) {
        return Math.max(-most, Math.min(most, v));
    }
}
