package tw.sunlittown.turrets.model;

import org.bukkit.Location;

/**
 * The horizontal direction a placed turret faces (a Minecraft yaw: 0 = south, 90 = west), snapped to eight directions
 * and kept in {@link Turret#data()}. Purely visual.
 */
public final class Facing {

    /** The {@link Turret#data()} key. */
    public static final String KEY = "facing";

    private Facing() {
    }

    /** The nearest of the eight directions, 0 to 315 degrees. */
    public static int snap(float yaw) {
        return Math.floorMod(Math.round(yaw / 45f), 8) * 45;
    }

    /** Turns the turret towards whoever looks at it from {@code viewer}: the opposite of the way they look. */
    public static void set(Turret t, Location viewer) {
        if (viewer != null) {
            t.data().put(KEY, Integer.toString(snap(viewer.getYaw() + 180f)));
        }
    }

    /** The turret's direction; south when none (or nonsense) is stored. */
    public static float of(Turret t) {
        String raw = t.data().get(KEY);
        if (raw == null) {
            return 0f;
        }
        try {
            float yaw = Float.parseFloat(raw);
            return Float.isFinite(yaw) ? yaw : 0f;
        } catch (NumberFormatException e) {
            return 0f;
        }
    }
}
