package tw.sunlittown.ironroost.drone;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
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
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

/**
 * Server events for drones: the controller's clicks, hits on drone bodies (players only; the body itself never takes
 * vanilla damage), and the owner teleporting, changing world or dying. Each handler only reads the event and hands it
 * to {@link DronesCore}, which checks everything.
 *
 * <p>A body is an invulnerable armour stand, and the server never sends a damage event for an invulnerable entity hit
 * by a player in survival (nor for an arrow, which just bounces off). So hits are read where the server still tells
 * us: {@link PrePlayerAttackEntityEvent} for a melee hit and {@link ProjectileHitEvent} for a projectile. The damage event is only cancelled (it comes for creative players and /kill).
 */
public final class DroneListener implements Listener {

    private final DronesCore drones;
    private final Plugin plugin;
    private final java.util.function.BooleanSupplier pluginHitOpen;
    private final java.util.function.Predicate<Player> holdsGun;

    public DroneListener(DronesCore drones, Plugin plugin) {
        this(drones, plugin, () -> false, p -> false);
    }

    /**
     * @param pluginHitOpen true while Ironroost-Arsenal itself is dealing a hit (a gun's bullet or blast, a turret's or drone's
     *                      shot), so a hit that lands while the shooter happens to hold the controller is never taken
     *                      for a left click with it
     * @param holdsGun      true for a player with a gun in hand, whose right click is a shot
     */
    public DroneListener(DronesCore drones, Plugin plugin, java.util.function.BooleanSupplier pluginHitOpen,
                         java.util.function.Predicate<Player> holdsGun) {
        this.drones = drones;
        this.plugin = plugin;
        this.pluginHitOpen = pluginHitOpen == null ? () -> false : pluginHitOpen;
        this.holdsGun = holdsGun;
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
            e.setCancelled(true); // onClickAtEntity saw to it
            return;
        }
        Player p = e.getPlayer();
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        if (!drones.platform().droneItems().isController(drones.platform().droneItems().held(p, offHand))) {
            return;
        }
        e.setCancelled(true);
        answer(p, drones.controllerClick(p, offHand, DronesCore.Click.RIGHT, p.isSneaking(), null));
    }

    /**
     * A right click on a drone body. The server sends this event first for every click on an entity, and the other one
     * ({@link #onClickEntity}) only if nobody cancels it, so a body is dealt with here: the controller works as anywhere
     * else, a gun shoots, and with anything else in hand the owner opens their drone's menu.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onClickAtEntity(PlayerInteractAtEntityEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getRightClicked());
        if (tag == null) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        boolean offHand = e.getHand() == EquipmentSlot.OFF_HAND;
        if (drones.platform().droneItems().isController(drones.platform().droneItems().held(p, offHand))) {
            answer(p, drones.controllerClick(p, offHand, DronesCore.Click.RIGHT, p.isSneaking(), null));
        } else if (!offHand && !holdsGun.test(p)) {
            drones.bodyClicked(tag, p);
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
        if (tag != null) {
            // the body never takes vanilla damage; hits are counted by onAttack and onProjectileHit, never twice here
            e.setCancelled(true);
            if (e.getDamager() instanceof Projectile pr) {
                pr.remove();
            }
            return;
        }
        if (e.getDamager() instanceof Player p && controllerSwing(e)
                && drones.platform().droneItems().isController(drones.platform().droneItems().held(p, false))
                && e.getEntity() instanceof LivingEntity target) {
            // a left click on a mob with the controller picks it instead of hitting it
            e.setCancelled(true);
            answer(p, drones.controllerClick(p, false, DronesCore.Click.LEFT, p.isSneaking(), p.isSneaking() ? null : target));
        }
    }

    /**
     * True if this damage is the player's own swing (a vanilla melee hit), not a hit Ironroost-Arsenal deals in their name: a
     * grenade or rocket thrown before the player switched to the controller lands later with the player as attacker,
     * and must hurt its victims rather than count as a controller click on each of them (R3).
     */
    private boolean controllerSwing(EntityDamageByEntityEvent e) {
        if (DroneDamage.current() != null || pluginHitOpen.getAsBoolean()) {
            return false;
        }
        var cause = e.getCause();
        return cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
    }

    /** A player swings at a drone body (fired before the server's own checks, so also for an invulnerable body). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getAttacked());
        if (tag == null) {
            return;
        }
        e.setCancelled(true); // no swing at the armour stand itself
        drones.bodyHit(tag, e.getPlayer());
    }

    /** A player's projectile reaches a drone body: it counts as a hit and the projectile is used up. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getHitEntity());
        if (tag == null || !(e.getEntity().getShooter() instanceof Player shooter)) {
            return;
        }
        e.setCancelled(true);
        e.getEntity().remove();
        drones.bodyHit(tag, shooter);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBodyDamage(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent) && bodies().tagOf(e.getEntity()) != null) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ the shield drone

    /**
     * An entity hurts a player: a shield drone of theirs may take its share of the hit (changing the damage before
     * armour, so armour isn't counted twice). Paid for only at {@link #onOwnerHurtDone} if no plugin cancelled the hit.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOwnerHurt(EntityDamageByEntityEvent e) {
        // a hit that would do nothing anyway (blocked with a vanilla shield…) isn't the drone's to pay for
        if (e.getEntity() instanceof Player p && bodies().tagOf(p) == null && beforeAbsorption(e) > 0) {
            double now = e.getDamage();
            double shielded = drones.shieldHit(p, e.getDamager(), now);
            if (shielded != now) {
                e.setDamage(shielded);
            }
        }
    }

    /** The end of the hit: the shield is paid for (and rests) only if the hit really happened. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onOwnerHurtDone(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player p) {
            // a shield that takes all of the hit leaves no damage, and the hit still happened
            drones.shieldDone(p, e.isCancelled()
                    || !drones.shieldTakesAll(p.getUniqueId()) && beforeAbsorption(e) <= 0);
        }
    }

    /** The damage of a hit after everything but the victim's absorption hearts, which are hurt like health is. */
    @SuppressWarnings("deprecation") // DamageModifier is the only way to see what absorption took
    private static double beforeAbsorption(EntityDamageEvent e) {
        var absorption = EntityDamageEvent.DamageModifier.ABSORPTION;
        return e.getFinalDamage() - (e.isApplicable(absorption) ? e.getDamage(absorption) : 0);
    }

    // ------------------------------------------------------------------ the swap-hands key

    /** Sneak + swap hands (F) brings out the drone used last or puts away the one out (config.yml drones.hotkey). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (drones.settings().players().hotkeySneak() && !p.isSneaking()) {
            return;
        }
        DronesCore.Answer a = drones.hotkey(p);
        if (a == null) {
            return;
        }
        e.setCancelled(true);
        drones.tell(p, a);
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
