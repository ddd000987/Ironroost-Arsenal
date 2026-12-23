package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;

/** Points in different worlds have no distance between them: asked before anything measures one. */
public final class Worlds {

    private Worlds() {
    }

    /** True if both points are in the same world (null worlds count as the same, for tests). */
    public static boolean same(Location a, Location b) {
        return a.getWorld() == null || b.getWorld() == null || a.getWorld().equals(b.getWorld());
    }
}
