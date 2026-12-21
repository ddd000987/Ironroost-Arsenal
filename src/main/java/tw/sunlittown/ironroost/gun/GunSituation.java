package tw.sunlittown.ironroost.gun;

import java.util.Locale;

/**
 * What a player is doing, for the {@code deny-when:} and {@code only-when:} lists of a gun's actions (WeaponMechanics'
 * {@code Circumstance}, MIT, see NOTICE). {@link GunHolder#situations} says which are true at the moment.
 */
public enum GunSituation {
    RELOADING,
    ZOOMING,
    SNEAKING,
    STANDING,
    WALKING,
    RIDING,
    SPRINTING,
    SWIMMING,
    IN_MIDAIR,
    GLIDING,
    AMMO_EMPTY;

    /** The name in the files ({@code in-midair}). */
    public String configName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The situation a file names (case and {@code _}/{@code -} don't matter), or null. */
    public static GunSituation parse(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (t.equals("IN_MID_AIR") || t.equals("MIDAIR") || t.equals("JUMPING")) {
            return IN_MIDAIR;
        }
        try {
            return valueOf(t);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
