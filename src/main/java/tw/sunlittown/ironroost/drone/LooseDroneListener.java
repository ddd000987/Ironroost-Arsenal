package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** What players do with drones as items; {@link LooseDrones} decides and does the rest. */
public final class LooseDroneListener implements Listener {

    private final LooseDrones loose;

    public LooseDroneListener(LooseDrones loose) {
        this.loose = loose;
    }

    private boolean isDrone(ItemStack item) {
        return item != null && loose.mark(item) != null;
    }

    /** Right click: into the bay, or on a block: stand it there. A chest or door still opens, unless its user sneaks. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick() || !isDrone(e.getItem())) {
            return;
        }
        Player p = e.getPlayer();
        boolean refused = e.getAction() == Action.RIGHT_CLICK_BLOCK && e.useInteractedBlock() == Event.Result.DENY;
        e.setUseItemInHand(Event.Result.DENY);
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        Block block = e.getClickedBlock();
        if (e.getAction() == Action.RIGHT_CLICK_AIR || block == null) {
            loose.putIn(p, offHand);
            return;
        }
        if (refused || block.getType().isInteractable() && !p.isSneaking()) {
            return;
        }
        e.setUseInteractedBlock(Event.Result.DENY);
        loose.place(p, offHand, spot(block, e.getBlockFace(), e.getInteractionPoint(), p));
    }

    /** On the block where it was clicked on top, else on the ground beside it; facing the player. */
    private static Location spot(Block block, BlockFace face, Location point, Player p) {
        Location at;
        if (face == BlockFace.UP && point != null) {
            at = point.clone();
        } else {
            at = block.getRelative(face == null ? BlockFace.UP : face).getLocation().add(0.5, 0, 0.5);
        }
        at.setYaw(p.getLocation().getYaw() + 180);
        at.setPitch(0);
        return at;
    }

    /** It looks like a head, which would be placed as a block. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (isDrone(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDispense(BlockDispenseArmorEvent e) {
        if (isDrone(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (isDrone(item)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent e) {
        loose.itemDropped(e.getEntity());
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (isDrone(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (Entity one : e.getEntities()) {
            if (one instanceof Item item) {
                loose.itemDropped(item);
            }
        }
    }
}
