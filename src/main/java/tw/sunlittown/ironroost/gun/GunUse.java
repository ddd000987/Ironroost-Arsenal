package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;

/**
 * One use of a gun key, as a {@link GunActionHandler} gets it.
 *
 * @param stack the gun as kept in memory (the newest magazine count)
 * @param slot its inventory slot
 * @param tick the plugin clock's tick
 */
public record GunUse(Player player, GunHolder holder, GunType type, GunStack stack, int slot, GunAction action,
                     GunTrigger.Key key, long tick) {
}
