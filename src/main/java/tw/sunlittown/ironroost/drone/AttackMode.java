package tw.sunlittown.ironroost.drone;

import java.util.Locale;

/** What a drone attacks on its own: one setting per drone. Whoever attacks its owner always comes first. */
public enum AttackMode {
    /** Whatever its target switches allow. */
    ALERT,
    /** Only whoever its owner attacks and whoever attacks its owner ({@link GuardDuty}). */
    GUARD,
    /** Nothing. Its owner can still aim it by hand. */
    HOLD;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The mode with this key, or null. */
    public static AttackMode parse(String key) {
        for (AttackMode m : values()) {
            if (m.key().equalsIgnoreCase(key)) {
                return m;
            }
        }
        return null;
    }

    /** The one after this one in the menu's cycle, or before it. */
    public AttackMode next(boolean backwards) {
        return values()[Math.floorMod(ordinal() + (backwards ? -1 : 1), values().length)];
    }
}
