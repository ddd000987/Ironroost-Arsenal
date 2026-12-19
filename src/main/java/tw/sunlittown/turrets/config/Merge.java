package tw.sunlittown.turrets.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

/** Lays a type file's own section over the matching section of config.yml (type values win). */
public final class Merge {

    private Merge() {
    }

    public static ConfigurationSection of(ConfigurationSection global, ConfigurationSection override) {
        MemoryConfiguration out = new MemoryConfiguration();
        copy(global, out);
        copy(override, out);
        return out;
    }

    private static void copy(ConfigurationSection from, MemoryConfiguration to) {
        if (from == null) {
            return;
        }
        for (String key : from.getKeys(true)) {
            if (!from.isConfigurationSection(key)) {
                to.set(key, from.get(key));
            }
        }
    }

    /** A number clamped into a range, reporting a problem if it was outside. */
    public static double clamp(ConfigurationSection s, String key, double fallback, double min, double max,
                               java.util.List<String> problems, String where) {
        double v = s.getDouble(key, fallback);
        if (v < min || v > max || Double.isNaN(v)) {
            problems.add(where + "." + key + ": " + v + " must be between " + fmt(min) + " and " + fmt(max) + ", using " + fmt(fallback));
            return fallback;
        }
        return v;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e9 ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** An enum value by name (any case), reporting a problem if it isn't one. */
    public static <E extends Enum<E>> E choice(ConfigurationSection s, String key, E fallback,
                                               java.util.List<String> problems, String where) {
        String raw = s.getString(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            StringBuilder ok = new StringBuilder();
            for (E c : fallback.getDeclaringClass().getEnumConstants()) {
                ok.append(ok.isEmpty() ? "" : "/").append(c.name());
            }
            problems.add(where + "." + key + ": '" + raw + "' must be " + ok + ", using " + fallback.name());
            return fallback;
        }
    }
}
