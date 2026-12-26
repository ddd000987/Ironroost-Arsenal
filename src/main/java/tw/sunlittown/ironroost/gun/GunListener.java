package tw.sunlittown.ironroost.gun;

import io.papermc.paper.event.player.PlayerPurchaseEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareInventoryResultEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;

/**
 * Server events for guns (WeaponMechanics' trigger and weapon listeners and MechanicsCore's equip listener, MIT, see
 * NOTICE, rewritten): each handler reads the event, hands it to {@link GunsCore} and cancels it when the gun took it.
 * <p>
 * Priorities: the keys are read at LOW, before Ironroost-Arsenal's drone listener (HIGH): a gun that uses the swap-hands key
 * cancels the event, so the drone hotkey leaves it alone; a gun that doesn't lets the drone hotkey have
 * the key, and only then (HIGHEST) keeps the gun from moving to the off hand. A player leaving is handled at LOWEST, so
 * magazines are on the items before inventory sync plugins save them.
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
        if (e.getHand() == EquipmentSlot.OFF_HAND && offHandGun(p)) {
            // a gun in the off hand only fires through the main hand's left click while dual wielding: its base
            // item must never do its own thing (a fire charge lighting a fire, a dye dyeing a sheep or a sign, each
            // using the item up)
            e.setCancelled(true);
            return;
        }
        GunType type = guns.hands().typeInHand(p);
        if (type == null) {
            return;
        }
        if (e.getHand() == EquipmentSlot.OFF_HAND) {
            // the main hand's event comes too and is the one read; the off hand item must not be used meanwhile
            e.setCancelled(true);
            return;
        }
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean usesBlock = right && guns.holder(p).takeBlockUse(guns.clock().now());
        if (!usesBlock && !guns.keys().input(p, right ? GunTrigger.Key.RIGHT_CLICK : GunTrigger.Key.LEFT_CLICK).handled()) {
            if (action == Action.RIGHT_CLICK_BLOCK) {
                guns.hands().writeBack(p); // the block may take the gun (a decorated pot, a shelf): with its magazine as it is
            }
            return;
        }
        // cancel.block-interactions keeps shots from opening chests; a click announced as using the block is no shot
        if (action == Action.RIGHT_CLICK_BLOCK && (usesBlock || !type.cancel().blockInteractions())) {
            e.setUseItemInHand(Event.Result.DENY); // the block (a door, a button) still works
            if (e.getClickedBlock() != null && takesItems(e.getClickedBlock().getType())) {
                guns.hands().writeBack(p); // and may take the gun
            }
        } else {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) {
            if (guns.hands().typeInHand(e.getPlayer()) != null || offHandGun(e.getPlayer())) {
                e.setCancelled(true); // nor is a gun in the off hand used on an entity (a dye on a sheep)
            }
            return;
        }
        if (guns.keys().input(e.getPlayer(), GunTrigger.Key.RIGHT_CLICK).handled()) {
            e.setCancelled(true);
        } else {
            // an item frame, an armour stand or an allay may take the gun: with its magazine as it is
            guns.hands().writeBack(e.getPlayer());
        }
    }

    /** Blocks that take the item a player right-clicks them with (only those that could take a gun's base item). */
    static boolean takesItems(org.bukkit.Material m) {
        return m != null && (m == org.bukkit.Material.DECORATED_POT || m.name().endsWith("_SHELF"));
    }

    /**
     * A player's command: magazines are written to the items first, as another plugin's command may take the gun in
     * hand away (an auction or a trade) without any inventory click.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent e) {
        guns.hands().writeBack(e.getPlayer());
    }

    /**
     * True if the player has a gun item in the off hand. Whether guns are switched on or not: a gun item must not be used
     * up as its base item either way, as it must not wear out ({@link #onItemDamage}).
     */
    private boolean offHandGun(Player p) {
        return guns.port().held(p, Hand.OFF).isPresent();
    }

    /** Right-clicking an armour stand comes as this event; the same press is read once ({@link GunHolder}). */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent e) {
        onInteractEntity(e);
    }

    /** A gun is no club: a left click on an entity is the left-click key, and no hit. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (guns.keys().input(e.getPlayer(), GunTrigger.Key.LEFT_CLICK).handled()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (guns.keys().dropKey(e.getPlayer(), e.getItemDrop().getItemStack())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        if (guns.hands().typeInHand(e.getPlayer()) != null && guns.keys().input(e.getPlayer(), GunTrigger.Key.SWAP_HANDS).handled()) {
            e.setCancelled(true);
        }
    }

    /** After the drone hotkey had its turn: a gun with {@code cancel.swap-hands} still stays in the main hand. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHandsLast(PlayerSwapHandItemsEvent e) {
        if (guns.keys().keepsGunInHand(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    /** The hands' items really were swapped: a gun may have come into or left the off hand (dual wielding). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHandsDone(PlayerSwapHandItemsEvent e) {
        guns.keys().handsSwapped(e.getPlayer());
    }

    /**
     * The game never wears a gun item: its base item may be a tool, which would otherwise lose durability on a
     * hit or a mined block and vanish, and the durability bar shows the magazine rounds ({@link AmmoBar}).
     * Not limited to guns that are enabled: a gun item must not break while guns are switched off either.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemDamage(org.bukkit.event.player.PlayerItemDamageEvent e) {
        if (guns.isGun(e.getItem())) {
            e.setCancelled(true);
        }
    }

    /** Mending would change the item's durability bar (which shows the magazine, not wear): guns aren't mended. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMend(org.bukkit.event.player.PlayerItemMendEvent e) {
        if (guns.isGun(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (guns.keys().blocksBreaking(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ taking guns in hand and letting them go

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlotChange(PlayerItemHeldEvent e) {
        if (e.getPreviousSlot() == e.getNewSlot()) {
            guns.hands().inHand(e.getPlayer());
            return;
        }
        guns.keys().slotChanged(e.getPlayer(), e.getNewSlot());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        if (e instanceof InventoryCreativeEvent c && guns.port().isAimPose(c.getCursor())) {
            c.setCancelled(true); // a creative client sends back what it was shown: it would replace the real off hand item
            return;
        }
        guns.keys().inventoryClicked(p);
        if (e instanceof InventoryCreativeEvent c && !c.isCancelled()) {
            ItemStack cursor = c.getCursor();
            if (guns.hands().creativeItem(p, cursor)) {
                c.setCursor(cursor);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) {
            guns.keys().inventoryOpened(p);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        guns.hands().died(e.getPlayer(), e.getDrops());
    }

    /** A client's answer about a resource pack: Ironroost-Arsenal's own pack decides which gun sounds the player hears. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPackStatus(org.bukkit.event.player.PlayerResourcePackStatusEvent e) {
        guns.pack().statusChanged(e.getPlayer(), e.getID(), e.getStatus());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        guns.playerJoined(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        guns.playerLeft(e.getPlayer());
    }

    /** PacketEvents switched on while the server runs: scopes may zoom through it now. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(org.bukkit.event.server.PluginEnableEvent e) {
        if (isPacketEvents(e.getPlugin())) {
            guns.zoomPluginChanged(false);
        }
    }

    /** PacketEvents switched off while the server runs: every zoom ends and scopes fall back. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(org.bukkit.event.server.PluginDisableEvent e) {
        if (isPacketEvents(e.getPlugin())) {
            // Paper calls this before PacketEvents is switched off: its API still works, so zooms end through it,
            // but it must not be picked again (it still says it is enabled)
            guns.zoomPluginChanged(true);
        }
    }

    static boolean isPacketEvents(org.bukkit.plugin.Plugin plugin) {
        return plugin != null && "packetevents".equalsIgnoreCase(plugin.getName());
    }

    /** A world is unloaded: blocks broken by gun explosions there come back first. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(org.bukkit.event.world.WorldUnloadEvent e) {
        guns.explosions().worldUnloading(e.getWorld());
        guns.firing().worldUnloading(e.getWorld());
    }

    /**
     * Only players pick up guns. The guns' base items are tools and a fire charge, so a piglin would take a
     * dropped golden-hoe gun (it loves gold) and keep it, and other mobs that pick up loot would carry guns off.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobPickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player) && guns.isGun(e.getItem().getItemStack())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ guns are no ingredient

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        if (GunIngredients.anyGun(guns::isGun, e.getInventory().getMatrix())) {
            e.getInventory().setResult(null);
        }
    }

    /** Anvils, grindstones, smithing tables, stonecutters, looms, cartography tables. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareResult(PrepareInventoryResultEvent e) {
        Inventory inv = e.getInventory();
        ItemStack[] slots = new ItemStack[inv.getSize()];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = inv.getItem(i);
        }
        if (GunIngredients.blocksResult(inv instanceof org.bukkit.inventory.AnvilInventory, slots, guns::isGun)) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Container c && GunIngredients.anyGun(guns::isGun, c.getInventory().getContents())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTrade(PlayerPurchaseEvent e) {
        if (e.getPlayer().getOpenInventory().getTopInventory() instanceof MerchantInventory m
                && GunIngredients.anyGun(guns::isGun, m.getItem(0), m.getItem(1))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFuel(FurnaceBurnEvent e) {
        if (guns.isGun(e.getFuel())) {
            e.setCancelled(true);
        }
    }

    /** Furnaces, smokers, blast furnaces and campfires. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCook(BlockCookEvent e) {
        if (guns.isGun(e.getSource())) {
            e.setCancelled(true);
        }
    }
}
