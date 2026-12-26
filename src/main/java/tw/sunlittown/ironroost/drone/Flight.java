package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.target.Aim;

import java.util.List;

/**
 * Where a drone flies: where it appears, how it keeps its owner company, how it pursues a target and which way it
 * faces. {@link DroneTicker} asks once every tick and moves the body there; nothing here touches the world, it only
 * asks the {@link PathCheck} it is given.
 *
 * <p>Following: the drone has a place beside its owner, by the way they faced when they last walked. Once it is there
 * and they stand still, it rests: it stays where it is while they look around or take a few steps. When they go
 * farther from where they stood it comes to them by the shortest way, facing them, on whichever side it is, and only when they
 * go farther still (see {@link Leash}) it takes its place beside them again. Each tick it closes a share of the gap to that place, and it slides around their body rather than
 * through it. Where blocks leave no room it takes the next best place around them, and it flies along blocks, not
 * through them; only when it stays shut in, it is put beside them again. It keeps the height of the ground they stand
 * on, not of their feet: while they hop about it flies on level, and a step up or down only moves it gently. Beside its
 * owner it is as fast as they are; wherever it is sent, and on its way back, it flies at its own speed.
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
    /** … and up to the lower edge of what players see of it; the room it needs above its head. */
    private static final double UNDERSIDE = 0.3;
    private static final double HEADROOM = 0.1;
    /** The owner's eyes above their feet, also low enough for a sneaking one's; a head's height in a hole one block high. */
    private static final double EYE_LEVEL = 1.5;
    private static final double CRAWL_LEVEL = 0.75;
    /** An owner who moves sideways less than this in a tick (blocks) stands still. */
    private static final double STEP = 0.003;
    /** Ticks after the owner stopped from which the drone looks only once in as many ticks whether it still has room. */
    private static final int RESTING = 20;
    /** An owner who hasn't walked for this many ticks has stopped: the drone, once at its place, rests there. */
    private static final int SETTLE_TICKS = 10;
    /** A resting drone sets out when the ground its owner stands on is this much higher or lower than it was (blocks). */
    private static final double RISE = 1.5;
    /** Coming a little closer, it flies with this share of its usual smoothing. */
    private static final double TRAILING = 0.5;
    /** A drone that sets out gets this much faster each tick (blocks a tick). */
    private static final double SET_OUT = 0.08;
    /** After this many ticks without a clear way to its place, or farther from it than this, the drone is put there. */
    private static final int LOST_TICKS = 20;
    private static final double LOST_DISTANCE = 8;
    /** The owner's own way: a point at least this far apart from the next, and as many of them as are kept. */
    private static final double TRAIL_STEP = 0.4;
    private static final double TRAIL_GAP = 1.2;
    private static final int TRAIL = 8;
    /** The most a drone turns in one tick (degrees), and the share of the turn it makes. */
    private static final float TURN = 30;
    private static final float TURN_SHARE = 0.45f;
    /** A pursuing drone keeps this far away from the wall in front of it. */
    private static final double WALL_MARGIN = 0.3;
    /** How far above its usual height a pursuing drone climbs to get over something in its way. */
    private static final double CLIMB = 6;
    /** Ticks a pursuing drone waits when no way was clear, and after how many without one it stays where it is. */
    private static final int WAIT_TICKS = 5;
    private static final int STUCK_TICKS = 60;
    /** A goal this far from the last one is a new one (blocks). */
    private static final double NEW_GOAL = 1.5;
    /** A drone that hasn't seen its target for this many ticks flies around them, by this much at a time (radians). */
    private static final int UNSEEN_TICKS = 5;
    private static final double LEAD = Math.toRadians(25);
    /** How far over the ground the head of a drone sent to a place is where there is little room, and how far over a point on a wall (blocks). */
    private static final double LOW_POST = 1.5;
    private static final double OVER_POINT = 1;

    /**
     * A drone type's own flight settings, read from {@code flight:} in its file. Only this class knows what is in it;
     * the rest of the plugin just hands it back.
     *
     * @param side        blocks to the owner's right (negative = left)
     * @param behind      blocks behind the owner (negative = in front)
     * @param height      blocks above the owner's feet; the head is seen a little higher
     * @param hoverHeight the same for a stationary drone, straight above the place it was called to
     * @param smoothing   the share of the gap to its spot it closes each tick
     * @param catchUp     how many blocks a tick faster than its owner it may fly to get back to its place beside them
     * @param above       blocks above the feet of a target it was sent after
     * @param speed       how fast it flies wherever it is sent, unless its upgrades say so (blocks a second)
     */
    public record Settings(double side, double behind, double height, double hoverHeight, double smoothing,
                           double catchUp, double above, double speed) {

        /** For a type that sets nothing. */
        public static final Settings DEFAULTS = new Settings(1.25, 0.35, 1.25, 2.2, 0.4, 0.9, 2.5, 8);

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
                    r.number("pursue.height", d.above, 0, 16),
                    r.number("speed", d.speed, DroneType.MIN_SPEED, DroneType.MAX_SPEED));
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
     * gets another order.
     */
    public static final class Course {
        /**
         * Following: where the owner was a tick ago (null at first), the way they faced when they last walked, and the
         * direction the drone's place goes by, which turns after it.
         */
        private Vector ownerWas;
        private double faces;
        private double heading;
        /** Following: which place it has (-1 = none has room), and how often it had to put up with a worse one. */
        private int place;
        private int looks;
        /** Following: ticks since the owner last moved, and ticks without a clear way to its place. */
        private int still;
        private int lost;
        /**
         * Following: where the owner stood when the drone came to rest (null while it keeps its place beside them),
         * whether it is coming closer since, ticks since they last walked, and how fast it flew since it set out
         * (blocks a tick).
         */
        private Vector restsFor;
        private boolean trails;
        private int stood = SETTLE_TICKS;
        private double pace = Double.MAX_VALUE;
        /** Following: where the owner came from, newest first. */
        private final java.util.ArrayDeque<Vector> trail = new java.util.ArrayDeque<>();
        /** Following: the height of the ground the owner is taken to be on, and how much of it the drone took over. */
        private double ground;
        private double level;
        /** Following: true while the owner flies or falls, and for how many ticks they have kept their height. */
        private boolean aloft;
        private int hovering;
        /**
         * Sent somewhere: where to, the nearest it got, the ticks it still waits for a clear way, and for how long it
         * had none.
         */
        private Vector goal;
        private Vector nearest;
        private int wait;
        private int blocked;
        /** Sent after somebody: ticks it hasn't seen them, and which way round it goes then. */
        private int unseen;
        private int way = 1;
        private boolean told;

        /** It comes from somewhere at this speed (blocks a tick), and speeds up from there. */
        void comesAt(double speed) {
            pace = speed;
        }

        /** True while something in its way holds it up. */
        boolean hindered() {
            return blocked > 0;
        }

        /** True once, when it turns out that it can't get where it was sent. */
        boolean stuck() {
            boolean now = blocked > STUCK_TICKS && !told;
            told |= now;
            return now;
        }

        private void remember(Vector owner) {
            if (trail.isEmpty() || trail.getFirst().distanceSquared(owner) >= TRAIL_STEP * TRAIL_STEP) {
                trail.addFirst(owner);
                if (trail.size() > TRAIL) {
                    trail.removeLast();
                }
            }
        }
    }

    /**
     * How far from where they stood (blocks, sideways) an owner may go before their resting drone comes closer
     * ({@code near}), and before it takes its place beside them again ({@code side}). Both 0 = it goes along with
     * every step.
     */
    public record Leash(double near, double side) {
    }

    /** Checks the straight line between two points for solid blocks. */
    @FunctionalInterface
    public interface PathCheck {
        boolean clear(Location from, Location to);
    }

    private Flight() {
    }

    /** Where a drone called by {@code owner} appears; a {@code stationary} one stays there. */
    public static Location spawnPoint(Location owner, boolean stationary, Settings settings, PathCheck path) {
        if (stationary) {
            return owner.clone().add(0, settings.hoverHeight(), 0);
        }
        int place = firstFree(owner, owner.getYaw(), owner.getY(), settings, path, PLACES);
        // no room anywhere around them: at their own head, where there surely is
        return place >= 0 ? place(place, owner, owner.getYaw(), owner.getY(), settings) : owner.clone().add(0, EYE_LEVEL - HEAD, 0);
    }

    // ------------------------------------------------------------------ the places beside the owner

    /** How many places beside its owner a drone tries, best first: five around them, the same lower down, overhead. */
    private static final int PLACES = 11;
    private static final int AROUND = 5;
    /** The lower places are this much lower, so that a drone fits under a ceiling two blocks up (blocks). */
    private static final double LOWER = 0.4;

    /**
     * One of the places beside an owner who faces {@code heading} (degrees, as a yaw) on ground at {@code level}: the
     * one of the settings, behind them on that side, straight behind, the other side, behind them on the other side.
     */
    private static Location place(int n, Location owner, double heading, double level, Settings s) {
        double side = s.side(), behind = s.behind(), height = s.height();
        double round = Math.max(Math.hypot(side, behind), CLEARANCE);
        if (n == PLACES - 1) {
            side = behind = 0;
            height = Math.max(height, ABOVE_OWNER + 0.2);
        } else {
            switch (n % AROUND) {
                case 1 -> { side *= 0.6; behind = round; }
                case 2 -> { side = 0; behind = round; }
                case 3 -> side = -side;
                case 4 -> { side *= -0.6; behind = round; }
                default -> { }
            }
            height -= n < AROUND ? 0 : Math.min(LOWER, height);
        }
        double a = Math.toRadians(heading);
        double sin = Math.sin(a), cos = Math.cos(a);
        // facing is (-sin, cos), the right hand (-cos, -sin)
        Location at = owner.clone().add(-cos * side + sin * behind, 0, -sin * side - cos * behind);
        at.setY(level + height);
        return at;
    }

    /** The first of the first {@code count} places with room for a drone and nothing between it and the owner, or -1. */
    private static int firstFree(Location owner, double heading, double level, Settings s, PathCheck path, int count) {
        for (int n = 0; n < count; n++) {
            if (free(n, owner, heading, level, s, path)) {
                return n;
            }
        }
        return -1;
    }

    private static boolean free(int n, Location owner, double heading, double level, Settings s, PathCheck path) {
        Location at = place(n, owner, heading, level, s);
        Location from = owner.clone();
        from.setY(at.getY());
        if (n == PLACES - 1) {
            from.setY(owner.getY() + EYE_LEVEL); // straight up from their eyes
            return path.clear(from, at.clone().add(0, HEAD + HEADROOM, 0));
        }
        return open(from, at, path) && path.clear(at.clone().add(0, HEAD, 0), at.clone().add(0, HEAD + HEADROOM, 0));
    }

    /** True if what players see of a drone fits along this way, and a little beyond it. */
    private static boolean open(Location from, Location to, PathCheck path) {
        Vector way = to.toVector().subtract(from.toVector());
        double length = way.length();
        if (length < 1e-6) {
            return true;
        }
        Location end = to.clone().add(way.multiply(WALL_MARGIN / length));
        return path.clear(from.clone().add(0, HEAD, 0), end.clone().add(0, HEAD, 0))
                && path.clear(from.clone().add(0, UNDERSIDE, 0), end.add(0, UNDERSIDE, 0));
    }

    /** Where the drone should be now; keeps to the place it has while that is as good as any. */
    private static Location goal(Location owner, Settings s, Course course, PathCheck path, boolean look) {
        if (look) {
            int now = course.place;
            boolean fits = now >= 0 && free(now, owner, course.heading, course.level, s, path);
            // looking for a better place needs a few checks, so not every tick; one that is lost is replaced at once
            if (!fits || now > 0 && ++course.looks % 10 == 0) {
                int better = firstFree(owner, course.heading, course.level, s, path, fits ? now : PLACES);
                course.place = better >= 0 ? better : fits ? now : -1;
            }
        }
        if (course.place >= 0) {
            return place(course.place, owner, course.heading, course.level, s);
        }
        // no room around them (they crawl through a hole): where they came from, there is always room for a head
        for (Vector was : course.trail) {
            if (was.distanceSquared(owner.toVector()) >= TRAIL_GAP * TRAIL_GAP) {
                return new Location(owner.getWorld(), was.getX(), was.getY() + CRAWL_LEVEL - HEAD, was.getZ());
            }
        }
        return null;
    }

    /**
     * Where a drone at {@code drone} is one tick later while it keeps its owner company.
     *
     * @param grounded whether the owner stands on something
     */
    public static Location follow(Location drone, Location owner, boolean grounded, Leash leash, Settings settings,
                                  Course course, PathCheck path) {
        if (!Worlds.same(drone, owner)) {
            return drone.clone();
        }
        Vector ownerNow = owner.toVector();
        double ownerMoved = 0;
        boolean walks = false;
        boolean first = course.ownerWas == null;
        if (first) {
            course.heading = course.faces = owner.getYaw();
            course.ground = course.level = owner.getY();
        } else {
            ownerMoved = ownerNow.distance(course.ownerWas);
            walks = Math.hypot(ownerNow.getX() - course.ownerWas.getX(), ownerNow.getZ() - course.ownerWas.getZ()) > STEP;
            level(owner.getY(), grounded, course);
        }
        Vector walked = first ? new Vector() : ownerNow.clone().subtract(course.ownerWas);
        course.ownerWas = ownerNow;
        course.remember(ownerNow);
        course.still = ownerMoved > 0 ? 0 : course.still + 1;
        course.stood = walks ? 0 : course.stood + 1;

        if (course.restsFor != null) {
            Location rest = rest(drone, owner, walked, ownerMoved, leash, settings, course, path);
            if (rest != null) {
                if (course.trails) { // it comes to them: it looks at them, and still does when it rests again
                    course.faces = facing(rest, owner).getYaw();
                    rest.setPitch(0);
                }
                rest.setYaw((float) course.faces);
                return rest;
            }
            course.restsFor = null;
            course.trails = false;
            course.faces = course.heading = owner.getYaw();
        } else if (!first) {
            if (walks) {
                course.faces = owner.getYaw();
            }
            double turn = Math.IEEEremainder(course.faces - course.heading, 360);
            course.heading += Math.abs(turn) < 0.5 ? turn : clamp(turn * settings.smoothing(), SWING);
        }
        course.pace += SET_OUT;

        // someone may build where a resting drone is: look now and then, too
        Location goal = goal(owner, settings, course, path, first || course.still < RESTING || course.still % RESTING == 0);
        Location next = goal == null ? drone.clone() : goal;
        Vector way = next.toVector().subtract(drone.toVector());
        double gap = way.length();
        if (gap > THERE) {
            next = fly(drone, next, way, gap, ownerMoved, owner, settings, course, path);
        } else if (leash.near() + leash.side() > 0 && course.stood >= SETTLE_TICKS && (grounded || course.hovering >= HOVER_TICKS)) {
            course.restsFor = ownerNow.clone().setY(course.ground);
            course.pace = 0;
        }
        next.setWorld(drone.getWorld());
        next.setYaw((float) course.faces);
        next.setPitch(walks || first ? owner.getPitch() : drone.getPitch());
        return next;
    }

    /**
     * Where a drone is one tick later while it rests, or comes a little closer by the shortest way. Null if it has to
     * take its place beside its owner: they went far from where they stood, or something is in between.
     */
    private static Location rest(Location drone, Location owner, Vector walked, double ownerMoved, Leash leash,
                                 Settings settings, Course course, PathCheck path) {
        Vector stood = course.restsFor;
        double gone = Math.hypot(owner.getX() - stood.getX(), owner.getZ() - stood.getZ());
        if (gone > Math.max(leash.near(), leash.side())) {
            return null;
        }
        course.trails |= gone > leash.near() || Math.abs(course.ground - stood.getY()) > RISE;
        Location next = drone.clone();
        // aside means to the side of their way it is on, so that they don't push it along in front of them
        double way = Math.atan2(walked.getZ(), walked.getX());
        double off = walked.getX() * (drone.getZ() - owner.getZ()) - walked.getZ() * (drone.getX() - owner.getX());
        if (slideAround(next, owner, way + (off < 0 ? -Math.PI / 2 : Math.PI / 2))) {
            if (!open(drone, next, path)) {
                return null;
            }
        } else if (course.trails) {
            double away = Math.hypot(drone.getX() - owner.getX(), drone.getZ() - owner.getZ());
            double round = Math.max(Math.hypot(settings.side(), settings.behind()), CLEARANCE);
            double share = away > round ? round / away : 1;
            Location goal = drone.clone();
            goal.setX(owner.getX() + (drone.getX() - owner.getX()) * share);
            goal.setZ(owner.getZ() + (drone.getZ() - owner.getZ()) * share);
            goal.setY(course.level + settings.height());
            if (!open(drone, goal, path)
                    || !path.clear(goal.clone().add(0, HEAD, 0), goal.clone().add(0, HEAD + HEADROOM, 0))) {
                return null;
            }
            double gap = goal.distance(drone);
            if (gap > THERE) {
                double step = Math.min(gap, Math.min(Math.max(gap * settings.smoothing() * TRAILING, gap - MAX_LAG),
                        settings.catchUp() + ownerMoved));
                course.pace = step = Math.min(step, Math.max(course.pace + SET_OUT, gap - MAX_LAG));
                next.add(goal.toVector().subtract(drone.toVector()).multiply(step / gap));
            } else {
                course.pace = 0;
                if (course.stood >= SETTLE_TICKS) {
                    course.restsFor = owner.toVector().setY(course.ground);
                    course.trails = false;
                }
            }
        }
        if (course.still == 0 || course.still % RESTING == 0) {
            Location eyes = owner.clone().add(0, EYE_LEVEL, 0);
            if (!path.clear(eyes, next.clone().add(0, HEAD, 0)) || !path.clear(eyes, next.clone().add(0, UNDERSIDE, 0))) {
                return null;
            }
        }
        return next;
    }

    /** One tick of the way to {@code goal}: straight there, along whatever is in the way, or in the end past it. */
    private static Location fly(Location drone, Location goal, Vector way, double gap, double ownerMoved, Location owner,
                                Settings settings, Course course, PathCheck path) {
        double step = Math.min(gap, Math.min(Math.max(gap * settings.smoothing(), gap - MAX_LAG), settings.catchUp() + ownerMoved));
        step = Math.min(step, Math.max(course.pace, gap - MAX_LAG));
        Vector move = way.multiply(step / gap);
        if (open(drone, goal, path)) {
            course.lost = 0;
            Location next = drone.clone().add(move);
            Location around = next.clone();
            if (step < gap && slideAround(around, owner, Math.atan2(goal.getZ() - owner.getZ(), goal.getX() - owner.getX()))
                    && open(drone, around, path)) {
                return around;
            }
            return next;
        }
        if (++course.lost > LOST_TICKS || gap > LOST_DISTANCE) {
            course.lost = 0;
            return goal.clone(); // shut in, or left behind: it is beside its owner again
        }
        for (Vector part : new Vector[] {move, new Vector(move.getX(), 0, move.getZ()), new Vector(0, move.getY(), 0),
                new Vector(move.getX(), 0, 0), new Vector(0, 0, move.getZ())}) {
            Location next = drone.clone().add(part);
            if (part.lengthSquared() > 1e-4 && open(drone, next, path)) {
                return next;
            }
        }
        return drone.clone();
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

    /**
     * Moves a point inside the owner's body out to its edge, and on around them towards the drone's spot. False if the
     * point isn't inside them.
     */
    private static boolean slideAround(Location at, Location owner, double spotAngle) {
        double dx = at.getX() - owner.getX(), dy = at.getY() - owner.getY(), dz = at.getZ() - owner.getZ();
        if (dy <= -BELOW_OWNER || dy >= ABOVE_OWNER || dx * dx + dz * dz >= CLEARANCE * CLEARANCE) {
            return false;
        }
        double angle = Math.atan2(dz, dx);
        angle += clamp(Math.IEEEremainder(spotAngle - angle, 2 * Math.PI), SLIDE);
        at.setX(owner.getX() + Math.cos(angle) * CLEARANCE);
        at.setZ(owner.getZ() + Math.sin(angle) * CLEARANCE);
        return true;
    }

    /**
     * Where a drone at {@code drone} is one tick later while it is sent after a live target in the same world: it flies
     * to {@code distance} blocks from them, on the side it is on, and goes along with every step of theirs to stay that
     * far away. Where it doesn't see them it looks for a place from where it does.
     *
     * @param speed the most it flies (blocks a tick), here and below
     */
    public static Location pursue(Location drone, LivingEntity target, double distance, Settings settings, double speed, Course course,
                                  PathCheck path) {
        Location feet = target.getLocation();
        if (!Worlds.same(drone, feet)) {
            return drone.clone();
        }
        Location middle = Aim.point(target);
        double height = settings.above();
        // under a low ceiling it stays lower
        for (int n = 0; n < 2 && !path.clear(middle, new Location(feet.getWorld(), middle.getX(),
                Math.max(middle.getY(), feet.getY() + height + HEAD + HEADROOM), middle.getZ())); n++) {
            height /= 3;
        }
        double round = Math.sqrt(Math.max(1, distance * distance - height * height));
        double dx = drone.getX() - feet.getX(), dz = drone.getZ() - feet.getZ(), away = Math.hypot(dx, dz);
        boolean seen = path.clear(drone.clone().add(0, HEAD, 0), middle);
        boolean near = away > round * 0.7 && away < round * 1.15 && Math.abs(drone.getY() - feet.getY() - height) < ABOVE_OWNER;
        course.unseen = seen ? 0 : course.unseen + 1;
        double angle = away < 1e-6 ? 0 : Math.atan2(dz, dx);
        if (near && course.unseen > UNSEEN_TICKS) { // something is in between: around them until it isn't
            angle += course.way * LEAD;
        }
        Location goal = feet.clone().add(Math.cos(angle) * round, 0, Math.sin(angle) * round);
        goal.setY(level(drone, target, feet.getY() + height));
        if (near && seen) {
            course.blocked = 0;
            return along(drone, goal, settings, speed, path);
        }
        boolean fine = seen && away < round * 1.5;
        int blocked = course.blocked;
        Location next = travel(drone, goal, settings, speed, course, path);
        if (fine) {
            course.blocked = 0; // near enough to do its work, whatever keeps it from its place
        } else if (course.unseen > UNSEEN_TICKS && course.blocked > blocked) {
            course.way = -course.way;
        }
        return next;
    }

    /** The height to fly at over somebody it was sent to: while they jump, it stays as high as it is. */
    private static double level(Location drone, LivingEntity to, double wanted) {
        return to.isOnGround() ? wanted : wanted + clamp(drone.getY() - wanted, JUMP);
    }

    /**
     * One tick of going along with somebody it is near already. The further it is behind, the faster it goes, so it sets
     * out and stops gently; something in its way only holds it up.
     */
    private static Location along(Location drone, Location goal, Settings settings, double speed, PathCheck path) {
        double gap = drone.distance(goal);
        if (gap <= THERE) {
            return drone.clone();
        }
        Location next = towards(drone, goal.getX(), goal.getY(), goal.getZ(), Math.min(speed, gap * settings.smoothing()));
        if (fits(drone, next, path)) {
            return next;
        }
        Vector move = next.toVector().subtract(drone.toVector());
        for (Vector part : new Vector[] {new Vector(move.getX(), 0, move.getZ()), new Vector(move.getX(), 0, 0),
                new Vector(0, 0, move.getZ()), new Vector(0, move.getY(), 0)}) {
            Location aside = drone.clone().add(part);
            if (part.lengthSquared() > 1e-4 && fits(drone, aside, path)) {
                return aside;
            }
        }
        return drone.clone();
    }

    /** Where a drone is one tick later while it keeps by the side of somebody it was sent to. */
    public static Location escort(Location drone, LivingEntity to, Settings settings, double speed, Course course, PathCheck path) {
        Location feet = to.getLocation();
        if (!Worlds.same(drone, feet)) {
            return drone.clone();
        }
        Location goal = beside(drone, feet, settings);
        double away = Math.hypot(drone.getX() - feet.getX(), drone.getZ() - feet.getZ());
        double beside = Math.hypot(goal.getX() - feet.getX(), goal.getZ() - feet.getZ());
        goal.setY(level(drone, to, goal.getY()));
        if (away > beside + 0.8 || Math.abs(goal.getY() - drone.getY()) >= 1) {
            return travel(drone, goal, settings, speed, course, path);
        }
        if (away >= CLEARANCE && away < beside) { // they came closer: it only makes way when they walk into it
            goal.setX(drone.getX());
            goal.setZ(drone.getZ());
        }
        course.blocked = 0;
        return along(drone, goal, settings, speed, path);
    }

    /** Where a drone is one tick later on its way to a place, where it stays. */
    public static Location station(Location drone, Location post, Settings settings, double speed, Course course, PathCheck path) {
        return Worlds.same(drone, post) ? travel(drone, post, settings, speed, course, path) : drone.clone();
    }

    /**
     * One tick of the way to a place: straight there, over what is in the way, or along it. When it gets no nearer for
     * a while ({@link Course#stuck}) it stays at the nearest place it found, until the goal is another one.
     */
    private static Location travel(Location drone, Location goal, Settings settings, double speed, Course course, PathCheck path) {
        if (course.goal == null || course.goal.distanceSquared(goal.toVector()) > NEW_GOAL * NEW_GOAL) {
            course.goal = goal.toVector();
            course.nearest = null;
            course.wait = 0;
            if (course.blocked > STUCK_TICKS) {
                course.blocked = 0;
            }
        }
        double gap = drone.distance(goal);
        if (course.nearest == null || gap < course.nearest.distance(goal.toVector()) - 0.05) {
            course.nearest = drone.toVector();
        }
        Location to = goal;
        if (course.blocked > STUCK_TICKS) {
            to = course.nearest.toLocation(drone.getWorld());
            gap = drone.distance(to);
        }
        if (gap <= THERE) {
            return drone.clone();
        }
        if (course.wait > 0) {
            course.wait--;
            return drone.clone();
        }
        double step = Math.min(speed, Math.max(0.05, gap * settings.smoothing()));
        Location next = towards(drone, to.getX(), to.getY(), to.getZ(), step);
        if (fits(drone, next, path)) {
            if (course.blocked <= STUCK_TICKS) {
                course.blocked = Math.max(0, course.blocked - 1);
            }
            return next;
        }
        if (course.blocked > STUCK_TICKS) {
            return drone.clone();
        }
        course.blocked++;
        double top = goal.getY() + CLIMB;
        if (drone.getY() < top) {
            Location up = towards(drone, drone.getX(), top, drone.getZ(), speed);
            if (fits(drone, up, path)) {
                return up;
            }
        }
        Vector move = next.toVector().subtract(drone.toVector());
        for (Vector part : new Vector[] {new Vector(move.getX(), 0, move.getZ()), new Vector(move.getX(), 0, 0),
                new Vector(0, 0, move.getZ()), new Vector(0, move.getY(), 0)}) {
            Location along = drone.clone().add(part);
            if (part.lengthSquared() > 1e-4 && fits(drone, along, path)) {
                return along;
            }
        }
        course.wait = WAIT_TICKS;
        course.blocked += WAIT_TICKS;
        return drone.clone();
    }

    /**
     * Where a drone hovers that is sent to a point on a block: over the ground, in front of a wall or under a ceiling.
     *
     * @param face the way the block's side there looks
     * @param height how far over the ground it is (blocks), the same as over its owner's feet; lower where there is no room
     */
    public static Location post(Location point, Vector face, double height, PathCheck path) {
        boolean ground = face.getY() > 0.5, ceiling = face.getY() < -0.5;
        double[] heights = ground ? new double[] {height, Math.min(height, LOW_POST - HEAD), 0.3, 0.05}
                : ceiling ? new double[] {-HEAD - 0.6, -HEAD - 0.3}
                : new double[] {OVER_POINT - HEAD, -HEAD, -HEAD / 2, 0, LOW_POST - HEAD};
        Location from = point.clone().add(face.clone().multiply(0.2));
        Location out = ground || ceiling ? point : point.clone().add(face.clone().multiply(0.8));
        for (double up : heights) {
            Location at = out.clone().add(0, up, 0);
            if (path.clear(from, at.clone().add(0, HEAD, 0))
                    && path.clear(at.clone().add(0, UNDERSIDE, 0), at.clone().add(0, HEAD + HEADROOM, 0))) {
                return at;
            }
        }
        return out.clone().add(0, heights[0], 0);
    }

    /** The place beside somebody on the side the drone is on. */
    private static Location beside(Location drone, Location feet, Settings settings) {
        double dx = drone.getX() - feet.getX(), dz = drone.getZ() - feet.getZ(), away = Math.hypot(dx, dz);
        double round = Math.max(CLEARANCE, Math.hypot(settings.side(), settings.behind()));
        double share = away < 1e-6 ? 0 : round / away;
        return feet.clone().add(away < 1e-6 ? round : dx * share, settings.height(), dz * share);
    }

    /**
     * Where a drone at {@code drone} is one tick later while it hurries to somebody's side: straight there, or over
     * what is in the way.
     */
    public static Location rush(Location drone, LivingEntity to, Settings settings, double speed, PathCheck path) {
        Location feet = to.getLocation();
        if (!Worlds.same(drone, feet)) {
            return drone.clone();
        }
        double dx = drone.getX() - feet.getX(), dz = drone.getZ() - feet.getZ();
        double away = Math.hypot(dx, dz), beside = Math.max(CLEARANCE, Math.hypot(settings.side(), settings.behind()));
        double share = away < 1e-6 ? 0 : Math.min(1, beside / away);
        double height = feet.getY() + settings.height();
        Location next = towards(drone, feet.getX() + dx * share, height, feet.getZ() + dz * share, speed);
        if (fits(drone, next, path)) {
            return next;
        }
        Location up = towards(drone, drone.getX(), height + CLIMB, drone.getZ(), speed);
        return fits(drone, up, path) ? up : drone.clone();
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

    /** The yaw a tick later of a drone that turns from {@code from} to {@code to} (degrees). */
    public static float turned(float from, float to) {
        float turn = (float) Math.IEEEremainder(to - from, 360);
        return Math.abs(turn) < 2 ? to : from + (float) clamp(turn * TURN_SHARE, TURN);
    }

    private static double clamp(double v, double most) {
        return Math.max(-most, Math.min(most, v));
    }
}
