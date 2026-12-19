package tw.sunlittown.turrets.rule;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.type.TurretType;

/**
 * A check before a player may place a turret. Later features add rules for blocked worlds, the
 * per-player limit, spacing between turrets and town land.
 */
public interface PlacementRule {

    /** Why not, as a lang key and its placeholders. */
    record Denial(String langKey, Object... placeholders) {
    }

    String id();

    /** Null if allowed. */
    Denial check(Player player, TurretType type, BlockPos pos);
}
