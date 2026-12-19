package tw.sunlittown.ironroost;

import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.platform.Platform;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;

/**
 * The whole plugin without the server, and its one place to start and stop. It owns the shared clock and
 * the turret part ({@link TurretsCore}); the drone part joins here in later milestones. Nothing else
 * schedules repeating work on its own.
 */
public final class IronroostCore {

    /** Plugins Ironroost replaces. Running one of them next to Ironroost would place turrets or drones twice. */
    public static final List<String> REPLACED_PLUGINS = List.of("SunlitTurrets", "BattleDrones");

    private final Platform platform;
    private final GameClock clock = new GameClock();
    private final TurretsCore turrets;
    private Runnable clockTask;
    private boolean running;

    public IronroostCore(Platform platform, RandomGenerator random) {
        this.platform = platform;
        this.turrets = new TurretsCore(platform, random);
    }

    /** Starts everything. Calling it while already running does nothing. */
    public void start() {
        if (running) {
            return;
        }
        clockTask = platform.repeat(clock::advance, 1);
        turrets.start();
        running = true;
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
