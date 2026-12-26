package tw.sunlittown.ironroost.drone;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ComplexEntityPart;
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
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import tw.sunlittown.ironroost.gun.GunFiring;

/**
 * Server events for drones: the controller's clicks, hits on drone bodies (players only; the body itself never takes
 * vanilla damage), and the owner teleporting, changing world or dying. Each handler only reads the event and hands it
 * to {@link DronesCore}, which checks everything.
 *
 * <p>A body is an armour stand that the server lets everything hurt, which makes mobs take it for a target and gives every
 * hit its real damage: enchantments, a charged swing, how near an explosion was. The damage event is always cancelled and
 * its damage taken off the drone's health.
 */
public final class DroneListener implements Listener {

    /** How much wider than they are somebody is for a click with the controller (blocks). */
    private static final double AIM_SIZE = 0.3;

    private final DronesCore drones;
    private final Plugin plugin;
    private final java.util.function.Predicate<Player> holdsGun;
    /** When each player last did something the game may follow with a swing, which is no click of its own. */
    private final java.util.Map<java.util.UUID, Long> acted = new java.util.HashMap<>();
    /** When the use key was last heard of from each player with a controller: the game sends it again while it is held. */
    private final java.util.Map<java.util.UUID, Long> used = new java.util.HashMap<>();

    public DroneListener(DronesCore drones, Plugin plugin) {
        this(drones, plugin, p -> false);
    }

    /** @param holdsGun true for a player with a gun in hand, whose right click is a shot */
    public DroneListener(DronesCore drones, Plugin plugin, java.util.function.Predicate<Player> holdsGun) {
        this.drones = drones;
        this.plugin = plugin;
        this.holdsGun = holdsGun;
    }

    private DroneBodies bodies() {
        return drones.platform().droneBodies();
    }

    // ------------------------------------------------------------------ the controller

    /** Ticks after a click in which the swing the game sends along with it is left out. */
    private static final int SWING_TICKS = 2;

    /** A controller never breaks, places, opens or uses anything, nor does what is in the other hand meanwhile. */
    private boolean controls(Player p, EquipmentSlot hand) {
        DroneControl c = drones.control();
        return c.holds(p, false) || hand == EquipmentSlot.OFF_HAND && c.holds(p, true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getAction() == Action.PHYSICAL || e.getHand() == null || !controls(p, e.getHand())) {
            return;
        }
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        switch (e.getAction()) {
            case RIGHT_CLICK_AIR, RIGHT_CLICK_BLOCK -> use(p);
            case LEFT_CLICK_BLOCK -> {
                act(p);
                command(p, e.getClickedBlock(), e.getBlockFace());
            }
            default -> {
                if (!justActed(p)) {
                    act(p);
                    command(p, null, null);
                }
            }
        }
    }

    private void act(Player p) {
        acted.put(p.getUniqueId(), drones.clock().now());
    }

    private boolean justActed(Player p) {
        Long at = acted.get(p.getUniqueId());
        return at != null && drones.clock().now() - at <= SWING_TICKS;
    }

    /**
     * A right click with the controller. One click can reach the server as more than one event, and a key that is held
     * counts once: whoever comes back from their drone still firing must let go before the controller does anything.
     */
    private void use(Player p) {
        long now = drones.clock().now();
        Long before = used.put(p.getUniqueId(), now);
        if (drones.pilots().flies(p)) {
            drones.pilots().use(p);
            return;
        }
        act(p);
        if (before == null || now - before > GunFiring.holdTicks(p)) {
            drones.control().use(p);
        }
    }

    /**
     * A left click with the controller: somebody in front of the player, else the block they look at, else the air.
     * {@code block}: the block the game says was clicked, for one that is no obstacle (grass, a vine …).
     */
    private void command(Player p, Block block, BlockFace side) {
        if (drones.pilots().flies(p)) {
            drones.pilots().attack(p);
            return;
        }
        double reach = drones.settings().controller().reach();
        Location eye = p.getEyeLocation();
        Vector way = eye.getDirection();
        RayTraceResult hit = eye.getWorld().rayTrace(eye, way, reach, FluidCollisionMode.NEVER, true, AIM_SIZE,
                t -> !t.equals(p) && living(t) != null);
        if (hit != null && hit.getHitEntity() != null) {
            lock(p, living(hit.getHitEntity()));
            return;
        }
        if (!p.isUnderWater()) { // the water's surface is a place, too
            RayTraceResult water = eye.getWorld().rayTraceBlocks(eye, way, reach, FluidCollisionMode.ALWAYS, true);
            hit = water != null ? water : hit;
        }
        DronesCore.Answer a;
        if (hit != null) {
            BlockFace face = hit.getHitBlockFace();
            a = drones.control().send(p, hit.getHitPosition().toLocation(eye.getWorld()),
                    (face == null ? BlockFace.UP : face).getDirection());
        } else if (block != null) {
            Vector out = (side == null ? BlockFace.UP : side).getDirection();
            a = drones.control().send(p, block.getLocation().add(0.5, 0.5, 0.5).add(out.clone().multiply(0.5)), out);
        } else {
            a = drones.control().recall(p);
        }
        drones.control().tell(p, a);
    }

