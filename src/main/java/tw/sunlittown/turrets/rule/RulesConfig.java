package tw.sunlittown.turrets.rule;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The rules part of config.yml: peacekeeping, trusted players, owner offline, Towny, worlds, limits, spacing, near-turret protection. */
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
        NoPvp noPvp) {

    public record Trusted(boolean enabled, int maxEntries, boolean canOpenMenu, boolean canEditList,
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

    /** Where players can't fight each other, turrets leave players alone. Each source can be switched off. */
    public record NoPvp(boolean enabled, boolean world, boolean towny, boolean worldGuard) {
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

    public static RulesConfig read(YamlConfiguration c, List<String> problems) {
        Peacekeeping pk = Peacekeeping.read(c.getConfigurationSection("peacekeeping"), Peacekeeping.DEFAULTS, problems, "config.yml");
        int window = c.getInt("peacekeeping.retaliation-window-seconds", 30);
        if (window < 0 || window > 86400) {
            problems.add("config.yml peacekeeping.retaliation-window-seconds: " + window + " must be between 0 and 86400, using 30");
            window = 30;
        }

        ConfigurationSection t = sec(c, "trusted");
        int max = t.getInt("max-entries", 27);
        if (max < 0) {
            problems.add("config.yml trusted.max-entries: " + max + " can't be below 0, using 27");
            max = 27;
        }
        Trusted trusted = new Trusted(t.getBoolean("enabled", true), max, t.getBoolean("can-open-menu", false),
                t.getBoolean("can-edit-list", false), t.getBoolean("spare-trusted-pets", true));

        OwnerOffline oo = OwnerOffline.read(c.getConfigurationSection("owner-offline"), new OwnerOffline(false, 0),
                problems, "config.yml");

        ConfigurationSection tw = sec(c, "towny");
        TownPlacement placement;
        String mode = tw.getString("placement", "OWN_TOWN");
        try {
            placement = TownPlacement.valueOf(String.valueOf(mode).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("config.yml towny.placement: '" + mode + "' is not ANYWHERE/OWN_TOWN/OWN_TOWN_OR_WILDERNESS/ANY_TOWN, using OWN_TOWN");
            placement = TownPlacement.OWN_TOWN;
        }
        Towny towny = new Towny(tw.getBoolean("enabled", true), placement, tw.getBoolean("require-own-plot", false),
                tw.getBoolean("protect-same-town", true), tw.getBoolean("protect-same-nation", true),
                tw.getBoolean("protect-allies", true));

        ConfigurationSection w = sec(c, "worlds");
        String wm = w.getString("mode", "BLACKLIST").trim().toUpperCase(Locale.ROOT);
        if (!wm.equals("BLACKLIST") && !wm.equals("WHITELIST")) {
            problems.add("config.yml worlds.mode: '" + wm + "' is not BLACKLIST/WHITELIST, using BLACKLIST");
            wm = "BLACKLIST";
        }
        Set<String> worldList = new LinkedHashSet<>();
        for (String s : w.getStringList("list")) {
            worldList.add(s.trim().toLowerCase(Locale.ROOT));
        }
        Worlds worlds = new Worlds(wm.equals("WHITELIST"), Set.copyOf(worldList), w.getBoolean("stop-existing-turrets", true));

        ConfigurationSection l = sec(c, "limits");
        Map<String, Integer> tiers = new LinkedHashMap<>();
        ConfigurationSection ts = l.getConfigurationSection("tiers");
        if (ts != null) {
            for (String k : ts.getKeys(false)) {
                if (!k.matches("[a-zA-Z0-9_-]+")) {
                    problems.add("config.yml limits.tiers." + k + ": names may only use letters, digits, _ and -");
                    continue;
                }
                tiers.put(k.toLowerCase(Locale.ROOT), ts.getInt(k, -1));
            }
        }
        Limits limits = new Limits(l.getBoolean("enabled", true), l.getInt("default", 10), Map.copyOf(tiers),
                l.getInt("max-per-chunk", -1));

        ConfigurationSection sp = sec(c, "spacing");
        double minDist = sp.getDouble("min-distance", 3);
        if (minDist < 0 || minDist > 256) {
            problems.add("config.yml spacing.min-distance: " + minDist + " must be between 0 and 256, using 3");
            minDist = 3;
        }
        Spacing spacing = new Spacing(minDist, sp.getBoolean("only-same-owner", false));

        ConfigurationSection n = sec(c, "near-turret");
        NearTurret near = new NearTurret(
                radius(n.getInt("no-place-radius", 1), "near-turret.no-place-radius", problems),
                radius(n.getInt("protect-terrain-radius", 1), "near-turret.protect-terrain-radius", problems),
                n.getBoolean("block-buckets", true), n.getBoolean("block-explosions", true),
                n.getBoolean("block-pistons", true), n.getBoolean("block-fire", true), n.getBoolean("block-mobs", true),
                n.getBoolean("owner-exempt", true), n.getBoolean("trusted-exempt", true));

        ConfigurationSection np = sec(c, "no-pvp-areas");
        NoPvp noPvp = new NoPvp(np.getBoolean("enabled", true), np.getBoolean("world", true),
                np.getBoolean("towny", true), np.getBoolean("worldguard", true));

        return new RulesConfig(pk, window, trusted, oo, towny, worlds, limits, spacing, near, noPvp);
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
