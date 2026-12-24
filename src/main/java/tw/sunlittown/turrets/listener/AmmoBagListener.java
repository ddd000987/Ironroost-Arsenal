package tw.sunlittown.turrets.listener;

import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.ammo.AmmoBagItems;
import tw.sunlittown.turrets.platform.Platform;

import java.util.Set;

/**
 * Ammo bags are clicked like the bundles they are: ammo clicked onto a bag, or a bag onto ammo, goes in; a right click
 * takes a stack out. The game's own bundle never gets to work on them, because what it holds are only the stand-ins of
 * the bar (see {@link AmmoBagItems}). Where one gets out all the same, it is removed.
 */
public final class AmmoBagListener implements Listener {

    /** Inventories items may be put in and taken from freely; elsewhere (a result, an anvil…) bags aren't used. */
    private static final Set<String> STORAGE = Set.of("CHEST", "ENDER_CHEST", "BARREL", "SHULKER_BOX", "HOPPER", "DROPPER",
            "DISPENSER");

    private final Platform platform;
    private final AmmoBagItems bags;

    public AmmoBagListener(Platform platform, AmmoBagItems bags) {
        this.platform = platform;
        this.bags = bags;
    }

    private static boolean storage(InventoryClickEvent e) {
        var inv = e.getClickedInventory();
        if (inv == null) {
            return false;
        }
        String type = inv.getType().name();
        return STORAGE.contains(type) || type.equals("PLAYER") && (e.getSlotType() == InventoryType.SlotType.CONTAINER
                || e.getSlotType() == InventoryType.SlotType.QUICKBAR);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        if (e instanceof InventoryCreativeEvent creative) {
            onCreative(creative);
            return;
        }
        ItemStack cursor = e.getCursor();
        ItemStack item = e.getCurrentItem();
        if (platform.inventories().isStandIn(item)) {
            e.setCancelled(true);
            e.setCurrentItem(null);
            return;
        }
        boolean left = e.getClick() == ClickType.LEFT;
        if (e.getRawSlot() < 0 || !left && e.getClick() != ClickType.RIGHT) {
            return;
        }
        AmmoBagItems.Clicked c = bags.click(left, item, cursor, storage(e));
        if (c != null) {
            e.setCancelled(true); // the game's own bundle would move the stand-ins
            if (c.changed()) {
                e.setCurrentItem(c.slot());
                p.setItemOnCursor(c.cursor());
            }
        }
    }

    /** In the creative inventory the client does the clicking and tells the server what came of it. */
    private void onCreative(InventoryCreativeEvent e) {
        if (platform.inventories().isStandIn(e.getCursor())) {
            e.setCancelled(true);
        } else if (bags.isBag(e.getCursor())) {
            e.setCursor(bags.absorb(e.getCursor()));
        }
    }

    /**
     * A right click that slips a little is a drag over one slot, and the server then lets the bundle put its stack down
     * without an {@link InventoryClickEvent}: the stand-ins are changed for the ammo they stand for.
     */
    @EventHandler
    public void onSlot(io.papermc.paper.event.player.PlayerInventorySlotChangeEvent e) {
        if (!platform.inventories().isStandIn(e.getNewItemStack())) {
            return;
        }
        Player p = e.getPlayer();
        int slot = e.getSlot();
        platform.nextTick(() -> {
            if (!platform.inventories().isStandIn(p.getInventory().getItem(slot))) {
                return;
            }
            AmmoBagItems.Taken t = bags.takeOut(p.getItemOnCursor());
            p.getInventory().setItem(slot, t == null ? null : t.out());
            if (t != null) {
                p.setItemOnCursor(t.bag());
            }
        });
    }

    /** A bundle that burns spills what is in it. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent e) {
        if (platform.inventories().isStandIn(e.getEntity().getItemStack())) {
            e.setCancelled(true);
        }
    }

    /** The clicked block still works; only the bundle doesn't empty itself. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction().isRightClick() && bags.isBag(e.getItem())) {
            e.setUseItemInHand(Event.Result.DENY);
        }
    }

    private boolean anyBag(ItemStack[] items) {
        for (ItemStack item : items) {
            if (bags.isBag(item)) {
                return true;
            }
        }
        return false;
    }

    /** Bundles can be dyed. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        if (anyBag(e.getInventory().getMatrix())) {
            e.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Container c && anyBag(c.getInventory().getContents())) {
            e.setCancelled(true);
        }
    }
}