    private void lock(Player p, LivingEntity target) {
        drones.control().tell(p, drones.control().lock(p, target));
    }

    /** Whom a click on this entity means, or null for nobody (drones and armour stands are looked through). */
    private LivingEntity living(Entity e) {
        Entity whole = e instanceof ComplexEntityPart part ? part.getParent() : e;
        return whole instanceof LivingEntity le && !(le instanceof ArmorStand) && !le.isDead() && bodies().tagOf(le) == null
                && !(le instanceof Player other && other.getGameMode() == GameMode.SPECTATOR) ? le : null;
    }

    /** A left click on somebody with the controller picks them instead of hitting them. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onControllerHit(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        if (!drones.control().holds(p, false)) {
            return;
        }
        e.setCancelled(true);
        act(p);
        if (drones.pilots().flies(p)) {
            drones.pilots().attack(p);
            return;
        }
        LivingEntity target = living(e.getAttacked());
        if (target != null) {
            lock(p, target);
        } else {
            command(p, null, null);
        }
    }

    /** Throwing something out swings the arm, too. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent e) {
        if (drones.control().holds(e.getPlayer(), false)) {
            act(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        acted.remove(e.getPlayer().getUniqueId());
        used.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClickEntity(PlayerInteractEntityEvent e) {
        if (bodies().tagOf(e.getRightClicked()) != null) {
            e.setCancelled(true); // onClickAtEntity saw to it
            return;
        }
        if (controls(e.getPlayer(), e.getHand())) {
            e.setCancelled(true);
            if (e.getHand() != EquipmentSlot.OFF_HAND) {
                use(e.getPlayer());
            }
        }
    }

    /**
     * A right click on a drone body. The server sends this event first for every click on an entity, and the other one
     * ({@link #onClickEntity}) only if nobody cancels it, so a body is dealt with here: the controller works as anywhere
     * else (but starts a drone that waits for that), a gun shoots, and with anything else in hand the owner opens their
     * drone's menu, or puts it away if they sneak.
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
        if (controls(p, e.getHand())) {
            if (!offHand && (drones.pilots().flies(p) || !drones.wakes(tag, p))) {
                use(p);
            }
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

    // ------------------------------------------------------------------ hits on drones

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageByEntityEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getEntity());
        if (tag != null) {
            e.setCancelled(true);
            if (e.getDamager() instanceof Projectile pr && !(pr instanceof org.bukkit.entity.Trident)) { // that is somebody's item
                pr.remove();
            }
            // (what drones and turrets do to others never counts here)
            if (DroneDamage.current() == null && tw.sunlittown.turrets.combat.TurretDamage.current() == null) {
                drones.hits().struck(tag, GuardDuty.attacker(e), e.getDamage());
            }
        }
    }

    /** A swing at one's own drone or at one that lies on the ground is none; any other goes on to {@link #onDamage}. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getAttacked());
        if (tag == null || drones.control().holds(e.getPlayer(), false)) { // onControllerHit sees to the controller
            return;
        }
        if (tag.generation() == LooseDrones.GENERATION || tag.owner().equals(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    /** What its owner shoots flies past a drone, as everything does past one on the ground. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent e) {
        DroneBodies.Tag tag = bodies().tagOf(e.getHitEntity());
        if (tag == null) {
            return;
        }
        var shooter = e.getEntity().getShooter();
        boolean mob = shooter instanceof org.bukkit.entity.Mob;
        if (tag.generation() == LooseDrones.GENERATION || shooter instanceof Player p && p.getUniqueId().equals(tag.owner())
                || mob && drones.settings().mobs() == DroneSettings.Mobs.IGNORE) {
            e.setCancelled(true);
        } else if (mob && !drones.grudges().griefing(e.getEntity().getWorld())) { // the game wouldn't let it do anything
            e.setCancelled(true);
            e.getEntity().remove();
            drones.hits().struck(tag, (LivingEntity) shooter, MobGrudges.shot(e.getEntity()));
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBodyDamage(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent) && bodies().tagOf(e.getEntity()) != null) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ the shield drone

    /** An entity really hurt somebody: shield drones may come, and a shield they have already shows the hit. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFriendHurt(EntityDamageByEntityEvent e) {
        double damage = beforeAbsorption(e);
        // a hit that does nothing (blocked with a vanilla shield …) calls nobody
        if (damage > 0 && e.getEntity() instanceof LivingEntity victim && bodies().tagOf(victim) == null) {
            LivingEntity attacker = GuardDuty.attacker(e);
            drones.shields().struck(victim, attacker, (attacker != null ? attacker : e.getDamager()).getLocation(), damage);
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
        if (drones.platform().droneSeats().moving(p.getUniqueId())) {
            return; // into their drone, or back out of it
        }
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
