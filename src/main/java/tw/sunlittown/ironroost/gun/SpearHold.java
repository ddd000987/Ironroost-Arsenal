package tw.sunlittown.ironroost.gun;

import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import org.bukkit.inventory.ItemStack;

/**
 * Guns whose base item is a spear. The game holds a spear with the arm half raised and turns the arm with the player's
 * view, which is how a gun fired from the hip should look to others (and in F5). It goes by the item alone, so the pose
 * stays while everything a spear does is taken off the gun: the charge on a right click, the stab on a left click and the
 * long reach would all get in the way of firing and aiming.
 *
 * <p>The drone controller is held the same way.
 */
public final class SpearHold {

    /** Made on first use: the item components need a running server. */
    private static final class Weapon {
        static final DataComponentType[] PARTS = {DataComponentTypes.KINETIC_WEAPON, DataComponentTypes.PIERCING_WEAPON,
                DataComponentTypes.ATTACK_RANGE, DataComponentTypes.MINIMUM_ATTACK_CHARGE, DataComponentTypes.USE_EFFECTS};
    }

    private SpearHold() {
    }

    /** Takes a spear's attacks off a gun item. Any other base item is left as it is. */
    static void disarm(ItemStack item) {
        if (!item.hasData(DataComponentTypes.KINETIC_WEAPON)) {
            return;
        }
        blunt(item);
        // a spear attacks slowly, and the hand comes up as slowly after each change of items or left click
        item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
    }

    /** Takes what a spear does off an item and leaves its attributes as they are. Changes no other item. */
    public static void blunt(ItemStack item) {
        for (DataComponentType part : Weapon.PARTS) {
            if (item.hasData(part)) {
                item.unsetData(part);
            }
        }
    }
}
