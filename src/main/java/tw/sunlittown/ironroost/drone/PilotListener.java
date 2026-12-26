package tw.sunlittown.ironroost.drone;

import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Server events around players who fly a drone by hand ({@link DronePilots}): what hits them there hits the drone, what
 * hits the body they left brings them back, and their hands are at the controls.
 */
public final class PilotListener implements Listener {

    private final DronesCore drones;

    public PilotListener(DronesCore drones) {
        this.drones = drones;
    }

    private DroneSeats seats() {
        return drones.platform().droneSeats();
    }

    private boolean flies(Entity e) {
        return drones.pilots().flies(e);
    }

    // ------------------------------------------------------------------ coming and going

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        seats().bringHome(e.getPlayer());
        DroneItems items = drones.platform().droneItems();
        for (ItemStack item : e.getPlayer().getInventory().getContents()) {
            items.frame(item, DroneItems.Frame.NONE); // the server stopped without us
        }
    }

    /** Before the server saves where they are. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        drones.pilots().stop(e.getPlayer(), null);
        drones.pilots().forget(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        drones.pilots().stop(e.getPlayer(), null);
        seats().forgetHome(e.getPlayer());
        e.getDrops().forEach(item -> drones.platform().droneItems().frame(item, DroneItems.Frame.NONE)); // taken before that
    }

    /** Sneaking makes the drone sink; it doesn't make its pilot get off. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (flies(e.getEntity()) && !seats().moving(e.getEntity().getUniqueId()) && e.isCancellable()) {
            e.setCancelled(true);
        }
    }

    /** Whoever is taken elsewhere goes there from their own body. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (flies(e.getPlayer()) && !seats().moving(e.getPlayer().getUniqueId())) {
            drones.pilots().stop(e.getPlayer(), "ended");
        }
    }

    /** Another plugin may keep a pilot out of a place, but not out of their own body: they would be left in the air. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onReturn(PlayerTeleportEvent e) {
        if (e.isCancelled() && seats().returning(e.getPlayer().getUniqueId())) {
            e.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        if (e.getNewGameMode() == GameMode.SPECTATOR) {
            drones.pilots().stop(e.getPlayer(), "ended");
        }
    }

    // ------------------------------------------------------------------ getting hurt

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        UUID body = seats().standsFor(e.getEntity());
        if (body != null) {
            bodyHurt(e, drones.platform().player(body));
            return;
        }
        if (!flies(e.getEntity())) {
            return;
        }
        Player p = (Player) e.getEntity();
        switch (e.getCause()) {
            // what their own body suffers from, wherever they look from
            case POISON, WITHER, MAGIC, STARVATION, FREEZE, KILL, SUICIDE, CUSTOM -> drones.pilots().stop(p, "hurt-back");
            default -> {
                e.setCancelled(true);
                DroneBodies.Tag tag = drones.pilots().tagOf(p);
                if (e instanceof EntityDamageByEntityEvent by && tag != null && DroneDamage.current() == null
                        && tw.sunlittown.turrets.combat.TurretDamage.current() == null) {
                    drones.hits().struck(tag, GuardDuty.attacker(by), e.getDamage());
                }
            }
        }
    }

    /** The body was hit: the player is back in it at once and takes the hit. */
    private void bodyHurt(EntityDamageEvent e, Player p) {
        e.setCancelled(true);
        if (p == null || !(e.getDamage() > 0)) {
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.KILL) { // a command that clears entities took the figure for one
            drones.pilots().stop(p, "ended");
            return;
        }
        if (e instanceof EntityDamageByEntityEvent by && GuardDuty.attacker(by) instanceof Player attacker
                && (attacker.equals(p) || !drones.platform().worldPvp(e.getEntity().getWorld().getName())
                || drones.turrets().protection().pvpRefusal(attacker.getUniqueId(), e.getEntity().getLocation()) != null)) {
            return; // nobody can be hurt by players there
        }
        drones.pilots().stop(p, "hurt-back");
        p.damage(e.getDamage(), e.getDamageSource());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() > 0) {
            drones.pilots().hurt(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        if (flies(e.getTarget())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ hands at the controls

    /** F: back into their body. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        if (flies(e.getPlayer())) {
            e.setCancelled(true);
            drones.pilots().stop(e.getPlayer(), "ended");
        }
    }

    private void refuse(Entity who, Cancellable e) {
        if (flies(who)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSlot(PlayerItemHeldEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickUp(EntityPickupItemEvent e) {
        refuse(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArrow(PlayerPickupArrowEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventory(InventoryClickEvent e) {
        refuse(e.getWhoClicked(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        refuse(e.getWhoClicked(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onOpen(InventoryOpenEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        refuse(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickFigure(PlayerInteractEntityEvent e) {
        if (seats().standsFor(e.getRightClicked()) != null) {
            e.setCancelled(true);
        }
    }
}
