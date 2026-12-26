package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/**
 * A drone out in the world: its body, and what its owner told it to do (follow them, stay in a place,
 * pursue one target, come back). Never saved; a new one, with a new generation, is made every time the drone is
 * summoned or moved to another world, so anything still tied to the old one (its lock, a shot in flight) sees that
 * its source is gone. Main thread only.
 */
public final class ActiveDrone {

    /**
     * {@code PURSUE}: locked onto {@link #chosen()}, near whom it stays and for whom alone it works. {@code RETURN}: on
     * its way back to its owner, whom it follows again once it is there. {@code MANUAL}: its owner flies it by hand
     * ({@link DronePilots}).
     */
    public enum Mode { FOLLOW, PARK, PURSUE, RETURN, MANUAL }

    /** It got nearer when the distance shrank by this much; a jump this big in one tick is a teleport (blocks). */
    private static final double NEARER = 0.5, JUMP = 4;

    private final Drone drone;
    private final long generation;
    private DroneBodies.Body body;
    private Mode mode = Mode.FOLLOW;
    private LivingEntity chosen;
    private Location post;
    private Location spot;
    private long there;
    /** On its way to somebody: the distance now and the least so far (blocks), and the ticks since it last got nearer. */
    private double gap;
    private double least;
    private int behind;
    private Flight.Course course = new Flight.Course();
    private Location summonedAt;
    private long lastHitTick = Long.MIN_VALUE;
    private long tellAgainAt = Long.MIN_VALUE;
    private boolean dying;
    private long dazedUntil = Long.MIN_VALUE;
    /** When it has power again; {@link #UNTIL_TURNED_ON}, or in the past for one that has. */
    private long downUntil = Long.MIN_VALUE;
    private Location ground;
    private double falls;
    private LivingEntity facing;
    private boolean aimed;
    private int healthWarned = 101;
    private int ammoWarned = 101;

    ActiveDrone(Drone drone, long generation, DroneBodies.Body body) {
        this.drone = drone;
        this.generation = generation;
        this.body = body;
        this.summonedAt = body.location();
        caughtUp();
    }

    public Drone drone() { return drone; }
    public long generation() { return generation; }
    public DroneBodies.Body body() { return body; }
    void setBody(DroneBodies.Body b) { this.body = b; }
    public Mode mode() { return mode; }
    /** A new order; whom or where to, if any, is forgotten. */
    void setMode(Mode m) { this.mode = m; chosen = null; post = null; spot = null; course = new Flight.Course(); caughtUp(); }
    void pursue(LivingEntity target) { setMode(Mode.PURSUE); chosen = target; }
    /** Its pilot, who flies it by hand, locks its missiles onto somebody, or onto nobody (null). */
    void choose(LivingEntity target) { chosen = target; }
    /** Parks it at a place it flies to first, or where it is (null). */
    void park(Location at) { setMode(Mode.PARK); post = at; }
    /** Parks it at {@code at}, for its owner's click on {@code spot}. */
    void park(Location at, Location spot) { park(at); this.spot = spot; there = Long.MAX_VALUE; }
    /** Where its owner's mark for that click is to be, or null once it has been there for {@code ticks}. */
    Location spot(long now, int ticks) {
        if (spot != null && there == Long.MAX_VALUE && body.location().distanceSquared(post) < 1) {
            there = now;
        }
        if (spot != null && there != Long.MAX_VALUE && now - there > ticks) {
            spot = null;
        }
        return spot;
    }
    /** The target its owner locked it onto, or null while it isn't. */
    public LivingEntity chosen() { return chosen; }
    /** Where a parked drone was sent, or null if it was parked where it was. */
    Location post() { return post; }
    /** It is near enough to whom it flies to. */
    void caughtUp() {
        least = gap = Double.MAX_VALUE;
        behind = 0;
    }
    /** One tick of flying after somebody {@code now} blocks away: for how many ticks it hasn't got any nearer. */
    int behind(double now) {
        if (now < least - NEARER || Math.abs(now - gap) > JUMP) {
            least = now;
            behind = 0;
        } else {
            behind++;
        }
        gap = now;
        return behind;
    }
    /** It finds its way anew, with the same order. */
    void newCourse() { course = new Flight.Course(); }
    Flight.Course course() { return course; }
    Location summonedAt() { return summonedAt; }
    long lastHitTick() { return lastHitTick; }
    void setLastHitTick(long t) { lastHitTick = t; }
    /** From when on its owner is told again that it was hit. */
    long tellAgainAt() { return tellAgainAt; }
    void setTellAgainAt(long t) { tellAgainAt = t; }
    /** The target it is about to shoot, or null: of several locked ones it turns to this one. */
    LivingEntity facing() { return facing; }
    /** True once it has pointed at {@link #facing()}; from then on it only follows it. */
    boolean aimed() { return aimed; }
    void setFacing(LivingEntity target, boolean aimed) { this.facing = target; this.aimed = aimed; }
    /** Until this tick it aims at nothing. */
    long dazedUntil() { return dazedUntil; }
    void setDazedUntil(long t) { dazedUntil = t; }
    /** Without power until its owner turns it on. */
    static final long UNTIL_TURNED_ON = Long.MAX_VALUE;
    /** True while it has no power: it lies on the ground and does nothing ({@link DroneOutages}). */
    public boolean down() { return downUntil != Long.MIN_VALUE; }
    long downUntil() { return downUntil; }
    void setDownUntil(long t) { downUntil = t; ground = null; falls = 0; }
    void setPower() { downUntil = Long.MIN_VALUE; }
    /** Where it lands, or null if there is nothing below it. */
    Location ground() { return ground; }
    void setGround(Location at) { ground = at; }
    /** How fast it falls (blocks a tick). */
    double falls() { return falls; }
    void setFalls(double speed) { falls = speed; }
    boolean dying() { return dying; }
    /** The lowest health and ammo warning (percent) told since it was last above it (101 = none yet). */
    int healthWarned() { return healthWarned; }
    void setHealthWarned(int p) { healthWarned = p; }
    int ammoWarned() { return ammoWarned; }
    void setAmmoWarned(int p) { ammoWarned = p; }
    void setDying() { dying = true; }
}
