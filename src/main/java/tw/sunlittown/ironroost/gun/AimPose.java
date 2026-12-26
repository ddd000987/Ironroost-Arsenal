package tw.sunlittown.ironroost.gun;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ChargedProjectiles;
import io.papermc.paper.datacomponent.item.SwingAnimation;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * The two-handed pose of a player who aims ({@code guns.aim-pose}). The game holds both arms out in front for a loaded
 * crossbow only, so clients are told that the off hand holds one that has no model and can't be seen. It is only ever
 * sent, never put in an inventory: the real off hand item stays where it is and is shown again when the zoom ends.
 *
 * <p>The crossbow is in the off hand and not in the gun's place because the client would otherwise fire it itself on
 * every right click, which drops the gun out of the first person view at each shot.
 */
public final class AimPose {

    private static final NamespacedKey MARK = new NamespacedKey(ModelMode.NAMESPACE, "aim_pose");

    /** Made on first use: the item components need a running server. */
    private static final class Shown {
        static final ItemStack CROSSBOW = crossbow();
        static final SwingAnimation STILL = SwingAnimation.swingAnimation()
                .type(SwingAnimation.Animation.NONE).duration(0).build();
    }

    private AimPose() {
    }

    private static ItemStack crossbow() {
        ItemStack item = ItemStack.of(Material.CROSSBOW);
        item.editPersistentDataContainer(data -> data.set(MARK, PersistentDataType.BOOLEAN, true));
        item.setData(DataComponentTypes.CHARGED_PROJECTILES,
                ChargedProjectiles.chargedProjectiles().add(ItemStack.of(Material.ARROW)).build());
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        item.unsetData(DataComponentTypes.ITEM_MODEL); // no model at all: nothing is drawn
        return item;
    }

    /** Shows the pose, or the real off hand item again, to the player ({@code F5}) and to everyone who sees them. */
    static void show(Player p, boolean on, boolean others) {
        ItemStack item = on ? Shown.CROSSBOW : p.getInventory().getItemInOffHand();
        p.sendEquipmentChange(p, EquipmentSlot.OFF_HAND, item);
        if (others) {
            for (Player viewer : p.getTrackedBy()) {
                viewer.sendEquipmentChange(p, EquipmentSlot.OFF_HAND, item);
            }
        }
    }

    /** True for the unseen crossbow: a creative client sends back whatever its slots show. */
    static boolean is(ItemStack item) {
        return item != null && item.getType() == Material.CROSSBOW && item.getPersistentDataContainer().has(MARK);
    }

    /** Stops the arm swing of clicks with this item. Returns false if it already has none. */
    public static boolean stillArm(ItemStack item) {
        if (Shown.STILL.equals(item.getData(DataComponentTypes.ATTACK_ANIMATION))
                && Shown.STILL.equals(item.getData(DataComponentTypes.INTERACT_ANIMATION))) {
            return false;
        }
        item.setData(DataComponentTypes.ATTACK_ANIMATION, Shown.STILL);
        item.setData(DataComponentTypes.INTERACT_ANIMATION, Shown.STILL);
        return true;
    }
}
