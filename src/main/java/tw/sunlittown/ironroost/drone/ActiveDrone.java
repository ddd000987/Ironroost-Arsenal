package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;

/**
 * A drone out in the world (plan 6.2): its body, how it flies (following, parked, pursuing a target) and whether
 * its owner aims it by hand. Never saved; a new one, with a new generation, is made every time the drone is
 * summoned or moved to another world, so anything still tied to the old one (its lock, a shot in flight) sees that
 * its source is gone. Main thread only.
 */
public final class ActiveDrone {

    public enum Mode { FOLLOW, PARK, PURSUE }

    private final Drone drone;
    private final long generation;
    private DroneBodies.Body body;
    private Mode mode = Mode.FOLLOW;
    private boolean manual;
    private Location waypoint;
    private Location summonedAt;
    private long lastHitTick = Long.MIN_VALUE;
    private boolean dying;
    private long nextRegen = Long.MIN_VALUE;
    private long shieldReady = Long.MIN_VALUE;
    private int healthWarned = 101;
    private int ammoWarned = 101;

    ActiveDrone(Drone drone, long generation, DroneBodies.Body body) {
        this.drone = drone;
        this.generation = generation;
        this.body = body;
        this.summonedAt = body.location();
    }

    public Drone drone() { return drone; }
    public long generation() { return generation; }
    public DroneBodies.Body body() { return body; }
    void setBody(DroneBodies.Body b) { this.body = b; }
    public Mode mode() { return mode; }
    void setMode(Mode m) { this.mode = m; waypoint = null; }
    /** True while the owner aims it by hand (it shoots nothing but the target they picked). */
    public boolean manual() { return manual; }
    void setManual(boolean b) { this.manual = b; }
    Location waypoint() { return waypoint; }
    void setWaypoint(Location w) { this.waypoint = w; }
    Location summonedAt() { return summonedAt; }
    long lastHitTick() { return lastHitTick; }
    void setLastHitTick(long t) { lastHitTick = t; }
    long nextRegen() { return nextRegen; }
    void setNextRegen(long t) { nextRegen = t; }
    /** The tick from which a shield may take part of a hit again. */
    long shieldReady() { return shieldReady; }
    void setShieldReady(long t) { shieldReady = t; }
    boolean dying() { return dying; }
    /** The lowest health and ammo warning (percent) told since it was last above it (101 = none yet). */
    int healthWarned() { return healthWarned; }
    void setHealthWarned(int p) { healthWarned = p; }
    int ammoWarned() { return ammoWarned; }
    void setAmmoWarned(int p) { ammoWarned = p; }
    void setDying() { dying = true; }
}
