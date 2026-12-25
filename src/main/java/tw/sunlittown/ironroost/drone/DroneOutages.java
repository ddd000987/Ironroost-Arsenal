package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Drones a pulse has shut down: whole, but without power. Such a drone drops to the ground, lies there and does nothing;
 * it can't be put away or sent anywhere, and still be shot. Then it rises and returns to its owner. Main thread only.
 */
public final class DroneOutages {

    /** From the ground up to the middle of a drone that lies on it (blocks), as one that was put down. */
    private static final double LIES = 0.22;
    private static final double GRAVITY = 0.08, FASTEST = 1.5;
    private static final int LOOK_TICKS = 10, SPARK_TICKS = 12;

    private final DronesCore core;
    /** Told where a drone loses its power (false) or gets it back. */
    private BiConsumer<Location, Boolean> power = (at, on) -> { };

    DroneOutages(DronesCore core) {
        this.core = core;
    }

    public void onPower(BiConsumer<Location, Boolean> power) {
        this.power = power;
    }

    /** Shuts a drone down for {@code ticks}, or until its owner turns it on (0). {@code by} counts as having attacked it. */
    public void shutDown(DroneBodies.Tag tag, Player by, int ticks) {
        ActiveDrone a = core.active(tag.unitId());
        PlayerDrones s = core.ownerOfActive(tag.unitId());
        if (a == null || a.generation() != tag.generation() || a.dying()) {
            return;
        }
        boolean had = !a.down();
        long until = ticks > 0 ? core.clock().now() + ticks : ActiveDrone.UNTIL_TURNED_ON;
        if (!had && until <= a.downUntil()) {
            return;
        }
        if (by != null && !by.getUniqueId().equals(s.player())) {
            core.guard().attacked(s.player(), by);
        }
        core.release(a);
        a.setMode(ActiveDrone.Mode.FOLLOW);
        a.setFacing(null, false);
        core.runtimes().get(a.drone().id(), core.clock().now()).lock().clear();
        core.shields().cut(a);
        a.setDownUntil(until);
        a.body().power(false);
        Player owner = core.platform().player(s.player());
        if (owner != null) {
            core.lang().send(owner, ticks > 0 ? "outage.drone" : "outage.drone-manual", "seconds", (ticks + 19) / 20);
        }
        if (had) {
            power.accept(a.body().middle(), false);
        }
    }

    /** One tick of a drone without power. False if it has power (again). */
    boolean step(PlayerDrones s, ActiveDrone a, long now) {
        if (!a.down()) {
            return false;
        }
        if (a.downUntil() != ActiveDrone.UNTIL_TURNED_ON && now >= a.downUntil()) {
            restart(s, a);
            return false;
        }
        Location at = a.body().location(), middle = a.body().middle();
        if (a.ground() == null || now % LOOK_TICKS == 0) {
            a.setGround(core.platform().droneBodies().floor(middle));
        }
        if (a.ground() != null) {
            double goal = a.ground().getY() + LIES - (middle.getY() - at.getY());
            if (at.getY() - goal > 1e-3) {
                a.setFalls(Math.min(FASTEST, a.falls() + GRAVITY));
                at.setY(Math.max(goal, at.getY() - a.falls()));
                a.body().move(at);
            } else {
                a.setFalls(0);
            }
        }
        a.body().still();
        if (now % SPARK_TICKS == 0) {
            core.platform().visuals().particle(middle, "ELECTRIC_SPARK", 1, 0.2);
        }
        return true;
    }

    private void restart(PlayerDrones s, ActiveDrone a) {
        a.setPower();
        a.body().power(true);
        a.setMode(ActiveDrone.Mode.RETURN);
        power.accept(a.body().middle(), true);
        Player owner = core.platform().player(s.player());
        if (owner != null) {
            core.lang().send(owner, "outage.drone-back");
        }
    }

    /** The owner clicked on it: one that waits for that starts, any other tells how long it takes. False if it has power. */
    boolean clicked(PlayerDrones s, ActiveDrone a, Player p) {
        if (!a.down()) {
            return false;
        }
        if (a.downUntil() == ActiveDrone.UNTIL_TURNED_ON) {
            restart(s, a);
        } else {
            core.tell(p, refusal(a));
        }
        return true;
    }

    /** Why the player's drone can take no orders and not be put away, or null if it can. */
    DronesCore.Answer refusal(ActiveDrone a) {
        if (a == null || !a.down()) {
            return null;
        }
        return a.downUntil() == ActiveDrone.UNTIL_TURNED_ON ? DronesCore.Answer.no("no-power-manual")
                : DronesCore.Answer.no("no-power", "seconds", Math.max(1, (a.downUntil() - core.clock().now() + 19) / 20));
    }

    /** A new body for the same drone: it has no more power than the old one. */
    void carryOver(ActiveDrone old, ActiveDrone fresh) {
        if (old.down()) {
            fresh.setDownUntil(old.downUntil());
            fresh.body().power(false);
        }
    }
}
