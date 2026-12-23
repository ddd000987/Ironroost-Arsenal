package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;

import java.util.function.Predicate;

/**
 * Guns are never an ingredient (plan 9.2, G01): a gun's base item is an ordinary item (a feather by default), so without
 * this a crafting table would turn a gun into arrows, a smithing table or grindstone would take it, a villager would
 * buy it and a furnace would burn it, and the gun would be gone. The listener asks here for every recipe-like screen.
 */
public final class GunIngredients {

    private GunIngredients() {
    }

    /** True if any of the items is a gun. */
    public static boolean anyGun(Predicate<ItemStack> isGun, ItemStack... items) {
        if (items == null) {
            return false;
        }
        for (ItemStack i : items) {
            if (i != null && isGun.test(i)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True if a screen that makes a result from its slots must make none. An anvil may rename a gun (a gun in the first
     * slot and nothing in the second: the item stays the same gun); a gun as the anvil's second item, a gun in the first
     * slot with anything in the second (an anvil "repair" or enchantment would tamper with the item's durability bar,
     * which shows the magazine), or a gun anywhere in any other such screen, gives no result.
     */
    public static boolean blocksResult(boolean anvil, ItemStack[] slots, Predicate<ItemStack> isGun) {
        if (anvil) {
            if (slots.length < 2 || slots[1] == null || slots[1].isEmpty()) {
                return false;
            }
            return isGun.test(slots[1]) || slots[0] != null && isGun.test(slots[0]);
        }
        return anyGun(isGun, slots);
    }
}
