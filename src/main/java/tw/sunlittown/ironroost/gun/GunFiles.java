package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Keeps {@code guns/*.yml} up to date with the plugin (plan 1.2, "設定檔升級"): each file has its own
 * {@code config-version}, and a file named like a bundled gun gets the settings a newer Ironroost-Arsenal added to that gun,
 * without changing any value the server owner set. A gun file the owner made themselves only gets its version written:
 * missing values there use the defaults in code.
 */
public final class GunFiles {

    public static final String KEY = "config-version";
    /**
     * The layout of gun files this version reads.
     * <ul>
     *   <li>1: the first 1.1 test builds (G01 to G04)</li>
     *   <li>2: G05: each bundled gun has its own vanilla base item, and its vanilla sounds are rare events the resource
     *       pack can silence ({@code guns.resource-pack.sounds: both}); see {@link #V1_DEFAULTS}</li>
     *   <li>3: the bundled guns may be fired while sprinting (less accurately, {@code shoot.spread.sprinting}); see
     *       {@link #V2_DEFAULTS}</li>
     * </ul>
     */
    public static final int CURRENT = 3;

    /**
     * What the bundled gun files said before version 2, for the values version 2 changed. A file of that name still
     * holding exactly one of these values gets the new bundled value; a value the owner changed is kept as theirs.
     */
    static final Map<String, Map<String, Object>> V1_DEFAULTS = Map.of(
            "rifle.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.firework_rocket.blast 1.0 0.7"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6")),
            "pistol.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.firework_rocket.blast 1.0 1.2"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6")),
            "smg.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.firework_rocket.blast 0.8 1.6"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6")),
            "shotgun.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.generic.explode 0.8 1.6"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6"),
                    "effects.reload-finish.sounds", List.of("block.piston.extend 0.4 1.6")),
            "sniper.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.firework_rocket.large_blast 1.5 0.6"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6")),
            "lmg.yml", Map.of(
                    "item.material", "feather",
                    "effects.shoot.sounds", List.of("entity.firework_rocket.blast 1.0 0.6"),
                    "effects.empty.sounds", List.of("block.dispenser.fail 0.6 1.6")));

    /** The same for version 3: what every bundled gun file said before it, for the values version 3 changed. */
    static final Map<String, Object> V2_DEFAULTS = Map.of("shoot.deny-when", List.of("swimming", "sprinting"));

    private GunFiles() {
    }

    /**
     * Brings one gun file up to date in memory. Returns true when it changed and should be saved. {@code bundled} is the
     * jar's file of the same name, or null.
     */
    public static boolean upgrade(String fileName, YamlConfiguration y, YamlConfiguration bundled, List<String> problems) {
        String file = "guns/" + fileName;
        boolean changed = false;
        Object v = y.get(KEY);
        int from;
        if (v == null) {
            from = 0; // a file without a version: every step only changes values it recognises, so they all run
        } else if (!(v instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) {
            problems.add(ConfigProblems.format(file, KEY, v, "is not a whole number; it is set to " + CURRENT
                    + ". Leave this value as the plugin writes it"));
            from = 0;
        } else if (n.intValue() > CURRENT) {
            problems.add(ConfigProblems.format(file, KEY, n.intValue(), "is from a newer Ironroost-Arsenal (this one reads gun files up to "
                    + CURRENT + "); settings it added may be ignored"));
            from = n.intValue();
        } else {
            from = Math.max(0, n.intValue());
        }
        if (from < 2 && bundled != null) {
            changed |= replaceOldDefaults(y, bundled, V1_DEFAULTS.get(fileName));
        }
        if (from < 3 && bundled != null) {
            changed |= replaceOldDefaults(y, bundled, V2_DEFAULTS);
        }
        if (from < CURRENT) {
            y.set(KEY, CURRENT);
            changed = true;
        }
        if (bundled != null) {
            for (String key : bundled.getKeys(true)) {
                if (key.equals(KEY) || bundled.isConfigurationSection(key) || y.contains(key, true)) {
                    continue;
                }
                if (ownSection(y, key)) {
                    continue; // a price the owner wrote: adding the bundled money to it would make it dearer (G06)
                }
                if (parentReplaced(y, key)) {
                    continue; // the owner wrote a plain value where the bundled file has a section: leave theirs
                }
                y.set(key, bundled.get(key));
                y.setComments(key, bundled.getComments(key));
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Sections the owner fills in themselves: once a gun file has one, the bundled file's keys under it are never added
     * (a price written as items only must not get the bundled money added to it; G06).
     */
    static final List<String> OWN_SECTIONS = List.of("shop.cost", "repair");

    static boolean ownSection(YamlConfiguration y, String key) {
        for (String own : OWN_SECTIONS) {
            if (key.startsWith(own + ".") && y.contains(own, true)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Each key of {@code old} that {@code y} still sets to exactly that old bundled value gets the bundled file's value
     * now (with its comments); anything else is the owner's and stays. Returns true if something changed.
     */
    static boolean replaceOldDefaults(YamlConfiguration y, YamlConfiguration bundled, Map<String, Object> old) {
        if (old == null) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<String, Object> e : old.entrySet()) {
            String key = e.getKey();
            if (!y.contains(key, true) || !bundled.contains(key, true) || !same(y.get(key), e.getValue())) {
                continue;
            }
            y.set(key, bundled.get(key));
            y.setComments(key, bundled.getComments(key));
            y.setInlineComments(key, bundled.getInlineComments(key));
            changed = true;
        }
        return changed;
    }

    /** True if a value in a file is the old default: the same item id, or the same sound lines (spaces aside). */
    static boolean same(Object value, Object old) {
        if (old instanceof String o) {
            return value instanceof String s && itemId(s).equals(itemId(o));
        }
        if (old instanceof List<?> o) {
            List<?> list = value instanceof List<?> l ? l : value instanceof String s ? List.of(s) : null;
            return list != null && lines(list).equals(lines(o));
        }
        return false;
    }

    private static String itemId(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.startsWith("minecraft:") ? t.substring("minecraft:".length()) : t;
    }

    private static List<String> lines(List<?> list) {
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            out.add(o == null ? "" : String.valueOf(o).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** True if some parent of {@code key} is set in {@code y} to something that is not a section. */
    private static boolean parentReplaced(YamlConfiguration y, String key) {
        int dot = key.lastIndexOf('.');
        while (dot > 0) {
            String parent = key.substring(0, dot);
            if (y.contains(parent, true) && !y.isConfigurationSection(parent)) {
                return true;
            }
            dot = parent.lastIndexOf('.');
        }
        return false;
    }

    /** Saves a file {@link #upgrade} changed; a failure is a problem line, never an error. */
    public static void save(Path dataFolder, String fileName, YamlConfiguration y, List<String> problems) {
        try {
            y.save(dataFolder.resolve("guns").resolve(fileName).toFile());
        } catch (IOException e) {
            problems.add("guns/" + fileName + " could not be saved after adding new settings: " + e.getMessage());
        }
    }
}
