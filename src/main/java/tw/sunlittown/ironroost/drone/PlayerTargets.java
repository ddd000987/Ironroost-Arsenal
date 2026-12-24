package tw.sunlittown.ironroost.drone;

import java.util.Locale;

/** Which players a drone attacks on its own: the three positions of its "attack players" switch. */
public enum PlayerTargets {
    OFF,
    /** Only players who attacked first (the server's peacekeeping rules). */
    FIRST,
    ON;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The position with this key, or null. */
    public static PlayerTargets parse(String key) {
        for (PlayerTargets t : values()) {
            if (t.key().equalsIgnoreCase(key)) {
                return t;
            }
        }
        return null;
    }
}
