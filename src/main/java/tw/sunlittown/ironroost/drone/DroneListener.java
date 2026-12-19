package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

/**
 * Server events for drones: the controller's clicks, hits on drone bodies (players only; the body itself never takes
 * vanilla damage), and the owner teleporting, changing world or dying. Each handler only reads the event and hands it
 * to {@link DronesCore}, which checks everything.
 */
public final class DroneListener implements Listener {

    private final DronesCore drones;
    private final Plugin plugin;

    public DroneListener(DronesCore drones, Plugin plugin) {
        this.drones = drones;
        this.plugin = plugin;
    }

    private DroneBodies bodies() {
        return drones.platform().droneBodies();
    }

    // ------------------------------------------------------------------ the controller

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action == Action.PHYSICAL || e.getHand() == null) {
            return;
        }
        Player p = e.getPlayer();
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        if (!drones.platform().droneItems().isController(drones.platform().droneItems().held(p, offHand))) {
            return;
        }
        e.setCancelled(true); // the controller never breaks, places or uses anything
        boolean left = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        LivingEntity aimed = null;
        if (left && !p.isSneaking()) {
            Entity t = p.getTargetEntity((int) Math.ceil(drones.settings().controllerReach()));
            aimed = t instanceof LivingEntity le && bodies().tagOf(t) == null ? le : null;
        }
        answer(p, drones.controllerClick(p, offHand, left ? DronesCore.Click.LEFT : DronesCore.Click.RIGHT, p.isSneaking(), aimed));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClickEntity(PlayerInteractEntityEvent e) {
        if (bodies().tagOf(e.getRightClicked()) != null) {
            e.setCancelled(true);
        }
        Player p = e.getPlayer();
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        if (!drones.platform().droneItems().isController(drones.platform().droneItems().held(p, offHand))) {
            return;
        }
        e.setCancelled(true);
        answer(p, drones.controllerClick(p, offHand, DronesCore.Click.RIGHT, p.isSneaking(), null));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClickAtEntity(PlayerInteractAtEntityEvent e) {
        if (bodies().tagOf(e.getRightClicked()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onManipulate(PlayerArmorStandManipulateEvent e) {
        if (bodies().tagOf(e.getRightClicked()) != null) {
            e.setCancelled(true);
        }
    }

    private void answer(Player p, DronesCore.Answer a) {
        if (a.key().equals("controller.not-held") || a.key().equals("controller.other-hand")) {
            return;
        }
        drones.tell(p, a);
    }

    // ------------------------------------------------------------------ hits on drones, and the controller's left click on mobs

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageByEntityEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getEntity());
        Player attacker = e.getDamager() instanceof Player p ? p
                : e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p2 ? p2 : null;
        if (tag != null) {
            e.setCancelled(true); // the body never takes vanilla damage; a hit costs the drone health instead
            if (attacker != null) {
                drones.bodyHit(tag, attacker);
            }
            if (e.getDamager() instanceof Projectile pr) {
                pr.remove();
            }
            return;
        }
        if (e.getDamager() instanceof Player p && DroneDamage.current() == null
                && drones.platform().droneItems().isController(drones.platform().droneItems().held(p, false))
                && e.getEntity() instanceof LivingEntity target) {
            // a left click on a mob with the controller picks it instead of hitting it
            e.setCancelled(true);
            answer(p, drones.controllerClick(p, false, DronesCore.Click.LEFT, p.isSneaking(), p.isSneaking() ? null : target));
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBodyDamage(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent) && bodies().tagOf(e.getEntity()) != null) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ the owner

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        // after the teleport has really happened (a cancelled teleport leaves the drone where it is)
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                drones.ownerMoved(p);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        drones.ownerMoved(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        drones.ownerDied(e.getPlayer());
    }
}
