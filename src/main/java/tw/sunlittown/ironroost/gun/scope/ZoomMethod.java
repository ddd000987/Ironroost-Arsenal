package tw.sunlittown.ironroost.gun.scope;

import tw.sunlittown.ironroost.gun.ZoomMath;

import java.util.Locale;

/**
 * How scopes narrow the view (plan 6.4, config.yml {@code guns.zoom.method}).
 * <ul>
 *   <li>{@link #AUTO}: {@link #PACKETEVENTS} when PacketEvents is installed and enabled, otherwise {@link #ATTRIBUTE}
 *       (the user's decision D3: no plugin needed, PacketEvents used when it's there).</li>
 *   <li>{@link #ATTRIBUTE}: a movement speed modifier; the player slows down while zoomed, at most about 1.8x.</li>
 *   <li>{@link #WALKSPEED}: the player's walk speed plus a modifier that puts their speed back, no slowdown, 1 to 5/3x
 *       and 2.5 to 10x (found in the G00 review; opt-in until tried on a client, see the G04 record in the plan).</li>
 *   <li>{@link #PACKETEVENTS}: made-up abilities packets through PacketEvents, no slowdown, 1 to 10x; without
 *       PacketEvents it falls back to {@link #ATTRIBUTE}.</li>
 * </ul>
 */
public enum ZoomMethod {
    AUTO,
    ATTRIBUTE,
    WALKSPEED,
    PACKETEVENTS;

    /** The config name: auto, attribute, walkspeed, packetevents. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The method of a config name, or null. */
    public static ZoomMethod parse(String s) {
        if (s == null) {
            return null;
        }
        String k = s.trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        for (ZoomMethod m : values()) {
            if (m.key().equals(k)) {
                return m;
            }
        }
        return null;
    }

    /**
     * The method really used for {@code wanted}: {@link #AUTO} and {@link #PACKETEVENTS} need PacketEvents and fall back
     * to {@link #ATTRIBUTE} without it.
     */
    public static ZoomMethod resolve(ZoomMethod wanted, boolean packetEvents) {
        return switch (wanted) {
            case AUTO, PACKETEVENTS -> packetEvents ? PACKETEVENTS : ATTRIBUTE;
            default -> wanted;
        };
    }

    /** How much narrower the view really gets for zoom level {@code level} with this method (a resolved method). */
    public double reach(double level) {
        return switch (this) {
            case ATTRIBUTE -> ZoomMath.attributeZoom(level);
            case WALKSPEED -> ZoomMath.walkSpeedLevel(level, ZoomMath.BASE_WALK_SPEED);
            default -> level;
        };
    }
}
