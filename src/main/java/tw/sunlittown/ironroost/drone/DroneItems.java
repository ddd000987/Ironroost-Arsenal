package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** The drone controller item. */
public interface DroneItems {

    /** A new controller, recognised by a mark stored on it (never by its name). */
    ItemStack controller(String material, Component name, List<Component> lore);

    /** True if the item is a drone controller. */
    boolean isController(ItemStack item);

    /** The item in a player's main hand or off hand. */
    ItemStack held(Player player, boolean offHand);

    /** Wears down the controller in that hand by this much durability (0 = nothing). */
    void wear(Player player, boolean offHand, int amount);

    DroneItems NONE = new DroneItems() {
        public ItemStack controller(String material, Component name, List<Component> lore) { return null; }
        public boolean isController(ItemStack item) { return false; }
        public ItemStack held(Player player, boolean offHand) { return null; }
        public void wear(Player player, boolean offHand, int amount) { }
    };
}
