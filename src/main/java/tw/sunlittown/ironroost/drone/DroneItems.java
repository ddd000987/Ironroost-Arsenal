package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/** The drone controller, and drones as items. */
public interface DroneItems {

    /**
     * A new controller, recognised by a mark stored on it (never by its name). It never wears out, and whoever has it
     * in their main hand reaches {@code reach} blocks far.
     */
    ItemStack controller(String material, Component name, List<Component> lore, double reach);

    /** True if the item is a drone controller. */
    boolean isController(ItemStack item);

    /** How the controller looks to somebody who flies their drone by hand: the frame of its lens around their whole screen. */
    enum Frame { NONE, CALM, ALERT }

    /**
     * Puts this frame around the screen of whoever holds the controller, and hides it from their hands; {@code NONE}: it is
     * an ordinary controller again. Only for players with the resource pack. Any other item stays as it is.
     */
    default void frame(ItemStack controller, Frame frame) {
    }

    /** The item in a player's main hand or off hand. */
    ItemStack held(Player player, boolean offHand);

    /** Which drone an item is. {@code levels}: its upgrades in one word, as {@link LooseDrones} writes them. */
    record Mark(UUID unit, String type, boolean broken, String levels) {
    }

    /** {@code look} as the item of a drone; it never stacks and doesn't burn. */
    ItemStack drone(ItemStack look, Mark mark);

    /** The mark of a drone item, or null if the item is none. */
    Mark drone(ItemStack item);

    /** Empties a player's hand. */
    void clearHand(Player player, boolean offHand);

    /** The drones that lie dropped as items in the loaded worlds. */
    default List<Item> lying() {
        return List.of();
    }

    DroneItems NONE = new DroneItems() {
        public ItemStack controller(String material, Component name, List<Component> lore, double reach) { return null; }
        public boolean isController(ItemStack item) { return false; }
        public ItemStack held(Player player, boolean offHand) { return null; }
        public ItemStack drone(ItemStack look, Mark mark) { return look; }
        public Mark drone(ItemStack item) { return null; }
        public void clearHand(Player player, boolean offHand) { }
    };
}
