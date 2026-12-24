package tw.sunlittown.ironroost.gun.pack;

import java.util.Locale;

/** How players get Ironroost-Arsenal's resource pack (plan 6.6, "送包"). */
public enum Delivery {
    /** The server owner merges the zip into their own server resource pack; Ironroost-Arsenal sends nothing. */
    NONE("none"),
    /** The server owner uploads the zip somewhere players can download it; Ironroost-Arsenal sends that address. */
    URL("url"),
    /** Ironroost-Arsenal serves the zip itself from a small built-in web server on its own port. */
    SELF_HOST("self-host");

    private final String key;

    Delivery(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    /** Reads the config value; null when it's none of them. */
    public static Delivery of(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (v.equals("selfhost")) {
            return SELF_HOST;
        }
        for (Delivery d : values()) {
            if (d.key.equals(v)) {
                return d;
            }
        }
        return null;
    }
}
