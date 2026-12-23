package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.UUID;

/** The floating text above turrets (a text display entity per turret). */
public interface Holograms {

    /** How the text looks. background is ARGB; useDefaultBackground means the game's grey box. */
    record Style(double height, String billboard, boolean shadow, boolean seeThrough, boolean useDefaultBackground,
                 int background, float scale, int lineWidth, float viewRange) {
        public Style raised(double blocks) {
            return new Style(height + blocks, billboard, shadow, seeThrough, useDefaultBackground, background, scale,
                    lineWidth, viewRange);
        }
    }

    /**
     * Shows or changes the text above one turret. visibleToAll false means nobody sees it until
     * {@link #show} is called for them. Returns true if a new entity was made (earlier per-player
     * visibility is then gone).
     */
    boolean update(UUID turret, BlockPos pos, Component text, Style style, boolean visibleToAll);

    void remove(UUID turret);

    /** The turret at this position was taken away: also removes texts of it that are no longer tracked. */
    default void forget(UUID turret, BlockPos pos) {
        remove(turret);
    }

    void removeAll();

    /** Shows or hides one turret's text for one player. */
    void show(UUID turret, Player player, boolean visible);

    /** The block the player is looking at within a distance, or null. */
    BlockPos lookingAt(Player player, double maxDistance);
}
