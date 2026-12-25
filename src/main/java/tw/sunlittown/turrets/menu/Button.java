package tw.sunlittown.turrets.menu;

import org.bukkit.inventory.ItemStack;

/** One clickable slot in a menu. */
public interface Button {

    ItemStack icon();

    void click(MenuClick click);

    /** How a click on it sounds, unless what it did has a sound of its own. */
    enum Kind { PLAIN, BACK, SHOWN }

    default Kind kind() {
        return Kind.PLAIN;
    }

    /** A button that leads back. */
    static Button back(ItemStack icon, java.util.function.Consumer<MenuClick> onClick) {
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) { onClick.accept(click); }
            public Kind kind() { return Kind.BACK; }
        };
    }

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
            public Kind kind() { return Kind.SHOWN; }
        };
    }
}
