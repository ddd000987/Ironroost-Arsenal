package tw.sunlittown.turrets.listener;

import org.bukkit.NamespacedKey;
import org.bukkit.block.Container;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.platform.BukkitPlatform;

/**
 * The infinite ammo box is only that: it can't be placed, used or crafted with as the vanilla item it looks like.
 * Arsenal vouchers can't be crafted with either.
 */
public final class AmmoBoxListener implements Listener {

    private final NamespacedKey key;

    public AmmoBoxListener(Plugin plugin) {
        this.key = new NamespacedKey(plugin, BukkitPlatform.AMMO_KEY);
    }

    boolean isBox(ItemStack item) {
        return is(AmmoCatalog.BOX_ID, item);
    }

    private boolean is(String id, ItemStack item) {
        if (item == null || item.isEmpty()) {
            return false;
        }
        var data = item.getPersistentDataContainer();
        return data.has(key, PersistentDataType.STRING) && id.equals(data.get(key, PersistentDataType.STRING));
    }

    private boolean noIngredient(ItemStack[] items) {
        for (ItemStack item : items) {
            if (isBox(item) || is(AmmoCatalog.VOUCHER.id(), item)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isBox(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    /** The clicked block (a door, a turret) still works; only the item does nothing. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        if (isBox(e.getItem())) {
            e.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (isBox(e.getPlayer().getInventory().getItem(e.getHand()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        if (noIngredient(e.getInventory().getMatrix())) {
            e.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Container c && noIngredient(c.getInventory().getContents())) {
            e.setCancelled(true);
        }
    }
}
