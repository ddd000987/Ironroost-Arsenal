package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoMatcher;

import java.util.List;
import java.util.Map;

/**
 * Reading and changing what is in a player's inventory, for ammo and upgrade costs. Only the main
 * inventory (slots 0-35) and the off hand (slot 40) are used, never armour.
 */
public interface PlayerItems {

    /** Slot number of the off hand in a player's inventory. */
    int OFF_HAND = 40;

    /**
     * Not a slot: the item on the player's cursor in an open menu. {@link #slot} and {@link #takeSlot} take it;
     * counting and taking "from the inventory" never do.
     */
    int CURSOR = -2;

    /**
     * What is in one slot. {@code ammoId} is the ammo code this plugin stored on it (null if none); {@code badMark}
     * is true when it carries this plugin's ammo mark but the mark can't be read as a code (another type of data,
     * blank), and then it is no ammo at all. {@code tagged} is true for any item that isn't an ordinary one of its
     * material: made by this plugin (turret items too) or another plugin (stored data), renamed, with lore, a
     * custom model or enchantments. Plain-material matching skips them, so ammo and item costs never take another
     * plugin's special items.
     */
    record Stack(String material, String ammoId, int amount, boolean tagged, boolean badMark) {
        public Stack(String material, String ammoId, int amount, boolean tagged) {
            this(material, ammoId, amount, tagged, false);
        }
    }

    /** Which items count: a plain material (ammoId null), or one of this plugin's ammo items. */
    record ItemMatch(String material, String ammoId) {
        public static ItemMatch plain(String material) {
            return new ItemMatch(material, null);
        }

        public static ItemMatch of(AmmoItem a) {
            return a.custom() ? new ItemMatch(a.material(), a.id()) : plain(a.material());
        }

        /** True if the item is this one (for ammo, by the shared rule of {@link AmmoMatcher}). */
        public boolean matches(Stack s) {
            if (s == null || s.amount() <= 0 || s.badMark()) {
                return false;
            }
            if (ammoId != null) {
                return ammoId.equals(s.ammoId()) && material.equals(s.material());
            }
            return !s.tagged() && material.equals(s.material());
        }
    }

    /** What an ammo bag holds: ammo code -> items, the kind put in last at the end. */
    record Bag(String id, Map<String, Integer> holds) {
        public Bag {
            holds = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(holds));
        }
    }

    /** The ammo bag this item is, or null. */
    Bag bag(ItemStack item);

    /**
     * An ammo bag with these contents: {@code old} with its look renewed, or a new item when it is null. {@code shown}
     * (may be null) is put into the bundle for its bar only: it is marked, see {@link #isStandIn}.
     */
    ItemStack bag(ItemStack old, AmmoItem kind, Map<String, Integer> holds, ItemStack shown,
                  net.kyori.adventure.text.Component name, List<net.kyori.adventure.text.Component> lore);

    /** The items lying in a bundle itself, apart from stand-ins (put there by a creative client). */
    List<ItemStack> inBundle(ItemStack bundle);

    /** True for one of the worthless items that only draw an ammo bag's bar. */
    boolean isStandIn(ItemStack item);

    /** What an item is, by the rules of {@link #slot}; null for none. */
    Stack describe(ItemStack item);

    /** The item in slot 0-35 or the off hand, or null. */
    ItemStack item(Player p, int slot);

    /** Puts an item in slot 0-35 or the off hand. */
    void setItem(Player p, int slot, ItemStack item);

    /** The item in a slot of the player's inventory, or null if it is empty. */
    Stack slot(Player p, int slot);

    /** Takes up to {@code max} items from one slot; returns how many were taken. */
    int takeSlot(Player p, int slot, int max);

    /** How many matching items the player carries. */
    int count(Player p, ItemMatch match);

    /** Takes up to {@code max} matching items; returns how many were taken. */
    int take(Player p, ItemMatch match, int max);

    /**
     * How many more items like {@code sample} fit in the player's main inventory (slots 0-35): free slots and the
     * room left on stacks of the same item. Used to keep in a unit what a player couldn't carry.
     */
    int room(Player p, ItemStack sample);

    /**
     * Empty slots in the player's main inventory (slots 0-35). With {@link #room} this tells how much of the room for
     * one item is shared with other items (empty slots) and how much is only on its own stacks, so taking out several
     * kinds at once never counts the same empty slot twice.
     */
    int emptySlots(Player p);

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
