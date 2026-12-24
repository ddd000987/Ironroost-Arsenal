package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;
import tw.sunlittown.ironroost.drone.weapon.HomingMissileWeapon;
import tw.sunlittown.ironroost.target.AirThreat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.logging.Logger;

/**
 * Every drone projectile in the air (mortar shells, missiles), moved once a tick by the drone
 * loop (plan 5.1 and 5.3). Each remembers only the unit and generation that fired it: once that drone is put away,
 * destroyed or moved to a new body, its projectiles are dropped before they move again, so nothing lands after its
 * source is gone. There are limits per drone and in all, so a projectile that can't be added isn't launched (and isn't
 * paid for). Main thread only.
 */
public final class DroneProjectiles {

    public static final int MAX_PER_DRONE = 8;
    public static final int MAX_IN_ALL = 512;

    private record Flying(UUID unit, long generation, DroneShot.Projectile projectile) {
    }

    private final List<Flying> live = new ArrayList<>();
    private final Map<UUID, Integer> perUnit = new HashMap<>();

    /** Adds a projectile; false (and nothing added) when the drone or the server already has too many in the air. */
    public boolean launch(UUID unit, long generation, DroneShot.Projectile p) {
        if (live.size() >= MAX_IN_ALL || perUnit.getOrDefault(unit, 0) >= MAX_PER_DRONE) {
            return false;
        }
        live.add(new Flying(unit, generation, p));
        perUnit.merge(unit, 1, Integer::sum);
        return true;
    }

    /** One tick: every projectile whose drone is still out moves; the others, and those that finish, go. */
    public void tick(BiPredicate<UUID, Long> current, Logger log) {
        if (live.isEmpty()) {
            return;
        }
        // a projectile launched while another one lands joins next tick
        List<Flying> now = new ArrayList<>(live);
        for (Flying f : now) {
            boolean done;
            if (!current.test(f.unit(), f.generation())) {
                done = true;
            } else {
                try {
                    done = f.projectile().step();
                } catch (RuntimeException e) {
                    log.warning("Error in a drone projectile: " + e);
                    done = true;
                }
            }
            if (done) {
                remove(f);
            }
        }
    }

    /** Every one of them, for guns that shoot them down. */
    public void each(java.util.function.Consumer<AirThreat> to) {
        for (Flying f : live) {
            to.accept(new Threat(f));
        }
    }

    private final class Threat implements AirThreat {
        private final Flying f;

        Threat(Flying f) {
            this.f = f;
        }

        public Kind kind() {
            return f.projectile() instanceof HomingMissileWeapon.Missile ? Kind.MISSILE : Kind.SHELL;
        }

        public Object key() { return f.projectile(); }
        public UUID owner() { return f.projectile().owner(); }
        public Location at() { return f.projectile().location(); }

        public boolean comesNear(Location place, double radius) {
            Location goal = f.projectile().goal();
            return goal != null && Worlds.same(goal, place) && goal.distanceSquared(place) <= radius * radius
                    || at().distanceSquared(place) <= radius * radius;
        }

        public void shotDown() { remove(f); }
    }

    private void remove(Flying f) {
        if (live.remove(f)) {
            f.projectile().gone();
            perUnit.computeIfPresent(f.unit(), (k, n) -> n <= 1 ? null : n - 1);
        }
    }

    /** Drops every projectile of this drone (put away, destroyed, moved). */
    public void forget(UUID unit) {
        for (Iterator<Flying> it = live.iterator(); it.hasNext(); ) {
            Flying f = it.next();
            if (f.unit().equals(unit)) {
                it.remove();
                f.projectile().gone();
            }
        }
        perUnit.remove(unit);
    }

    /** Drops them all (the plugin stops). */
    public void clear() {
        live.forEach(f -> f.projectile().gone());
        live.clear();
        perUnit.clear();
    }

    public int size() {
        return live.size();
    }

    public int count(UUID unit) {
        return perUnit.getOrDefault(unit, 0);
    }
}
