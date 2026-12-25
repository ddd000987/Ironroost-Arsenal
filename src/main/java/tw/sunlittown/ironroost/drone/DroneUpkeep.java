package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.weapon.ResolvedStats;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Once a second for every player: a failed load is tried again, drones heal, smoke when nearly broken, and warn their owner.
 */
final class DroneUpkeep {

    static final double LOW_HEALTH_SMOKE_RATIO = 0.25;
    static final String LOW_HEALTH_SMOKE_PARTICLE = "SMOKE";
    static final int LOW_HEALTH_SMOKE_COUNT = 2;
    static final double LOW_HEALTH_SMOKE_SPREAD = 0.15;

    private final DronesCore core;

    DroneUpkeep(DronesCore core) {
        this.core = core;
    }

    /** Once a second: loads that failed are tried again, drones heal. */
    void tick() {
        long now = core.platform().nowMillis();
        for (PlayerDrones s : new ArrayList<>(core.players())) {
            try {
                if (!s.ready() && !s.loading() && core.leases().ready(s.player()) && now >= s.nextLoad()) {
                    core.sessions().load(s);
                }
                if (s.ready()) {
                    core.refreshGroup(s);
                }
                ActiveDrone a = s.active();
                for (Drone d : s.drones()) {
                    regenerate(s, d, a != null && a.drone() == d ? a : null);
                }
                if (a != null) {
                    warn(s, a);
                    lowHealthSmoke(s, a);
                }
            } catch (RuntimeException e) {
                core.platform().logger().warning("Error in the drone upkeep of " + s.name() + ": " + e);
            }
        }
    }

    /** Health a drone gets back: out and with nothing to do, or, faster, in its bay. {@code a}: its body, or null. */
    private void regenerate(PlayerDrones s, Drone d, ActiveDrone a) {
        DroneType type = core.type(d.typeId());
        if (type == null || d.damageTaken() <= 0) {
            d.setNextRegen(Long.MIN_VALUE);
            return;
        }
        var regen = type.def().settings().getConfigurationSection("regen");
        ResolvedStats stats = core.stats(s, d);
        Map<String, Double> extra = stats == null ? Map.of() : stats.values().extra();
        // a level's own regen-amount and regen-seconds come first
        double amount = extra.containsKey("regen-amount") ? extra.get("regen-amount") : regen == null ? 0 : regen.getDouble("amount", 0);
        double every = extra.containsKey("regen-seconds") ? extra.get("regen-seconds")
                : regen == null ? 0 : regen.getDouble("every-seconds", 0);
        if (a == null) {
            every /= core.settings().loose().storedRegen();
        }
        if (!(amount > 0) || !(every > 0) || Double.isInfinite(every)) {
            return;
        }
        long now = core.clock().now();
        long step = Math.max(20, Math.round(every * 20));
        if (d.nextRegen() == Long.MIN_VALUE || d.nextRegen() > now + step) {
            d.setNextRegen(now + step);
            return;
        }
        if (now < d.nextRegen()) {
            return;
        }
        d.setNextRegen(now + step);
        UnitRuntime rt = a == null ? null : core.runtimes().find(d.id());
        if (rt != null && !rt.lock().isEmpty()) {
            return; // only while it has nothing to shoot
        }
        d.setDamageTaken(d.damageTaken() - amount); // never below 0, so never above the maximum
    }

    private void lowHealthSmoke(PlayerDrones s, ActiveDrone a) {
        if (a.dying() || !a.body().valid()) {
            return;
        }
        Drone d = a.drone();
        if (d.damageTaken() <= 0) {
            return;
        }
        double max = core.maxHealth(s, d);
        double health = d.health(max);
        if (health > 0 && health < max * LOW_HEALTH_SMOKE_RATIO) {
            Location at = a.body().middle();
            if (at != null) {
                core.platform().visuals().particle(at, LOW_HEALTH_SMOKE_PARTICLE, LOW_HEALTH_SMOKE_COUNT, LOW_HEALTH_SMOKE_SPREAD);
            }
        }
    }

    /** Low health and low ammo warnings: each percentage once, until the drone is above it again. */
    private void warn(PlayerDrones s, ActiveDrone a) {
        Player p = core.platform().player(s.player());
        if (p == null || a.dying()) {
            return;
        }
        Drone d = a.drone();
        double max = core.maxHealth(s, d);
        int health = (int) Math.floor(100 * d.health(max) / max);
        int warnedH = threshold(core.settings().players().healthWarnings(), health);
        if (warnedH < a.healthWarned()) {
            core.lang().send(p, "drone.low-health", "type", core.typeName(core.type(d.typeId())), "percent", health);
        }
        a.setHealthWarned(warnedH);
        if (!core.usesAmmo(p, d)) {
            return;
        }
        long cap = Math.max(1, core.capacity(s, d));
        int ammo = (int) Math.floor(100.0 * Math.min(cap, d.ammo().total()) / cap);
        int warnedA = threshold(core.settings().players().ammoWarnings(), ammo);
        if (warnedA < a.ammoWarned()) {
            core.lang().send(p, ammo <= 0 ? "drone.out-of-ammo" : "drone.low-ammo", "type", core.typeName(core.type(d.typeId())), "percent", ammo);
        }
        a.setAmmoWarned(warnedA);
    }

    /** The lowest warning percentage at or above {@code now} (101 when it is above every one). */
    static int threshold(List<Integer> warnings, int now) {
        int out = 101;
        for (int w : warnings) {
            if (now <= w) {
                out = Math.min(out, w);
            }
        }
        return out;
    }
}
