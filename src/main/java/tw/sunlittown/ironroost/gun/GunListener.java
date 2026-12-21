package tw.sunlittown.ironroost.gun;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Server events for guns (WeaponMechanics' trigger and weapon listeners and MechanicsCore's equip listener, MIT, see
 * NOTICE, rewritten): each handler reads the event, hands it to {@link GunsCore} and cancels it when the gun took it.
 * <p>
 * Priorities: the keys are read at LOW, before Ironroost's drone listener (HIGH): a gun that uses the swap-hands key
 * cancels the event, so the drone hotkey leaves it alone (plan risk R8); a gun that doesn't lets the drone hotkey have
 * the key, and only then (HIGHEST) keeps the gun from moving to the off hand. A player leaving is handled at LOWEST, so
 * magazines are on the items before inventory sync plugins save them (plan 8).
 */
public final class GunListener implements Listener {

    private final GunsCore guns;

    public GunListener(GunsCore guns) {
        this.guns = guns;
    }

    // ------------------------------------------------------------------ keys

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action == Action.PHYSICAL || e.getHand() == null) {
            return;
        }
        Player p = e.getPlayer();
        GunType type = guns.typeInHand(p);
        if (type == null) {
            return;
        }
        if (e.getHand() == EquipmentSlot.OFF_HAND) {
            // the main hand's event comes too and is the one read; the off hand item must not be used meanwhile
            e.setCancelled(true);
            return;
        }
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (!guns.input(p, right ? GunTrigger.Key.RIGHT_CLICK : GunTrigger.Key.LEFT_CLICK).handled()) {
            return;
        }
        if (action == Action.RIGHT_CLICK_BLOCK && !type.cancel().blockInteractions()) {
            e.setUseItemInHand(Event.Result.DENY); // the block (a door, a button) still works
        } else {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) {
            if (guns.typeInHand(e.getPlayer()) != null) {
                e.setCancelled(true);
            }
            return;
        }
        if (guns.input(e.getPlayer(), GunTrigger.Key.RIGHT_CLICK).handled()) {
            e.setCancelled(true);
        }
    }

    /** Right-clicking an armour stand comes as this event; the same press is read once ({@link GunHolder}). */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent e) {
        onInteractEntity(e);
    }

    /** A gun is no club: a left click on an entity is the left-click key, and no hit. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (guns.input(e.getPlayer(), GunTrigger.Key.LEFT_CLICK).handled()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (guns.dropKey(e.getPlayer(), e.getItemDrop().getItemStack())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        if (guns.typeInHand(e.getPlayer()) != null && guns.input(e.getPlayer(), GunTrigger.Key.SWAP_HANDS).handled()) {
            e.setCancelled(true);
        }
    }

    /** After the drone hotkey had its turn: a gun with {@code cancel.swap-hands} still stays in the main hand. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHandsLast(PlayerSwapHandItemsEvent e) {
        if (guns.keepsGunInHand(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (guns.blocksBreaking(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ taking guns in hand and letting them go

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlotChange(PlayerItemHeldEvent e) {
        guns.slotChanged(e.getPlayer(), e.getNewSlot());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        guns.inventoryClicked(p);
        if (e instanceof InventoryCreativeEvent c && !c.isCancelled()) {
            ItemStack cursor = c.getCursor();
            if (guns.creativeItem(p, cursor)) {
                c.setCursor(cursor);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) {
            guns.inventoryOpened(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        guns.died(e.getPlayer(), e.getDrops());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        guns.playerJoined(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        guns.playerLeft(e.getPlayer());
    }
}
