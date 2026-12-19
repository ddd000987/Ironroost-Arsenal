package tw.sunlittown.ironroost.core;

import java.util.Locale;

/** The two kinds of unit. A turret and a drone may share a type id (both have "healing"); the kind tells them apart. */
public enum UnitKind {
    TURRET, DRONE;

    /** Lower-case name, used in keys such as {@code turret:healing}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
