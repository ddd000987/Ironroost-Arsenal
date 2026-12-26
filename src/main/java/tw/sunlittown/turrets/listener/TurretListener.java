package tw.sunlittown.turrets.listener;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.rule.PlacementRule;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;

/** Placing, breaking, protecting and right-clicking turret blocks, and clicks in turret menus. */
public final class TurretListener implements Listener {

    private final TurretsCore core;

    public TurretListener(TurretsCore core) {
        this.core = core;
    }

    public static BlockPos pos(Block b) {
        return new BlockPos(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    private Turret turretAt(Block b) {
        return b == null ? null : core.turrets().at(pos(b));
    }

    private Lang lang() {
        return core.lang();
    }

    private Settings settings() {
        return core.settings();
    }

    // ------------------------------------------------------------------ placing

    /**
     * Decides whether a turret may be placed. The turret itself is made in {@link #onPlaced} at MONITOR,
     * so a protection plugin that cancels the placing later (HIGHEST) leaves no turret without a block.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        String typeId = core.platform().items().typeOf(e.getItemInHand());
        if (typeId == null) {
            return;
        }
        Player p = e.getPlayer();
        TurretType type = core.types().get(typeId);
        if (type == null) {
            e.setCancelled(true);
            lang().send(p, "place.unknown-type", "type", typeId);
            return;
        }
        if (!e.getBlockPlaced().getType().name().equals(type.block())) {
            // the item's block was changed in the type file after the item was made
            e.setCancelled(true);
            lang().send(p, "place.outdated-item", "type", Lang.typeLabel(type));
            return;
        }
        BlockPos pos = pos(e.getBlockPlaced());
        PlacementRule.Denial denial = core.service().checkPlace(p, type, pos);
        if (denial != null) {
            e.setCancelled(true);
            lang().send(p, denial.langKey(), denial.placeholders());
            return;
        }
        int level = Math.max(1, Math.min(core.service().levelOf(e.getItemInHand(), type), type.maxLevel()));
        var at = new org.bukkit.Location(e.getBlockPlaced().getWorld(), pos.x(), pos.y(), pos.z());
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.TurretPrePlaceEvent(p, type.id(), level, at))
                .isCancelled()) {
            e.setCancelled(true);
            lang().send(p, "place.stopped");
        }
    }

    /** Makes the turret once no plugin cancelled the placing. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlaced(BlockPlaceEvent e) {
        String typeId = core.platform().items().typeOf(e.getItemInHand());
        TurretType type = typeId == null ? null : core.types().get(typeId);
        if (type == null || !e.getBlockPlaced().getType().name().equals(type.block())) {
            return;
        }
        BlockPos pos = pos(e.getBlockPlaced());
        if (core.turrets().at(pos) != null) {
            return;
        }
        Player p = e.getPlayer();
        if (core.service().checkPlace(p, type, pos) != null) {
            // another plugin let it through after our rules said no (a limit, Towny, a blocked world…):
            // keep it refused, so those rules can't be got round
            e.setCancelled(true);
            return;
        }
        Turret t = core.service().place(p, type, pos, core.service().levelOf(e.getItemInHand(), type),
                core.platform().items().isUsed(e.getItemInHand()));
        lang().send(p, "place.placed", "type", Lang.typeLabel(type), "id", t.shortId());
    }

    // ------------------------------------------------------------------ breaking and protection

    private boolean mayBreak(Player p, Turret t) {
        boolean admin = core.service().isAdmin(p) && settings().adminsCanBreak();
        return admin || switch (settings().breakMode()) {
            case MENU_ONLY -> false;
            case OWNER -> t.owner().equals(p.getUniqueId());
            case ANYONE -> true;
        };
    }

    /**
     * True while a pulse keeps the turret shut down and its owner or someone they trust digs it: as in the menu, they
     * can't take it away then, or it would be back in power as soon as it is placed again.
     */
    private boolean withoutPower(Player p, Turret t) {
        return core.outages().secondsLeft(t) > 0 && !core.service().isAdmin(p)
                && (t.owner().equals(p.getUniqueId()) || core.rules().trust().trusts(t.owner(), p.getUniqueId()));
    }

    /**
     * Decides whether a turret block may be broken. The turret is removed (and its item and ammo dropped) in
     * {@link #onBroken} at MONITOR, so a protection plugin that cancels the breaking later can't leave the
     * block standing after its item was dropped.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Turret t = turretAt(e.getBlock());
        if (t == null) {
            return;
        }
        Player p = e.getPlayer();
        if (withoutPower(p, t)) {
            e.setCancelled(true);
            lang().send(p, "outage.turret", "seconds", core.outages().secondsLeft(t));
            return;
        }
        if (!mayBreak(p, t)) {
            e.setCancelled(true);
            lang().send(p, settings().breakMode() == Settings.BreakMode.OWNER && !t.owner().equals(p.getUniqueId())
                    ? "break.not-yours" : "break.use-menu", "owner", t.ownerName());
            return;
        }
        e.setDropItems(false);
    }

    /** Removes the turret once no plugin cancelled the breaking. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBroken(BlockBreakEvent e) {
        Turret t = turretAt(e.getBlock());
        if (t == null) {
            return;
        }
        Player p = e.getPlayer();
        if (withoutPower(p, t) || !mayBreak(p, t)) {
            e.setCancelled(true); // another plugin let it through after we said no: keep the turret and its block
            return;
        }
        e.setDropItems(false);
        boolean gone = core.service().checkBlockGone(t);
        core.service().forget(t);
        TurretType type = core.types().get(t.typeId());
        if (type != null && settings().dropItemOnBreak() && p.getGameMode() != GameMode.CREATIVE && !gone) {
            core.platform().worlds().drop(t.pos(), core.service().takenDownItem(type, t.level(), p));
        }
        core.service().removed(t, TurretService.Removal.BROKEN, p);
        lang().send(p, "break.removed", "id", t.shortId());
    }

    /** The turrets each explosion under way would have blown up as blocks, until it is known that it happens. */
    private final java.util.Map<org.bukkit.event.Event, java.util.Set<Turret>> inBlast = new java.util.WeakHashMap<>();

    /**
     * Turret blocks are never blown up as blocks. What the explosion does to the turrets is done at MONITOR
     * ({@link #onEntityExploded}), so a protection plugin that cancels it later leaves them whole.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        inBlast.put(e, takeTurrets(e.blockList()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        inBlast.put(e, takeTurrets(e.blockList()));
    }

    /** Hurts the turrets once no plugin cancelled the explosion. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExploded(EntityExplodeEvent e) {
        java.util.Set<Turret> hit = hit(e, e.blockList());
        if (e.getExplosionResult() == org.bukkit.ExplosionResult.TRIGGER_BLOCK) {
            return; // wind charges only push buttons and doors
        }
        if (e.getEntity() instanceof Player shooter) {
            // a gun's explosion (only guns explode with a player as the exploding entity): the gun already took health
            // off the turrets nearby in the shooter's name, whether or not it breaks blocks; here the turret
            // blocks only stay out of the block list
            explode(hit, e.getLocation(), shooter, false);
            return;
        }
        Player cause = null;
        if (e.getEntity() instanceof org.bukkit.entity.TNTPrimed tnt && tnt.getSource() instanceof Player p) {
            cause = p;
        } else if (e.getEntity() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Player p) {
            cause = p;
        }
        explode(hit, e.getLocation(), cause, true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExploded(BlockExplodeEvent e) {
        java.util.Set<Turret> hit = hit(e, e.blockList());
        if (e.getExplosionResult() != org.bukkit.ExplosionResult.TRIGGER_BLOCK) {
            explode(hit, e.getBlock().getLocation().add(0.5, 0.5, 0.5), null, true);
        }
    }

    /** Takes the turret blocks off the list; returns their turrets. */
    private java.util.Set<Turret> takeTurrets(List<Block> blocks) {
        java.util.Set<Turret> taken = new java.util.LinkedHashSet<>();
        blocks.removeIf(b -> {
            Turret t = turretAt(b);
            return t != null && (taken.add(t) || true);
        });
        return taken;
    }

    /** The turrets in this explosion, with those another plugin put on its list again. */
    private java.util.Set<Turret> hit(org.bukkit.event.Event e, List<Block> blocks) {
        java.util.Set<Turret> hit = takeTurrets(blocks);
        java.util.Set<Turret> before = inBlast.remove(e);
        if (before != null) {
            hit.addAll(before);
        }
        return hit;
    }

    /**
     * Turrets with health lose health (more the closer they are); without health, protection.explosion-proof: false
     * removes those {@code hit}. {@code hurtHealth} false: the turrets' health was already dealt with by whoever set the
     * explosion off.
     */
    private void explode(java.util.Set<Turret> hit, org.bukkit.Location centre, Player cause, boolean hurtHealth) {
        if (tw.sunlittown.turrets.combat.TurretExplosion.active() && !tw.sunlittown.turrets.combat.TurretExplosion.damagesTurrets()) {
            return;
        }
        var health = core.health();
        if (hurtHealth) {
            core.blast(centre.getWorld().getName(), centre.getX(), centre.getY(), centre.getZ(), cause);
        }
        for (Turret t : hit) {
            TurretType type = core.types().get(t.typeId());
            if (health.enabled(type) || settings().explosionProof() || core.turrets().byId(t.id()) == null) {
                continue;
            }
            boolean gone = core.service().checkBlockGone(t);
            core.service().forget(t);
            core.platform().worlds().setAir(t.pos());
            if (type != null && settings().dropItemOnBreak() && !gone) {
                core.platform().worlds().drop(t.pos(),
                        core.service().takenDownItem(type, t.level(), core.platform().player(t.owner())));
            }
            core.service().removed(t, TurretService.Removal.DESTROYED, cause);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> turretAt(b) != null)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> turretAt(b) != null)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (settings().fireProof() && turretAt(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobChangeBlock(EntityChangeBlockEvent e) {
        if (settings().mobGriefProof() && !(e.getEntity() instanceof Player) && turretAt(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (turretAt(e.getBlock()) != null) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ opening the menu

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Turret t = turretAt(e.getClickedBlock());
        if (t == null) {
            return;
        }
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        boolean holdingBlock = hand != null && hand.getType().isBlock() && !hand.getType().isAir();
        if (p.isSneaking() && holdingBlock && settings().sneakWithBlockPlacesNormally()) {
            return;
        }
        // the block's own use (a container, a lodestone with a compass…) never happens on a turret
        e.setUseInteractedBlock(Event.Result.DENY);
        if (e.getHand() != EquipmentSlot.HAND) {
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        e.setUseItemInHand(Event.Result.DENY);
        openMenu(p, t);
    }

    private Turret turretOf(org.bukkit.entity.Entity entity) {
        return tw.sunlittown.turrets.LookedAt.of(core.platform(), core.turrets(), entity);
    }

    /** A right click on the upper half of a large turret, which has no block of its own. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractUpperHalf(PlayerInteractEntityEvent e) {
        Turret t = turretOf(e.getRightClicked());
        if (t == null) {
            return;
        }
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) {
            openMenu(e.getPlayer(), t);
        }
    }

    /** A left click on the upper half counts as one on the block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPunchUpperHalf(PrePlayerAttackEntityEvent e) {
        Turret t = turretOf(e.getAttacked());
        if (t != null) {
            e.setCancelled(true);
            core.struckAt(t.pos(), e.getPlayer());
        }
    }

    private void openMenu(Player p, Turret t) {
        if (!settings().openMenuOnRightClick()) {
            return;
        }
        if (!core.service().mayManage(p, t)) {
            lang().send(p, "menu.not-yours", "owner", t.ownerName());
            return;
        }
        core.menus().open(p, t, Menus.MAIN);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        core.service().refreshOwnerName(e.getPlayer().getUniqueId(), e.getPlayer().getName());
    }

    // ------------------------------------------------------------------ menu clicks

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMenuClick(InventoryClickEvent e) {
        MenuHolder holder = holder(e.getView().getTopInventory());
        if (holder == null) {
            return;
        }
        if (core.menus().isBayPage(holder.view().page())) {
            onBayClick(e, holder.view());
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getRawSlot() < 0 || !plain(e.getClick()) && !shift(e.getClick())) {
            return;
        }
        if (e.getRawSlot() >= holder.view().size()) {
            // a click on the player's own inventory below the menu (putting ammo in…)
            if (e.getClickedInventory() == p.getInventory()) {
                core.menus().inventoryClick(new MenuClick(p, holder.view(), e.getRawSlot(), e.isRightClick(),
                        e.isShiftClick()), e.getSlot());
            }
            return;
        }
        Button b = holder.view().at(e.getRawSlot());
        if (b != null) {
            core.menus().sounds().click(new MenuClick(p, holder.view(), e.getRawSlot(), e.isRightClick(), e.isShiftClick()), b);
        }
    }

    private static boolean plain(ClickType click) {
        return click == ClickType.LEFT || click == ClickType.RIGHT;
    }

    private static boolean shift(ClickType click) {
        return click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT;
    }

    /**
     * A click while a bay page is open. Only a plain left or right click in the player's own inventory goes through (to
     * pick ammo up and put it down); everything else is cancelled, so nothing moves into, out of or is collected from
     * the menu by the game itself.
     */
    private void onBayClick(InventoryClickEvent e, MenuView view) {
        ClickType click = e.getClick();
        boolean plain = plain(click);
        boolean shift = shift(click);
        int raw = e.getRawSlot();
        boolean own = raw >= view.size() && e.getWhoClicked() instanceof Player who
                && e.getClickedInventory() == who.getInventory();
        if (own && plain && e.getAction() != InventoryAction.COLLECT_TO_CURSOR) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || raw < 0 || !plain && !shift) {
            return; // double clicks, number keys, swapping hands, dropping…: nothing happens
        }
        if (raw >= view.size()) {
            if (own && shift) {
                core.menus().inventoryClick(new MenuClick(p, view, raw, e.isRightClick(), true), e.getSlot());
            }
            return;
        }
        if (view.isBay(raw) && core.platform().inventories().slot(p, PlayerItems.CURSOR) != null) {
            if (plain) {
                core.menus().bayPut(new MenuClick(p, view, raw, e.isRightClick(), false));
            }
            return;
        }
        Button b = view.at(raw);
        if (b != null) {
            core.menus().sounds().click(new MenuClick(p, view, raw, e.isRightClick(), shift), b);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMenuDrag(InventoryDragEvent e) {
        MenuHolder holder = holder(e.getView().getTopInventory());
        if (holder == null) {
            return;
        }
        MenuView view = holder.view();
        if (!core.menus().isBayPage(view.page())) {
            e.setCancelled(true);
            return;
        }
        if (e.getRawSlots().stream().noneMatch(slot -> slot < view.size())) {
            return; // only the player's own inventory
        }
        e.setCancelled(true);
        Integer bay = e.getRawSlots().stream().filter(view::isBay).findFirst().orElse(null);
        if (bay != null && e.getWhoClicked() instanceof Player p) {
            // either button puts the whole stack in (a "drag" over a single slot reaches plugins as a plain click)
            // after a cancelled drag the server puts the cursor back as it was, over anything done to it in here:
            // taking from it now would leave the player with the items too, so it waits until the event has ended
            core.platform().nextTick(() -> core.menus().bayPut(new MenuClick(p, view, bay, false, false)));
        }
    }

    /** Only the player closing it: going to another page, a death or the plugin closing it is something else. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onMenuClose(InventoryCloseEvent e) {
        if (e.getReason() == InventoryCloseEvent.Reason.PLAYER && e.getPlayer() instanceof Player p
                && holder(e.getInventory()) != null) {
            core.menus().sounds().closed(p);
        }
    }

    static MenuHolder holder(Inventory inv) {
        if (inv == null) {
            return null;
        }
        InventoryHolder h = inv.getHolder(false);
        return h instanceof MenuHolder m ? m : null;
    }

    /** For admins: what turret service decided, used by commands too. */
    public TurretService service() {
        return core.service();
    }
}
