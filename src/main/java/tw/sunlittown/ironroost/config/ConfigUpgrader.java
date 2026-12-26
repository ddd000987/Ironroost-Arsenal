package tw.sunlittown.ironroost.config;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;

/**
 * Checks {@code config-version} in config.yml: the layout of the plugin folder. New settings don't need it, they are
 * added by the usual "add what's missing" pass, which never changes a value the server owner set. When a later
 * version moves or renames something, raise {@link #CURRENT} and add the step from the version before it here.
 *
 * <ul>
 *   <li>1: Ironroost-Arsenal 1.0.0</li>
 * </ul>
 */
public final class ConfigUpgrader {

    public static final String KEY = "config-version";
    public static final int CURRENT = 1;

    private ConfigUpgrader() {
    }

    /**
     * Brings the version of {@code config} to {@link #CURRENT}. Returns true when {@code config} changed and must be
     * saved. Anything the owner should check goes to {@code problems}. A file without the key is left alone: the
     * bundled value is added to it like any other missing setting.
     */
    public static boolean upgrade(YamlConfiguration config, List<String> problems) {
        if (!config.contains(KEY, true)) {
            return false;
        }
        boolean rewrite = !config.isInt(KEY); // the value is there but not written as the plugin writes it
        Integer version = wholeNumber(config.get(KEY)); // "1" or 1.0 will do
        if (version == null) {
            problems.add(ConfigProblems.format("config.yml", KEY, config.get(KEY), "is not a whole number; it is set to " + CURRENT
                    + ". Leave this value as the plugin writes it"));
            version = CURRENT;
        } else if (version > CURRENT) {
            problems.add(ConfigProblems.format("config.yml", KEY, version,
                    "is from a newer Ironroost-Arsenal (this one reads up to " + CURRENT + "); settings it added may be ignored."
                            + " Use the newer plugin again, or keep a backup before going back"));
        } else if (version < CURRENT) {
            version = CURRENT;
            rewrite = true;
        }
        if (rewrite) {
            config.set(KEY, version);
        }
        return rewrite;
    }

    /** {@code "2"}, {@code 2.0} → 2; anything else → null. */
    private static Integer wholeNumber(Object value) {
        try {
            double d = Double.parseDouble(String.valueOf(value).trim());
            return d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE ? (int) d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
