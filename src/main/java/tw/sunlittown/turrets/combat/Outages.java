package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.store.TurretRegistry;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Turrets a pulse has shut down. Nothing of it is saved, and what the owner has set stays as it is: when the power is
 * back, or after a restart of the server, the turret is on or off as before. Main thread only.
 */
public final class Outages {

    private static final int SPARK_TICKS = 12;

    private final Platform platform;
    private final TurretRegistry turrets;
    private final RuntimeTable runtimes;
    private final GameClock clock;
    /** The tick each turret comes back on. */
    private final Map<UUID, Long> until = new HashMap<>();
    /** Told where a turret loses its power (false) or gets it back. */
    private BiConsumer<Location, Boolean> power = (at, on) -> { };

    public Outages(Platform platform, TurretRegistry turrets, RuntimeTable runtimes, GameClock clock) {
        this.platform = platform;
        this.turrets = turrets;
        this.runtimes = runtimes;
        this.clock = clock;
    }

    public void onPower(BiConsumer<Location, Boolean> power) {
        this.power = power;
    }

    /**
     * Shuts a turret down for {@code ticks}, or turns it off for good (0: its owner has to turn it on again). False if it
     * was off anyway.
     */
    public boolean shutDown(Turret t, int ticks) {
        boolean ran = t.running();
        if (ticks > 0) {
            until.merge(t.id(), clock.now() + ticks, Math::max);
            t.setJammed(true);
        } else if (t.settings().enabled()) {
            t.settings().setEnabled(false);
            turrets.markDirty();
        }
        UnitRuntime rt = runtimes.find(t.id());
        if (rt != null) {
            rt.lock().clear();
            rt.stopAiming();
        }
        if (ran) {
            power.accept(middle(t), false);
        }
        return ran;
    }

    /** Seconds until the turret has power again, 0 if it has. */
    public int secondsLeft(Turret t) {
        Long end = t.jammed() ? until.get(t.id()) : null;
        return end == null ? 0 : (int) Math.max(1, (end - clock.now() + 19) / 20);
    }

    /** Every tick, before the turrets' turn. */
    public void tick() {
        if (until.isEmpty()) {
            return;
        }
        long now = clock.now();
        until.entrySet().removeIf(e -> {
            Turret t = turrets.byId(e.getKey());
            if (t == null) {
                return true;
            }
            boolean over = now >= e.getValue();
            t.setJammed(!over); // also for one that was read anew meanwhile
            if (over && t.settings().enabled()) {
                power.accept(middle(t), true);
            } else if (!over && now % SPARK_TICKS == 0) {
                platform.visuals().particle(middle(t), "ELECTRIC_SPARK", 2, 0.35);
            }
            return over;
        });
    }

    public void clear() {
        for (UUID id : until.keySet()) {
            Turret t = turrets.byId(id);
            if (t != null) {
                t.setJammed(false);
            }
        }
        until.clear();
    }

    private Location middle(Turret t) {
        return platform.worlds().muzzle(t.pos(), 0.9);
    }
}
