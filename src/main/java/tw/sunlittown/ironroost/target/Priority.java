package tw.sunlittown.ironroost.target;

import java.util.Locale;

/** Which target a turret prefers when several are allowed. */
public enum Priority {
    CLOSEST, FARTHEST, LOWEST_HEALTH, HIGHEST_HEALTH;

    public static Priority parse(String text, Priority fallback) {
        if (text == null) {
            return fallback;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
