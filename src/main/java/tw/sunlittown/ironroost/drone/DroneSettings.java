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
 * @param hitCooldownTicks ticks between two blows, arrows or blasts on the same drone that count (0 = every one counts)
 * @param bulletDamage     the share of its damage a bullet does to a drone; every bullet counts
 * @param guardForgetSeconds seconds without a new attack after which drones forget a fight of their owner's
 * @param spareCalm        entity types drones leave alone until they are provoked
 */
public record DroneSettings(boolean enabled, Set<String> worlds, boolean resumeOnJoin, Flight.Leash leash, int hitCooldownTicks,
                            double bulletDamage,
                            Controller controller,
                            PlayerRules players, Feedback feedback, int guardForgetSeconds,
                            Set<String> spareCalm, Mobs mobs, Loose loose, Pilot pilot) {

    /**
     * What mobs do about drones: nothing at all, strike back at one that shot them, or go for them like for players.
     */
    public enum Mobs { IGNORE, NEUTRAL, HOSTILE }

    /** Who may pick up a broken drone or one that somebody stood on the ground. */
    public enum PickUp { OWNER, TRUSTED, EVERYONE }

    /**
     * Drones outside a bay.
     *
     * @param placedPerPlayer how many one player may stand on the ground of this server
     * @param wreckHours      hours after which a broken drone nobody picked up is gone (0 = never)
     * @param repairShare     the share of what the drone cost so far that its repair costs
     * @param storedRegen     how many times faster a drone gets its health back while it is in its bay
     */
    public record Loose(PickUp pickUp, int placedPerPlayer, int wreckHours, double repairShare, double storedRegen) {
        public static final Loose DEFAULTS = new Loose(PickUp.TRUSTED, 10, 0, 0.5, 2);

        static Loose read(ConfigurationSection d, List<String> problems) {
            return new Loose(choice(PickUp.class, d, "ground.who-can-pick-up", DEFAULTS.pickUp, problems),
                    (int) number(d, "ground.placed-per-player", DEFAULTS.placedPerPlayer, 1000, problems),
                    (int) number(d, "ground.wreck-hours", DEFAULTS.wreckHours, 100_000, problems),
                    number(d, "broken-repair-share", DEFAULTS.repairShare, 10, problems),
                    number(d, "stored-regen", DEFAULTS.storedRegen, 100, problems));
        }

        private static double number(ConfigurationSection d, String key, double fallback, double most, List<String> problems) {
            double v = d.getDouble(key, fallback);
            if (v >= 0 && v <= most) {
                return v;
            }
            problems.add(ConfigProblems.format("config.yml", "drones." + key, v, "must be from 0 to " + (long) most + "; using " + fallback));
            return fallback;
        }
    }

    private static <E extends Enum<E>> E choice(Class<E> of, ConfigurationSection d, String key, E fallback, List<String> problems) {
        String v = d.getString(key, fallback.name());
        for (E e : of.getEnumConstants()) {
            if (e.name().equalsIgnoreCase(v)) {
                return e;
            }
        }
        problems.add(ConfigProblems.format("config.yml", "drones." + key, v, "must be one of " + List.of(of.getEnumConstants())
                + "; using " + fallback));
        return fallback;
    }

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
     * What players get on this server: the permission groups (first one a player holds wins), the swap-hands
     * key, low health and ammo warnings (percent, highest first), whether new drones start keeping the peace, the kill
     * message, how many drones may be out at once on this server (0 = no limit), the seconds a player waits after summoning
     * or putting away a drone before bringing one out (0 = none), and repair (config.yml
     * {@code drones.repair}, which each type's own {@code repair:} can change).
     */
    public record PlayerRules(List<String> permissionGroups, boolean hotkey, boolean hotkeySneak, List<Integer> healthWarnings,
                         List<Integer> ammoWarnings, boolean peacekeepingDefault, boolean killMessage, int maxOut,
                         int summonCooldownSeconds, ConfigurationSection repair) {
        public static final PlayerRules DEFAULTS = new PlayerRules(List.of(), false, true, List.of(60, 30, 20, 10),
                List.of(50, 10, 0), false, true, 0, 0, new org.bukkit.configuration.MemoryConfiguration());

        public PlayerRules {
            permissionGroups = List.copyOf(permissionGroups);
            healthWarnings = List.copyOf(healthWarnings);
            ammoWarnings = List.copyOf(ammoWarnings);
        }
    }

    /** A sound of the controller, heard by its user only. */
    public record Sound(String name, float volume, float pitch) {
    }

    /**
     * The drone controller (config.yml {@code drones.controller}).
     *
     * @param reach       how far away its user can click somebody or a block (blocks)
     * @param maxDistance a drone that is away comes back once its owner is this far from it (blocks)
     * @param loseTicks   a target that the drone gets no nearer to for this long is lost (ticks)
     * @param mark        whether its user sees a ring around the target
     * @param sold        whether the drone shop sells it
     * @param sounds      by what happened: lock, send, recall, refused; one left out is silent
     */
    public record Controller(String material, double reach, double maxDistance, int loseTicks, boolean mark, boolean sold,
                             Map<String, Sound> sounds) {
        /** The farthest the game lets anybody reach. */
        static final double MOST_REACH = 64;
        public static final Controller DEFAULTS = new Controller("GOLDEN_SPEAR", 48, 64, 100, true, true, Map.of(
                "lock", new Sound("minecraft:block.note_block.bit", 0.6f, 1.6f),
                "send", new Sound("minecraft:block.note_block.pling", 0.6f, 1.2f),
                "recall", new Sound("minecraft:block.note_block.chime", 0.6f, 1.0f),
                "refused", new Sound("minecraft:block.note_block.bass", 0.6f, 0.8f)));

        public Controller {
            sounds = Map.copyOf(sounds);
        }

        Sound sound(String event) {
            return sounds.get(event);
        }

        static Controller read(ConfigurationSection c, List<String> problems) {
            if (c == null) {
                return DEFAULTS;
            }
            double reach = c.getDouble("reach", DEFAULTS.reach);
            if (!(reach >= 5) || reach > MOST_REACH) {
                problems.add(ConfigProblems.format("config.yml", "drones.controller.reach", reach,
                        "must be from 5 to 64; using 48"));
                reach = DEFAULTS.reach;
            }
            double most = c.getDouble("max-distance", DEFAULTS.maxDistance);
            if (!(most >= reach) || most > 256) {
                problems.add(ConfigProblems.format("config.yml", "drones.controller.max-distance", most,
                        "must be at least reach and at most 256; using " + Math.max(reach, DEFAULTS.maxDistance)));
                most = Math.max(reach, DEFAULTS.maxDistance);
            }
            double lose = c.getDouble("lose-seconds", DEFAULTS.loseTicks / 20.0);
            if (!(lose >= 1) || lose > 60) {
                problems.add(ConfigProblems.format("config.yml", "drones.controller.lose-seconds", lose, "must be from 1 to 60; using 5"));
                lose = DEFAULTS.loseTicks / 20.0;
            }
            Map<String, Sound> sounds = new java.util.HashMap<>();
            for (Map.Entry<String, Sound> e : DEFAULTS.sounds.entrySet()) {
                String key = "sounds." + e.getKey();
                Sound d = e.getValue();
                String name = c.getString(key + ".sound", d.name());
                if (name == null || name.isBlank()) {
                    continue;
                }
                if (org.bukkit.NamespacedKey.fromString(name) == null) {
                    problems.add(ConfigProblems.format("config.yml", "drones.controller." + key + ".sound", name,
                            "isn't a sound name (write it like minecraft:block.note_block.bit); not played"));
                    continue;
                }
                sounds.put(e.getKey(), new Sound(name, (float) c.getDouble(key + ".volume", d.volume()),
                        (float) c.getDouble(key + ".pitch", d.pitch())));
            }
            return new Controller(c.getString("material", DEFAULTS.material), reach, most, (int) Math.round(lose * 20),
                    c.getBoolean("mark-target", true),
                    c.getBoolean("shop.enabled", true), sounds);
        }
    }

    /**
     * Flying a drone by hand (config.yml {@code drones.pilot}).
     *
     * @param frame       players with the resource pack see the frame of the drone's lens
     * @param maxDistance how far from its pilot's body the drone can go (blocks)
     * @param warnWithin  they are warned this many blocks before that
     * @param hurtTicks   how long after being hurt a player can't take the controls (ticks)
     */
    public record Pilot(boolean enabled, boolean frame, double maxDistance, double warnWithin, int hurtTicks) {
        public static final Pilot DEFAULTS = new Pilot(true, true, 128, 16, 100);

        static Pilot read(ConfigurationSection d, List<String> problems) {
            return new Pilot(d.getBoolean("pilot.enabled", true), d.getBoolean("pilot.lens-frame", true),
                    number(d, "pilot.max-distance", DEFAULTS.maxDistance, 8, 128, problems),
                    number(d, "pilot.warn-distance", DEFAULTS.warnWithin, 0, 128, problems),
                    (int) Math.round(20 * number(d, "pilot.hurt-seconds", DEFAULTS.hurtTicks / 20.0, 0, 600, problems)));
        }

        private static double number(ConfigurationSection d, String key, double fallback, double least, double most, List<String> problems) {
            double v = d.getDouble(key, fallback);
            if (v >= least && v <= most) {
                return v;
            }
            problems.add(ConfigProblems.format("config.yml", "drones." + key, v, "must be from " + (long) least + " to " + (long) most
                    + "; using " + DronesCore.fmt(fallback)));
            return fallback;
        }
    }

    private static final int MAX_FOLLOW_DISTANCE = 16;
    public static final DroneSettings DEFAULTS = new DroneSettings(true, Set.of(), true, new Flight.Leash(3, 9), 10, 0.35,
            Controller.DEFAULTS, PlayerRules.DEFAULTS, Feedback.DEFAULTS, 15, Set.of("ENDERMAN", "ZOMBIFIED_PIGLIN", "PIGLIN"),
            Mobs.NEUTRAL, Loose.DEFAULTS, Pilot.DEFAULTS);

    public DroneSettings {
        worlds = Set.copyOf(worlds);
        spareCalm = Set.copyOf(spareCalm);
    }

    /** True if drones may be out in this world. */
    public boolean allows(String world) {
        return worlds.isEmpty() || (world != null && worlds.contains(world.toLowerCase(Locale.ROOT)));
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
        double bullets = d.getDouble("bullet-damage", DEFAULTS.bulletDamage());
        if (!(bullets >= 0 && bullets <= 100)) {
            problems.add(ConfigProblems.format("config.yml", "drones.bullet-damage", bullets, "must be from 0 to 100; using "
                    + DEFAULTS.bulletDamage()));
            bullets = DEFAULTS.bulletDamage();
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
        int cooldownSeconds = d.getInt("summon-cooldown-seconds", 0);
        if (cooldownSeconds < 0) {
            problems.add(ConfigProblems.format("config.yml", "drones.summon-cooldown-seconds", cooldownSeconds,
                    "can't be negative; using 0 (no wait)"));
            cooldownSeconds = 0;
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
        PlayerRules players = new PlayerRules(groups, d.getBoolean("hotkey.enabled", false), d.getBoolean("hotkey.sneak", true),
                percents(d, "warnings.low-health", PlayerRules.DEFAULTS.healthWarnings(), problems),
                percents(d, "warnings.low-ammo", PlayerRules.DEFAULTS.ammoWarnings(), problems),
                d.getBoolean("peacekeeping-default", false), d.getBoolean("kill-message", true), maxOut,
                cooldownSeconds, repair == null ? new org.bukkit.configuration.MemoryConfiguration() : repair);
        Feedback defaults = Feedback.DEFAULTS;
        Feedback feedback = new Feedback(d.getString("hit-sound", defaults.hitSound()),
                (float) d.getDouble("hit-volume", defaults.hitVolume()), (float) d.getDouble("hit-pitch", defaults.hitPitch()),
                d.getBoolean("on-destroy.effect", defaults.destroyEffect()),
                d.getString("on-destroy.sound", defaults.destroySound()));
        return new DroneSettings(d.getBoolean("enabled", true), worlds, d.getBoolean("resume-on-join", true), leash, cooldown, bullets,
                Controller.read(d.getConfigurationSection("controller"), problems), players, feedback, forget, calm,
                choice(Mobs.class, d, "mobs", DEFAULTS.mobs, problems), Loose.read(d, problems), Pilot.read(d, problems));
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
