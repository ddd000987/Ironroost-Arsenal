package tw.sunlittown.turrets.rule;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The rules part of config.yml: peacekeeping, trusted players, owner offline, Towny, worlds, no-use regions, limits, spacing, near-turret protection. */
public record RulesConfig(
        Peacekeeping peacekeeping,
        int retaliationWindowSeconds,
        Trusted trusted,
        OwnerOffline ownerOffline,
        Towny towny,
        Worlds worlds,
        Limits limits,
        Spacing spacing,
        NearTurret nearTurret,
        NoPvp noPvp,
        Lands lands,
        GriefPrevention griefPrevention,
        Worlds gunWorlds,
        NoUse noUse) {

    /** {@code no-use-regions}: WorldGuard region ids (lower case) where each kind can't be used. */
    public record NoUse(Set<String> turrets, Set<String> drones, Set<String> guns) {
        /** The three lists by their key in the file. */
        public Map<String, Set<String>> listed() {
            return Map.of("turrets", turrets, "drones", drones, "guns", guns);
        }
    }

    /** {@code tiers}: list sizes by permission name, which take the place of {@code maxEntries}; -1 means no limit. */
    public record Trusted(boolean enabled, int maxEntries, Map<String, Integer> tiers, boolean canOpenMenu,
                          boolean spareTrustedPets) {
    }

    public record OwnerOffline(boolean stopFiring, int graceSeconds) {
        static OwnerOffline read(ConfigurationSection s, OwnerOffline base, List<String> problems, String where) {
            if (s == null) {
                return base;
            }
            int g = s.getInt("grace-seconds", base.graceSeconds);
            if (g < 0) {
                problems.add(where + " owner-offline.grace-seconds: " + g + " can't be below 0, using 0");
                g = 0;
            }
            return new OwnerOffline(s.getBoolean("stop-firing", base.stopFiring), g);
        }
    }

    public enum TownPlacement {
        /** Anywhere: town land doesn't matter. */
        ANYWHERE,
        /** Only in the placer's own town. */
        OWN_TOWN,
        /** In the placer's own town or in wilderness, never in another town. */
        OWN_TOWN_OR_WILDERNESS,
        /** In any town (not wilderness). */
        ANY_TOWN
    }

    public record Towny(boolean enabled, TownPlacement placement, boolean requireOwnPlot, boolean protectSameTown,
                        boolean protectSameNation, boolean protectAllies) {
    }

    /**
     * Where players can't fight each other, turrets leave players alone. Each source can be switched off.
     * {@code requiredPlugins}: protection plugins that must be installed and working before units hurt players.
     */
    public record NoPvp(boolean enabled, boolean world, boolean towny, boolean worldGuard, boolean lands,
                        boolean griefPrevention, Set<String> requiredPlugins) {
        public NoPvp(boolean enabled, boolean world, boolean towny, boolean worldGuard) {
            this(enabled, world, towny, worldGuard, true, true, Set.of());
        }
    }

    /** Lands (optional): friends in the owner's lands and nation, and animals in claimed land. */
    public record Lands(boolean enabled, boolean protectSameLand, boolean protectSameNation, boolean protectClaimedAnimals) {
    }

    /** GriefPrevention (optional): animals in claims the owner has no container trust in. */
    public record GriefPrevention(boolean enabled, boolean protectClaimedAnimals) {
    }

    /** What the shared protection rules take from these settings. */
    public tw.sunlittown.ironroost.hooks.ProtectionHooks.Settings protection() {
        Set<String> pvpFrom = new LinkedHashSet<>();
        if (noPvp.worldGuard()) pvpFrom.add("worldguard");
        if (noPvp.towny()) pvpFrom.add("towny");
        if (noPvp.lands()) pvpFrom.add("lands");
        if (noPvp.griefPrevention()) pvpFrom.add("griefprevention");
        Set<String> animals = new LinkedHashSet<>();
        if (lands.protectClaimedAnimals()) animals.add("lands");
        if (griefPrevention.protectClaimedAnimals()) animals.add("griefprevention");
        Set<String> disabled = new LinkedHashSet<>();
        if (!towny.enabled()) disabled.add("towny");
        if (!lands.enabled()) disabled.add("lands");
        if (!griefPrevention.enabled()) disabled.add("griefprevention");
        return new tw.sunlittown.ironroost.hooks.ProtectionHooks.Settings(noPvp.enabled(), noPvp.world(), pvpFrom,
                noPvp.requiredPlugins(),
                Map.of("towny", new tw.sunlittown.ironroost.hooks.ProtectionHooks.RelationRules(
                                towny.protectSameTown(), towny.protectSameNation(), towny.protectAllies()),
                        "lands", new tw.sunlittown.ironroost.hooks.ProtectionHooks.RelationRules(
                                lands.protectSameLand(), lands.protectSameNation(), false)),
                animals, disabled);
    }

    public record Worlds(boolean whitelist, Set<String> list, boolean stopExistingTurrets) {
        /** True if turrets may be placed (and fire) in this world. */
        public boolean allows(String world) {
            boolean listed = list.contains(world.toLowerCase(Locale.ROOT));
            return whitelist == listed;
        }
    }

    /** {@code max} of -1 means no limit. */
    public record Limits(boolean enabled, int defaultMax, Map<String, Integer> tiers, int maxPerChunk) {
    }

    public record Spacing(double minDistance, boolean onlySameOwner) {
    }

    public record NearTurret(int noPlaceRadius, int terrainRadius, boolean buckets, boolean explosions,
                             boolean pistons, boolean fire, boolean mobs, boolean ownerExempt, boolean trustedExempt) {
        public int maxRadius() {
            return Math.max(noPlaceRadius, terrainRadius);
        }
    }

    /** The protection plugins Ironroost-Arsenal knows (lower case). */
    public static final Set<String> KNOWN_PROTECTION = Set.of("worldguard", "towny", "lands", "griefprevention");

    public static RulesConfig read(YamlConfiguration c, List<String> problems) {
        Peacekeeping pk = Peacekeeping.read(c.getConfigurationSection("peacekeeping"), Peacekeeping.DEFAULTS, problems, "config.yml");
        int window = c.getInt("peacekeeping.retaliation-window-seconds", 30);
        if (window < 0 || window > 86400) {
            problems.add("config.yml peacekeeping.retaliation-window-seconds: " + window + " must be between 0 and 86400, using 30");
            window = 30;
        }

        // read in the order of the file, so problems are listed in that order
        Trusted trusted = readTrusted(c, problems);
        OwnerOffline oo = OwnerOffline.read(c.getConfigurationSection("owner-offline"), new OwnerOffline(false, 0),
                problems, "config.yml");
        return new RulesConfig(pk, window, trusted, oo, readTowny(c, problems), readWorlds(c, "worlds", problems),
                readLimits(c, problems), readSpacing(c, problems), readNearTurret(c, problems), readNoPvp(c, problems),
                readLands(c), readGriefPrevention(c), readWorlds(c, "guns.worlds", problems), readNoUse(c));
    }

    private static NoUse readNoUse(YamlConfiguration c) {
        ConfigurationSection n = sec(c, "no-use-regions");
        return new NoUse(lower(n, "turrets"), lower(n, "drones"), lower(n, "guns"));
    }

    private static Set<String> lower(ConfigurationSection s, String key) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : s.getStringList(key)) {
            out.add(v.trim().toLowerCase(Locale.ROOT));
        }
        return Set.copyOf(out);
    }

    private static Trusted readTrusted(YamlConfiguration c, List<String> problems) {
        ConfigurationSection t = sec(c, "trusted");
        int max = t.getInt("max-entries", 100);
        if (max < 0) {
            problems.add("config.yml trusted.max-entries: " + max + " can't be below 0, using 100");
            max = 100;
        }
        return new Trusted(t.getBoolean("enabled", true), max,
                readTiers(t.getConfigurationSection("tiers"), "config.yml trusted.tiers", problems),
                t.getBoolean("can-open-menu", false), t.getBoolean("spare-trusted-pets", true));
    }

    /** A {@code tiers:} section (null: none): a number for each permission name, -1 = no limit. */
    static Map<String, Integer> readTiers(ConfigurationSection s, String where, List<String> problems) {
        Map<String, Integer> tiers = new LinkedHashMap<>();
        if (s != null) {
            for (String k : s.getKeys(false)) {
                if (!k.matches("[a-zA-Z0-9_-]+")) {
                    problems.add(where + "." + k + ": names may only use letters, digits, _ and -");
                    continue;
                }
                tiers.put(k.toLowerCase(Locale.ROOT), s.getInt(k, -1));
            }
        }
        return Map.copyOf(tiers);
    }

    /**
     * The highest of {@code base} and the tiers whose permission ({@code prefix} + name) the player holds; -1 (no limit)
     * if any of those is.
     */
    static int tiered(Player p, Map<String, Integer> tiers, String prefix, int base) {
        int best = base;
        for (Map.Entry<String, Integer> e : tiers.entrySet()) {
            if (best < 0) {
                return -1;
            }
            if (p.hasPermission(prefix + e.getKey())) {
                best = e.getValue() < 0 ? -1 : Math.max(best, e.getValue());
            }
        }
        return best;
    }

    private static Towny readTowny(YamlConfiguration c, List<String> problems) {
        ConfigurationSection tw = sec(c, "towny");
        TownPlacement placement;
        String mode = tw.getString("placement", "OWN_TOWN");
        try {
            placement = TownPlacement.valueOf(String.valueOf(mode).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml towny.placement: '" + mode + "' is not ANYWHERE/OWN_TOWN/OWN_TOWN_OR_WILDERNESS/ANY_TOWN, using OWN_TOWN");
            placement = TownPlacement.OWN_TOWN;
        }
        return new Towny(tw.getBoolean("enabled", true), placement, tw.getBoolean("require-own-plot", false),
                tw.getBoolean("protect-same-town", true), tw.getBoolean("protect-same-nation", true),
                tw.getBoolean("protect-allies", true));
    }

    private static Worlds readWorlds(YamlConfiguration c, String key, List<String> problems) {
        ConfigurationSection w = sec(c, key);
        String wm = w.getString("mode", "BLACKLIST").trim().toUpperCase(Locale.ROOT);
        if (!wm.equals("BLACKLIST") && !wm.equals("WHITELIST")) {
            problems.add("config.yml " + key + ".mode: '" + wm + "' is not BLACKLIST/WHITELIST, using BLACKLIST");
            wm = "BLACKLIST";
        }
        return new Worlds(wm.equals("WHITELIST"), lower(w, "list"), w.getBoolean("stop-existing-turrets", true));
    }

    private static Limits readLimits(YamlConfiguration c, List<String> problems) {
        ConfigurationSection l = sec(c, "limits");
        return new Limits(l.getBoolean("enabled", true), l.getInt("default", 10),
                readTiers(l.getConfigurationSection("tiers"), "config.yml limits.tiers", problems),
                l.getInt("max-per-chunk", -1));
    }

    private static Spacing readSpacing(YamlConfiguration c, List<String> problems) {
        ConfigurationSection sp = sec(c, "spacing");
        double minDist = sp.getDouble("min-distance", 3);
        if (minDist < 0 || minDist > 256) {
            problems.add("config.yml spacing.min-distance: " + minDist + " must be between 0 and 256, using 3");
            minDist = 3;
        }
        return new Spacing(minDist, sp.getBoolean("only-same-owner", false));
    }

    private static NearTurret readNearTurret(YamlConfiguration c, List<String> problems) {
        ConfigurationSection n = sec(c, "near-turret");
        return new NearTurret(
                radius(n.getInt("no-place-radius", 1), "near-turret.no-place-radius", problems),
                radius(n.getInt("protect-terrain-radius", 1), "near-turret.protect-terrain-radius", problems),
                n.getBoolean("block-buckets", true), n.getBoolean("block-explosions", true),
                n.getBoolean("block-pistons", true), n.getBoolean("block-fire", true), n.getBoolean("block-mobs", true),
                n.getBoolean("owner-exempt", true), n.getBoolean("trusted-exempt", true));
    }

    private static NoPvp readNoPvp(YamlConfiguration c, List<String> problems) {
        ConfigurationSection np = sec(c, "no-pvp-areas");
        Set<String> required = new LinkedHashSet<>();
        for (String name : np.getStringList("required-plugins")) {
            String plugin = name.trim().toLowerCase(Locale.ROOT);
            if (plugin.isEmpty()) {
                continue;
            }
            if (!KNOWN_PROTECTION.contains(plugin)) {
                problems.add("config.yml no-pvp-areas.required-plugins: '" + name + "' is not one of WorldGuard, Towny, "
                        + "Lands, GriefPrevention; it is still required, so units won't hurt players until a plugin of that name is found");
            }
            required.add(plugin);
        }
        return new NoPvp(np.getBoolean("enabled", true), np.getBoolean("world", true),
                np.getBoolean("towny", true), np.getBoolean("worldguard", true), np.getBoolean("lands", true),
                np.getBoolean("griefprevention", true), Set.copyOf(required));
    }

    private static Lands readLands(YamlConfiguration c) {
        ConfigurationSection la = sec(c, "lands");
        return new Lands(la.getBoolean("enabled", true), la.getBoolean("protect-same-land", true),
                la.getBoolean("protect-same-nation", true), la.getBoolean("protect-claimed-animals", true));
    }

    private static GriefPrevention readGriefPrevention(YamlConfiguration c) {
        ConfigurationSection gp = sec(c, "griefprevention");
        return new GriefPrevention(gp.getBoolean("enabled", true),
                gp.getBoolean("protect-claimed-animals", true));
    }

    private static int radius(int v, String key, List<String> problems) {
        if (v < 0 || v > 16) {
            int f = Math.max(0, Math.min(16, v));
            problems.add("config.yml " + key + ": " + v + " must be between 0 and 16, using " + f);
            return f;
        }
        return v;
    }

    private static ConfigurationSection sec(YamlConfiguration c, String key) {
        ConfigurationSection s = c.getConfigurationSection(key);
        return s != null ? s : new YamlConfiguration();
    }
}
