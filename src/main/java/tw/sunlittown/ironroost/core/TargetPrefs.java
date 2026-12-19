package tw.sunlittown.ironroost.core;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * What a unit's owner told it to shoot: target groups by lower-case id (such as {@code players} or
 * {@code monsters}) switched on or off, and which target it prefers (such as {@code closest}). Which groups and
 * orders exist depends on the kind of unit; its port refuses ones it doesn't know.
 */
public record TargetPrefs(Map<String, Boolean> categories, String priority) {

    public TargetPrefs {
        Objects.requireNonNull(categories, "categories");
        Objects.requireNonNull(priority, "priority");
        TreeMap<String, Boolean> clean = new TreeMap<>();
        for (Map.Entry<String, Boolean> e : categories.entrySet()) {
            String key = Objects.requireNonNull(e.getKey(), "category").toLowerCase(Locale.ROOT);
            // two spellings of one group ("Players" and "players") would leave which one wins to map order
            if (clean.put(key, Objects.requireNonNull(e.getValue(), e.getKey())) != null) {
                throw new IllegalArgumentException("target group named twice: " + key);
            }
        }
        categories = Map.copyOf(clean);
        priority = priority.toLowerCase(Locale.ROOT);
    }

    /** True if this group is switched on (an unknown group counts as off). */
    public boolean targets(String category) {
        return categories.getOrDefault(category.toLowerCase(Locale.ROOT), false);
    }

    /** A copy with one group switched. */
    public TargetPrefs with(String category, boolean on) {
        TreeMap<String, Boolean> m = new TreeMap<>(categories);
        m.put(category.toLowerCase(Locale.ROOT), on);
        return new TargetPrefs(m, priority);
    }

    /** A copy with another priority. */
    public TargetPrefs withPriority(String priority) {
        return new TargetPrefs(categories, priority);
    }
}
