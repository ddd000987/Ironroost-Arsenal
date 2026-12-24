package tw.sunlittown.ironroost.core;

import java.util.Locale;

/**
 * The kinds of unit. A turret and a drone may share a type id (both have "healing"); the kind tells them apart.
 * {@link #LOOSE_DRONE} is only ever stored: a drone that is in nobody's bay but an item, or stands on the ground.
 */
public enum UnitKind {
    TURRET, DRONE, LOOSE_DRONE;

    /** Lower-case name, used in keys such as {@code turret:healing}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
