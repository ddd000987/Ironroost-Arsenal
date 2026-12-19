package tw.sunlittown.turrets.menu;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Marks an inventory as one of our menus and remembers what it shows. */
public final class MenuHolder implements InventoryHolder {

    private MenuView view;
    private Inventory inventory;

    public MenuHolder(MenuView view) {
        this.view = view;
    }

    public MenuView view() {
        return view;
    }

    public void setView(MenuView view) {
        this.view = view;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
