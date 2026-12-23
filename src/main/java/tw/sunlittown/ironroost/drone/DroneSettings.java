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
 * @param guardForgetSeconds seconds without a new attack after which a guard drone forgets a fight
 */
public record DroneSettings(boolean enabled, Set<String> worlds, boolean resumeOnJoin, int hitCooldownTicks,
                            String controllerMaterial, double controllerReach, Map<String, Integer> controllerWear,
                            List<Ring> pursuitRings, PlayerRules players, Feedback feedback, int guardForgetSeconds) {

    /**
     * What is heard and seen when a drone is hit or destroyed: the same keys as turrets have under {@code health:}
     * ({@code hit-sound}, {@code hit-volume}, {@code hit-pitch}, {@code on-destroy.effect}, {@code on-destroy.sound}).
     * A blank sound means none; {@code destroyEffect} off means no explosion particles and no sound.
     */
    public record Feedback(String hitSound, float hitVolume, float hitPitch, boolean destroyEffect, String destroySound) {
        public static final Feedback DEFAULTS =
                new Feedback("minecraft:block.anvil.land", 0.4f, 1.6f, true, "minecraft:entity.generic.explode");
    }

    /**
     * What players get on this server (M09): the permission groups (first one a player holds wins), the swap-hands
     * key, low health and ammo warnings (percent, highest first), whether new drones start keeping the peace, the kill
     * message, how many drones may be out at once on this server (0 = no limit), and repair (config.yml
     * {@code drones.repair}, which each type's own {@code repair:} can change).
     */
    public record PlayerRules(List<String> permissionGroups, boolean hotkey, boolean hotkeySneak, List<Integer> healthWarnings,
                         List<Integer> ammoWarnings, boolean peacekeepingDefault, boolean killMessage, int maxOut,
                         ConfigurationSection repair) {
        public static final PlayerRules DEFAULTS = new PlayerRules(List.of(), true, true, List.of(60, 30, 20, 10),
                List.of(50, 10, 0), false, true, 0, new org.bukkit.configuration.MemoryConfiguration());

        public PlayerRules {
            permissionGroups = List.copyOf(permissionGroups);
            healthWarnings = List.copyOf(healthWarnings);
            ammoWarnings = List.copyOf(ammoWarnings);
        }
    }

    /** {@code points} points on a circle of {@code radius} around the target, {@code height} above its feet. */
    public record Ring(int points, double radius, double height) {
    }

    public static final List<Ring> DEFAULT_RINGS = List.of(new Ring(10, 4, 1.2), new Ring(16, 8, 2.9), new Ring(20, 12, 4.8));
    public static final Map<String, Integer> DEFAULT_WEAR = Map.of("select", 2, "clear", 1, "pursue", 5, "mode", 1);
    public static final DroneSettings DEFAULTS = new DroneSettings(true, Set.of(), true, 10, "GOLDEN_AXE", 32,
            DEFAULT_WEAR, DEFAULT_RINGS, PlayerRules.DEFAULTS, Feedback.DEFAULTS, 15);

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
        List<String> groups = new ArrayList<>();
        for (String g : d.getStringList("permission-groups")) {
            String id = g == null ? "" : g.trim().toLowerCase(Locale.ROOT);
            if (!id.matches("[a-z0-9_-]{1,32}")) {
                problems.add(ConfigProblems.format("config.yml", "drones.permission-groups", g,
                        "a group name uses lowercase letters, digits, _ and - (at most 32); skipped"));
            } else if (!groups.contains(id)) {
                groups.add(id);
            }
        }
        int maxOut = d.getInt("max-out", 0);
        if (maxOut < 0) {
            problems.add(ConfigProblems.format("config.yml", "drones.max-out", maxOut, "can't be negative; using 0 (no limit)"));
            maxOut = 0;
        }
        int forget = d.getInt("guard.forget-seconds", 15);
        if (forget < 1) {
            problems.add(ConfigProblems.format("config.yml", "drones.guard.forget-seconds", forget, "must be at least 1; using 15"));
            forget = 15;
        }
        ConfigurationSection repair = d.getConfigurationSection("repair");
        PlayerRules players = new PlayerRules(groups, d.getBoolean("hotkey.enabled", true), d.getBoolean("hotkey.sneak", true),
                percents(d, "warnings.low-health", PlayerRules.DEFAULTS.healthWarnings(), problems),
                percents(d, "warnings.low-ammo", PlayerRules.DEFAULTS.ammoWarnings(), problems),
                d.getBoolean("peacekeeping-default", false), d.getBoolean("kill-message", true), maxOut,
                repair == null ? new org.bukkit.configuration.MemoryConfiguration() : repair);
        Feedback defaults = Feedback.DEFAULTS;
        Feedback feedback = new Feedback(d.getString("hit-sound", defaults.hitSound()),
                (float) d.getDouble("hit-volume", defaults.hitVolume()), (float) d.getDouble("hit-pitch", defaults.hitPitch()),
                d.getBoolean("on-destroy.effect", defaults.destroyEffect()),
                d.getString("on-destroy.sound", defaults.destroySound()));
        return new DroneSettings(d.getBoolean("enabled", true), worlds, d.getBoolean("resume-on-join", true), cooldown,
                d.getString("controller.material", "GOLDEN_AXE"), reach, wear, rings, players, feedback, forget);
    }

    /** A list of percentages from 0 to 100, highest first (a missing list uses {@code fallback}). */
    private static List<Integer> percents(ConfigurationSection d, String key, List<Integer> fallback, List<String> problems) {
        if (!d.contains(key)) {
            return fallback;
        }
        java.util.TreeSet<Integer> out = new java.util.TreeSet<>(java.util.Comparator.reverseOrder());
        for (Object o : d.getList(key, List.of())) {
            if (o instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= 100 && n.doubleValue() == Math.rint(n.doubleValue())) {
                out.add(n.intValue());
            } else {
                problems.add(ConfigProblems.format("config.yml", "drones." + key, o, "must be whole percentages from 0 to 100; skipped"));
            }
        }
        return List.copyOf(out);
    }
}
