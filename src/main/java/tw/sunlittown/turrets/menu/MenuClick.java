package tw.sunlittown.turrets.menu;

import org.bukkit.entity.Player;

/** A click in a menu: who, which mouse button, and whether shift was held. */
public record MenuClick(Player player, MenuView view, int slot, boolean right, boolean shift) {
}
