package tw.sunlittown.ironroost;

import tw.sunlittown.ironroost.core.GameClock;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.core.UnitPorts;
import tw.sunlittown.ironroost.store.PlayerLeases;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.turret.TurretAdapter;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.platform.Platform;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The whole plugin without the server, and its one place to start and stop. It owns the shared clock and
 * the turret part ({@link TurretsCore}); the drone part joins here in later milestones. Nothing else
 * schedules repeating work on its own. Shared code reaches units of either kind through {@link #units()}.
 */
public final class IronroostCore {

    /** Plugins Ironroost replaces. Running one of them next to Ironroost would place turrets or drones twice. */
    public static final List<String> REPLACED_PLUGINS = List.of("SunlitTurrets", "BattleDrones");

    private final Platform platform;
    private final GameClock clock = new GameClock();
    private final TurretsCore turrets;
    private final UnitPorts units = new UnitPorts();
    private Runnable clockTask;
    private boolean running;

    public IronroostCore(Platform platform, RandomGenerator random) {
        this.platform = platform;
        this.turrets = new TurretsCore(platform, random, clock, false);
        units.register(new TurretAdapter(turrets));
    }

    /**
     * Starts everything. Calling it while already running does nothing. Throws {@link IllegalStateException} with a
     * message for the server owner when the storage can't be used (nothing is left running then).
     */
    public void start() {
        if (running) {
            return;
        }
        clockTask = platform.repeat(clock::advance, 1);
        try {
            turrets.start();
        } catch (RuntimeException e) {
            clockTask.run();
            clockTask = null;
            throw e;
        }
        running = true;
        StorageService storage = turrets.storage();
        storage.leases().addListener(new PlayerLeases.Listener() {
            @Override
            public void stillWaiting(UUID player) {
                Player p = platform.player(player);
                if (p != null) {
                    turrets.lang().send(p, "storage.syncing");
                }
            }

            @Override
            public void lost(UUID player) {
                Player p = platform.player(player);
                if (p != null) {
                    turrets.lang().send(p, "storage.lease-lost");
                }
            }
        });
        for (Player p : platform.onlinePlayers()) {
            storage.leases().joined(p.getUniqueId());
        }
    }

    /** A player joined: in a shared database this server asks for their data lease. */
    public void playerJoined(UUID player) {
        StorageService storage = turrets.storage();
        if (running && storage != null) {
            storage.leases().joined(player);
        }
    }

    /**
     * A player left (or moved to another server): the waiting writes are saved, then their lease is given up. If the
     * database could not be reached meanwhile, the lease is kept until it runs out (the next server waits for it).
     * M07: once players have data of their own, check that their own writes went through, not the whole queue.
     */
    public void playerLeft(UUID player) {
        StorageService storage = turrets.storage();
        if (running && storage != null) {
            storage.leases().left(player, () -> {
                storage.queue().drain(true);
                return !storage.queue().failing();
            });
        }
    }

    /** The storage (null while stopped). */
    public StorageService storage() {
        return turrets.storage();
    }

    /** Stops everything and saves. Calling it while stopped does nothing. */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        turrets.stop();
        if (clockTask != null) {
            clockTask.run();
            clockTask = null;
        }
    }

    public boolean running() {
        return running;
    }

    public GameClock clock() {
        return clock;
    }

    public TurretsCore turrets() {
        return turrets;
    }

    /** Every kind of unit through one contract: turrets now, drones from M07. */
    public UnitPorts units() {
        return units;
    }

    /** The weapons and unit types in use, with every level's numbers worked out (replaced whole on each reload). */
    public UnitCatalog catalog() {
        return turrets.catalog();
    }

    public Platform platform() {
        return platform;
    }

    /** The names from {@code enabledPlugins} that Ironroost replaces (compared without case). */
    public static List<String> replacedPluginsAmong(Collection<String> enabledPlugins) {
        return enabledPlugins.stream()
                .filter(name -> REPLACED_PLUGINS.stream().anyMatch(r -> r.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))))
                .sorted()
                .toList();
    }
}
