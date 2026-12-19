package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Makes menu icons. */
public interface Icons {
    ItemStack icon(String material, Component name, List<Component> lore, boolean glow);

    /** A player head showing that player's skin. */
    ItemStack head(java.util.UUID player, String playerName, Component name, List<Component> lore);
}
