package tw.sunlittown.ironroost.gun;

import java.util.Locale;

/**
 * A key that can start a gun action (WeaponMechanics' {@code TriggerType}, MIT, see NOTICE, cut down to the keys a gun
 * uses in Ironroost-Arsenal): a {@link Key} pressed, either whatever the player is doing or only while sneaking.
 * <p>
 * A plain trigger ({@code right-click}) works while sneaking too, so a player can shoot while crouched; a sneaking
 * trigger ({@code sneak-swap-hands}) wins over the plain one of the same key while sneaking ({@link GunKeys#actionFor}).
 */
public enum GunTrigger {
    NONE(null, false),
    RIGHT_CLICK(Key.RIGHT_CLICK, false),
    LEFT_CLICK(Key.LEFT_CLICK, false),
    DROP(Key.DROP, false),
    SWAP_HANDS(Key.SWAP_HANDS, false),
    SNEAK_RIGHT_CLICK(Key.RIGHT_CLICK, true),
    SNEAK_LEFT_CLICK(Key.LEFT_CLICK, true),
    SNEAK_DROP(Key.DROP, true),
    SNEAK_SWAP_HANDS(Key.SWAP_HANDS, true);

    /** A key the player pressed while holding a gun, as the listener reads it from the server's events. */
    public enum Key {
        /** Use (right mouse button), on air, a block or an entity. */
        RIGHT_CLICK,
        /** Attack (left mouse button), on air, a block or an entity. */
        LEFT_CLICK,
        /** Drop (Q) while no inventory screen is open. */
        DROP,
        /** Swap hands (F). */
        SWAP_HANDS
    }

    private final Key key;
    private final boolean sneaking;

    GunTrigger(Key key, boolean sneaking) {
        this.key = key;
        this.sneaking = sneaking;
    }

    /** The key, or null for {@link #NONE}. */
    public Key key() {
        return key;
    }

    /** True if it only works while sneaking. */
    public boolean sneaking() {
        return sneaking;
    }

    /** The name in the files: {@code right-click}, {@code sneak-swap-hands}, {@code none} … */
    public String configName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The trigger for {@code key}, plain or sneaking. */
    public static GunTrigger of(Key key, boolean sneaking) {
        for (GunTrigger t : values()) {
            if (t.key == key && t.sneaking == sneaking) {
                return t;
            }
        }
        throw new IllegalArgumentException(String.valueOf(key));
    }

    /**
     * The trigger a file names, or null if unknown. Accepts the WeaponMechanics spellings too ({@code DROP_ITEM},
     * {@code right_click}); "q" and "f" are read as the drop and swap-hands keys.
     */
    public static GunTrigger parse(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
        boolean sneak = false;
        for (String prefix : new String[] {"sneak-", "sneaking-", "shift-"}) {
            if (t.startsWith(prefix)) {
                sneak = true;
                t = t.substring(prefix.length());
                break;
            }
        }
        if (t.equals("none") || t.equals("off") || t.isEmpty()) {
            return sneak ? null : NONE;
        }
        Key key = switch (t) {
            case "right-click", "right", "use" -> Key.RIGHT_CLICK;
            case "left-click", "left", "attack" -> Key.LEFT_CLICK;
            case "drop", "drop-item", "q" -> Key.DROP;
            case "swap-hands", "swap-hand-items", "swap", "f" -> Key.SWAP_HANDS;
            default -> null;
        };
        return key == null ? null : of(key, sneak);
    }
}
