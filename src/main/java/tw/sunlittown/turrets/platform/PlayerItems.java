package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.ammo.AmmoItem;

import java.util.List;

/**
 * Reading and changing what is in a player's inventory, for ammo and upgrade costs. Only the main
 * inventory (slots 0-35) and the off hand (slot 40) are used, never armour.
 */
public interface PlayerItems {

    /** Slot number of the off hand in a player's inventory. */
    int OFF_HAND = 40;

    /**
     * What is in one slot. {@code ammoId} is set for ammo items this plugin made; {@code tagged} is true for
     * any item that isn't an ordinary one of its material: made by this plugin (turret items too) or another
     * plugin (stored data), renamed, with lore, a custom model or enchantments. Plain-material matching skips
     * them, so ammo and item costs never take another plugin's special items.
     */
    record Stack(String material, String ammoId, int amount, boolean tagged) {
    }

    /** Which items count: a plain material (ammoId null), or one of this plugin's ammo items. */
    record ItemMatch(String material, String ammoId) {
        public static ItemMatch plain(String material) {
            return new ItemMatch(material, null);
        }

        public static ItemMatch of(AmmoItem a) {
            return a.custom() ? new ItemMatch(a.material(), a.id()) : plain(a.material());
        }

        public boolean matches(Stack s) {
            if (s == null || s.amount() <= 0) {
                return false;
            }
            if (ammoId != null) {
                return ammoId.equals(s.ammoId());
            }
            return !s.tagged() && material.equals(s.material());
        }
    }

    /** The item in a slot of the player's inventory, or null if it is empty. */
    Stack slot(Player p, int slot);

    /** Takes up to {@code max} items from one slot; returns how many were taken. */
    int takeSlot(Player p, int slot, int max);

    /** How many matching items the player carries. */
    int count(Player p, ItemMatch match);

    /** Takes up to {@code max} matching items; returns how many were taken. */
    int take(Player p, ItemMatch match, int max);

    /** A plain item of a material. */
    ItemStack plain(String material, int amount);

    /**
     * One of this plugin's custom ammo items, with its name (null = the item's own name) and lore written
     * on it in one language. The plugin recognises it by a stored mark, never by its text.
     */
    ItemStack ammo(AmmoItem item, int amount, net.kyori.adventure.text.Component name,
                   List<net.kyori.adventure.text.Component> lore);

    /** How many of this material fit in one stack. */
    int maxStack(String material);

    /** True if the name is a real item. */
    boolean isItem(String material);

    /** The name a player sees for a material (translated by their game). */
    Component materialName(String material);
}
