package tw.sunlittown.turrets.menu;

import org.bukkit.inventory.ItemStack;

/** One clickable slot in a menu. */
public interface Button {

    ItemStack icon();

    void click(MenuClick click);

    static Button of(ItemStack icon, java.util.function.Consumer<MenuClick> onClick) {
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) { onClick.accept(click); }
        };
    }

    /** A button that only shows something. */
    static Button display(ItemStack icon) {
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) { }
        };
    }
}
