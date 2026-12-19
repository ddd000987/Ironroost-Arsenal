package tw.sunlittown.turrets.rule;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.Turret;

/**
 * Says whether a player who isn't the owner (or an admin) may open and change a turret's menu.
 * The trusted list adds one of these later.
 */
public interface AccessRule {
    String id();

    boolean mayManage(Player player, Turret turret);
}
