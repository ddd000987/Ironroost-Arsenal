package tw.sunlittown.ironroost.gun.reload;

import java.util.Locale;

/**
 * How a gun's action works (WeaponMechanics' {@code FirearmType}, MIT, see NOTICE). Each type opens and closes at
 * different moments:
 *
 * <ul>
 *   <li>{@link #NONE}: no action; reloading is one timer.</li>
 *   <li>{@link #SLIDE}: shooting the last round locks the slide back; reloading an empty gun opens, loads, closes.</li>
 *   <li>{@link #PUMP}: the pump is worked (open, close) after shots; reloading an empty gun loads, then pumps.</li>
 *   <li>{@link #LEVER}: bolt or lever, worked after shots; reloading an empty gun opens, loads, closes.</li>
 *   <li>{@link #REVOLVER}: every reload opens the cylinder, loads, closes.</li>
 * </ul>
 */
public enum ActionType {
    NONE, SLIDE, PUMP, LEVER, REVOLVER;

    /** True for actions worked by hand after shots (pump and lever). */
    public boolean cyclesAfterShot() {
        return this == PUMP || this == LEVER;
    }

    /** The type for a config value (case doesn't matter), or null if there is none. */
    public static ActionType parse(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
