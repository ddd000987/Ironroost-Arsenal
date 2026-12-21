package tw.sunlittown.ironroost.gun.scope;

import org.bukkit.entity.Player;

/**
 * One way of zooming a player's view on a real server ({@link ZoomMethod}). Main thread only. Every method must
 * leave the player as it found them once the zoom ends, and {@link #restore} must undo whatever a crash left behind.
 */
public interface ZoomDriver {

    /** The method this driver carries out. */
    ZoomMethod method();

    /** Zooms the view to {@code level} (1 to 10); 0 ends the zoom. Calling it again changes the level. */
    void zoom(Player p, double level);

    /** Lets the player see in the dark while zoomed, or takes that away again (only what this driver added). */
    void nightVision(Player p, boolean on);

    /** The player joined: undoes anything a zoom left on them when the server stopped without ending it. */
    default void restore(Player p) {
    }

    /** This driver is no longer used (the method changed, PacketEvents went away). */
    default void close() {
    }
}
