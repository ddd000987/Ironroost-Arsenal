package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Makes menu icons. */
public interface Icons {
    ItemStack icon(String material, Component name, List<Component> lore, boolean glow);

    /** A player head showing that player's skin. */
    ItemStack head(java.util.UUID player, String playerName, Component name, List<Component> lore);

    /**
     * A head wearing a skin texture (a textures.minecraft.net URL), such as a drone's; {@code material} when there is
     * no texture or it can't be used.
     */
    default ItemStack textured(String texture, String material, Component name, List<Component> lore, boolean glow) {
        return icon(material, name, lore, glow);
    }
}
