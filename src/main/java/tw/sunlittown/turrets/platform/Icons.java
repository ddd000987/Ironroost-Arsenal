package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Makes menu icons. */
public interface Icons {
    ItemStack icon(String material, Component name, List<Component> lore, boolean glow);

    /**
     * An icon shown as a stack: {@code amount} of {@code material}, with an item model if one is given (for the ammo
     * bays).
     */
    default ItemStack stack(String material, String itemModel, int amount, Component name, List<Component> lore,
                            boolean glow) {
        return icon(material, name, lore, glow);
    }

    /** Apply a bundled inventory look to a display-only button. Never give it a usable item mark. */
    default ItemStack gear(ItemStack icon, String id, String model) {
        return icon;
    }

    /** A player head showing that player's skin. */
    ItemStack head(java.util.UUID player, String playerName, Component name, List<Component> lore);

    /**
     * A head wearing a skin texture (a textures.minecraft.net URL), such as a drone's; {@code material} when there is
     * no texture or it can't be used.
     */
    default ItemStack textured(String texture, String material, Component name, List<Component> lore, boolean glow) {
        return icon(material, name, lore, glow);
    }

    /**
     * A drone type's head: its own skin, or, with a plain player head, the resource pack's model of a bundled type.
     */
    default ItemStack drone(String type, String texture, String material, Component name, List<Component> lore,
                            boolean glow) {
        ItemStack icon = textured(texture, material, name, lore, glow);
        return texture == null || texture.isBlank() ? gear(icon, "drone/" + type, null) : icon;
    }
}
