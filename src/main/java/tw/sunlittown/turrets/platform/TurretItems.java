package tw.sunlittown.turrets.platform;

import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.type.TurretType;

/** Makes turret items and recognises them. */
public interface TurretItems {
    /**
     * A turret item. The name and lore are written onto the item in one language (the language of whoever
     * gets it); the plugin itself recognises the item by its stored type, never by its text. A level above 1
     * is stored on the item.
     */
    ItemStack create(TurretType type, int amount, int level, net.kyori.adventure.text.Component name,
                     java.util.List<net.kyori.adventure.text.Component> lore);

    /** The turret type id stored on the item, or null if it isn't a turret item. */
    String typeOf(ItemStack item);

    /** The level stored on a turret item, or 1. */
    default int levelOf(ItemStack item) {
        return 1;
    }

    /** Marks a turret item as taken down from a placed turret (so it gets no starting ammo again). */
    default ItemStack markUsed(ItemStack item) {
        return item;
    }

    /** True for a turret item that came from a turret that was taken down. */
    default boolean isUsed(ItemStack item) {
        return false;
    }
}
