package tw.sunlittown.turrets.type;

import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The numbers of one turret level. Keys a later feature needs but this class has no field for
 * (for example {@code heal} or {@code splash}) are kept in {@link #extra()}.
 */
public record LevelStats(double range, double damage, int cooldownTicks, int maxTargets, double accuracy,
                         Map<String, Double> extra) {

    public static final LevelStats FALLBACK = new LevelStats(10, 3, 20, 1, 1.0, Map.of());

    public double extra(String key, double fallback) {
        return extra.getOrDefault(key, fallback);
    }

    /** Reads a level; keys it doesn't set come from {@code base} (the level below it). */
    static LevelStats read(ConfigurationSection s, LevelStats base, List<String> problems, String where) {
        double range = positive(s.getDouble("range", base.range), base.range, where + ".range", problems);
        double damage = Math.max(0, s.getDouble("damage", base.damage));
        int cooldown = (int) positive(s.getInt("cooldown-ticks", base.cooldownTicks), base.cooldownTicks,
                where + ".cooldown-ticks", problems);
        int maxTargets = (int) positive(s.getInt("max-targets", base.maxTargets), base.maxTargets,
                where + ".max-targets", problems);
        double accuracy = s.getDouble("accuracy", base.accuracy);
        if (accuracy < 0 || accuracy > 1) {
            problems.add(where + ".accuracy: " + accuracy + " must be between 0 and 1 (1 = always hits)");
            accuracy = Math.max(0, Math.min(1, accuracy));
        }
        if (range > 64) {
            problems.add(where + ".range: " + range + " is too large, at most 64");
            range = 64;
        }
        Map<String, Double> extra = new HashMap<>(base.extra);
        for (String key : s.getKeys(false)) {
            if (!List.of("range", "damage", "cooldown-ticks", "max-targets", "accuracy").contains(key)
                    && (s.isDouble(key) || s.isInt(key) || s.isLong(key))) {
                extra.put(key, s.getDouble(key));
            }
        }
        return new LevelStats(range, damage, cooldown, maxTargets, accuracy, Map.copyOf(extra));
    }

    private static double positive(double v, double fallback, String where, List<String> problems) {
        if (v <= 0) {
            problems.add(where + ": " + v + " must be above 0, using " + fallback);
            return fallback;
        }
        return v;
    }
}
