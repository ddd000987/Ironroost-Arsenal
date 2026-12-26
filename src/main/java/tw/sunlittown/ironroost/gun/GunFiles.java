package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Keeps {@code guns/*.yml} up to date with the plugin: each file has its own
 * {@code config-version}, and a file named like a bundled gun gets the settings a newer Ironroost-Arsenal added to that gun,
 * without changing any value the server owner set. A gun file the owner made themselves only gets its version written:
 * missing values there use the defaults in code.
 */
public final class GunFiles {

    public static final String KEY = "config-version";
    /**
     * The layout of gun files this version reads.
     * <ul>
     *   <li>1: Ironroost-Arsenal 1.0.0</li>
     * </ul>
     */
    public static final int CURRENT = 1;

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
            from = 0; // a file without a version gets one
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
                    continue; // a price the owner wrote: adding the bundled money to it would make it dearer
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
     * (a price written as items only must not get the bundled money added to it).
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
