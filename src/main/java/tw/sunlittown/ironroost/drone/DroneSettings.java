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
 * @param leash            how far its owner may go from where they stood before a resting drone follows
 * @param hitCooldownTicks ticks between two hits on the same drone that count (0 = every hit counts)
 * @param guardForgetSeconds seconds without a new attack after which drones forget a fight of their owner's
 * @param spareCalm        entity types drones leave alone until they are provoked
 */
public record DroneSettings(boolean enabled, Set<String> worlds, boolean resumeOnJoin, Flight.Leash leash, int hitCooldownTicks,
                            String controllerMaterial, double controllerReach, Map<String, Integer> controllerWear,
                            PlayerRules players, Feedback feedback, int guardForgetSeconds,
                            Set<String> spareCalm) {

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

    public static final Map<String, Integer> DEFAULT_WEAR = Map.of("select", 2, "clear", 1, "pursue", 5, "mode", 1);
    private static final int MAX_FOLLOW_DISTANCE = 16;
    public static final DroneSettings DEFAULTS = new DroneSettings(true, Set.of(), true, new Flight.Leash(3, 9), 10, "GOLDEN_AXE", 32,
            DEFAULT_WEAR, PlayerRules.DEFAULTS, Feedback.DEFAULTS, 15, Set.of("ENDERMAN", "ZOMBIFIED_PIGLIN", "PIGLIN"));

    public DroneSettings {
        worlds = Set.copyOf(worlds);
        controllerWear = Map.copyOf(controllerWear);
        spareCalm = Set.copyOf(spareCalm);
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
        Flight.Leash leash = new Flight.Leash(distance(d, "follow.distance", DEFAULTS.leash().near(), problems),
                distance(d, "follow.side-distance", DEFAULTS.leash().side(), problems));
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
        Set<String> calm = new HashSet<>();
        if (!d.contains("spare-calm")) {
            calm.addAll(DEFAULTS.spareCalm());
        }
        for (String type : d.getStringList("spare-calm")) {
            String id = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
            try {
                calm.add(org.bukkit.entity.EntityType.valueOf(id).name());
            } catch (IllegalArgumentException e) {
                problems.add(ConfigProblems.format("config.yml", "drones.spare-calm", type, "is not an entity type; skipped"));
            }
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
        return new DroneSettings(d.getBoolean("enabled", true), worlds, d.getBoolean("resume-on-join", true), leash, cooldown,
                d.getString("controller.material", "GOLDEN_AXE"), reach, wear, players, feedback, forget, calm);
    }

    private static double distance(ConfigurationSection d, String key, double fallback, List<String> problems) {
        double v = d.getDouble(key, fallback);
        if (v >= 0 && v <= MAX_FOLLOW_DISTANCE) {
            return v;
        }
        problems.add(ConfigProblems.format("config.yml", "drones." + key, v, "must be from 0 to " + MAX_FOLLOW_DISTANCE
                + "; using " + fallback));
        return fallback;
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
