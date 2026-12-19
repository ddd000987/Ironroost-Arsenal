package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * config.yml {@code drones:}: how drones behave on this server. Each server may set these on its own (they are not
 * part of the settings fingerprint servers compare); a server with {@code enabled: false} keeps every player's drone
 * data as it is and only refuses to summon drones (plan X06).
 *
 * @param worlds           worlds drones may be out in; empty means every world
 * @param resumeOnJoin     a drone that was out when its owner left comes back where they arrive, once their data is in
 * @param hitCooldownTicks ticks between two hits on the same drone that count (0 = every hit counts)
 * @param pursuitRings     the rings of points around a target that a pursuing drone flies between
 */
public record DroneSettings(boolean enabled, Set<String> worlds, boolean resumeOnJoin, int hitCooldownTicks,
                            String controllerMaterial, double controllerReach, Map<String, Integer> controllerWear,
                            List<Ring> pursuitRings) {

    /** {@code points} points on a circle of {@code radius} around the target, {@code height} above its feet. */
    public record Ring(int points, double radius, double height) {
    }

    public static final List<Ring> DEFAULT_RINGS = List.of(new Ring(10, 4, 1.2), new Ring(16, 8, 2.9), new Ring(20, 12, 4.8));
    public static final Map<String, Integer> DEFAULT_WEAR = Map.of("select", 2, "clear", 1, "pursue", 5, "mode", 1);
    public static final DroneSettings DEFAULTS = new DroneSettings(true, Set.of(), true, 10, "GOLDEN_AXE", 32,
            DEFAULT_WEAR, DEFAULT_RINGS);

    public DroneSettings {
        worlds = Set.copyOf(worlds);
        controllerWear = Map.copyOf(controllerWear);
        pursuitRings = List.copyOf(pursuitRings);
    }

    /** True if drones may be out in this world. */
    public boolean allows(String world) {
        return worlds.isEmpty() || (world != null && worlds.contains(world.toLowerCase(Locale.ROOT)));
    }

    public int wear(String action) {
        return controllerWear.getOrDefault(action, 0);
    }

    public static DroneSettings read(ConfigurationSection d, List<String> problems) {
        if (d == null) {
            return DEFAULTS;
        }
        Set<String> worlds = new HashSet<>();
        for (String w : d.getStringList("worlds")) {
            if (!w.isBlank()) {
                worlds.add(w.trim().toLowerCase(Locale.ROOT));
            }
        }
        int cooldown = d.getInt("hit-cooldown-ticks", 10);
        if (cooldown < 0) {
            problems.add(ConfigProblems.format("config.yml", "drones.hit-cooldown-ticks", cooldown, "can't be negative; using 0"));
            cooldown = 0;
        }
        double reach = d.getDouble("controller.reach", 32);
        if (!(reach > 0) || reach > 128) {
            problems.add(ConfigProblems.format("config.yml", "drones.controller.reach", reach, "must be above 0 and at most 128; using 32"));
            reach = 32;
        }
        Map<String, Integer> wear = new java.util.HashMap<>(DEFAULT_WEAR);
        ConfigurationSection w = d.getConfigurationSection("controller.durability");
        if (w != null) {
            for (String k : DEFAULT_WEAR.keySet()) {
                wear.put(k, Math.max(0, w.getInt(k, DEFAULT_WEAR.get(k))));
            }
        }
        List<Ring> rings = new ArrayList<>();
        ConfigurationSection r = d.getConfigurationSection("pursuit-rings");
        if (r != null) {
            for (String k : r.getKeys(false)) {
                ConfigurationSection one = r.getConfigurationSection(k);
                if (one == null) {
                    continue;
                }
                int points = one.getInt("points", 0);
                double radius = one.getDouble("radius", 0);
                if (points < 1 || points > 360 || !(radius >= 0) || radius > 64) {
                    problems.add(ConfigProblems.format("config.yml", "drones.pursuit-rings." + k, null,
                            "needs points from 1 to 360 and a radius from 0 to 64; this ring is skipped"));
                    continue;
                }
                rings.add(new Ring(points, radius, one.getDouble("height", 1.5)));
            }
        }
        if (rings.isEmpty()) {
            rings = DEFAULT_RINGS;
        }
        return new DroneSettings(d.getBoolean("enabled", true), worlds, d.getBoolean("resume-on-join", true), cooldown,
                d.getString("controller.material", "GOLDEN_AXE"), reach, wear, rings);
    }
}
