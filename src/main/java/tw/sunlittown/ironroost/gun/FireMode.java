package tw.sunlittown.ironroost.gun;

import java.util.Locale;

/**
 * How a gun fires while its shoot key is used (WeaponMechanics' selective fire, MIT, see NOTICE): one shot per click,
 * a short burst per click, or shots for as long as the key is held. The key that switches between a gun's allowed modes
 * is {@code shoot.mode-trigger} (the swap-hands key by default).
 */
public enum FireMode {
    SEMI("semi"),
    BURST("burst"),
    AUTO("auto"),
    /** A guided missile flies straight at what it is locked onto. */
    DIRECT("direct"),
    /** A guided missile comes down on it from above. */
    TOP("top");

    private final String key;

    FireMode(String key) {
        this.key = key;
    }

    /** The name in the files and the item data ({@code semi}, {@code burst}, {@code auto}, {@code direct}, {@code top}). */
    public String key() {
        return key;
    }

    /** The mode a file or item names (case and {@code _}/{@code -} don't matter), or null. */
    public static FireMode parse(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (FireMode m : values()) {
            if (m.key.equals(t)) {
                return m;
            }
        }
        return switch (t) {
            case "single", "semi-auto", "semi-automatic" -> SEMI;
            case "full-auto", "automatic" -> AUTO;
            default -> null;
        };
    }
}
