package tw.sunlittown.turrets.platform;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import tw.sunlittown.ironroost.gun.ModelMode;
import tw.sunlittown.ironroost.gun.pack.InventoryArt;
import tw.sunlittown.ironroost.gun.pack.MenuArt;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.type.TurretType;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** The real server. */
public final class BukkitPlatform implements Platform, WorldBridge, Damager, Effects, TurretItems, Icons, PlayerItems, Holograms {

    /**
     * Keys of the data the plugin stores on items, all in the {@code ironroost} namespace. Turret items have keys of
     * their own, so a drone item can never be read as a turret item even when the two type ids are the same
     * ({@code healing}). Ammo is shared by both kinds of unit, so its key has no kind.
     */
    public static final String TURRET_TYPE_KEY = "turret_type";
    public static final String TURRET_LEVEL_KEY = "turret_level";
    public static final String TURRET_USED_KEY = "turret_used";
    public static final String AMMO_KEY = "ammo";
    public static final String HOLOGRAM_KEY = "turret_hologram";

    private final JavaPlugin plugin;
    private final NearbyCreatures creatures = new NearbyCreatures(
            (world, x, y, z, radius) -> world.getNearbyLivingEntities(new Location(world, x, y, z), radius));
    private final NamespacedKey typeKey;
    private final NamespacedKey ammoKey;
    private final NamespacedKey bagKey;
    private final NamespacedKey standInKey;
    private final NamespacedKey levelKey;
    private final NamespacedKey usedKey;
    /** Every display entity of the placed turrets: the floating texts here, heads and bases in the visuals. */
    private final TurretEntities turretEntities;
    private final BukkitVisuals visuals;
    private final Map<String, DamageType> damageTypes = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private TownBridge towns;
    private RegionBridge regions;
    private Wallet wallet;
    private tw.sunlittown.ironroost.gun.pack.PackSoundRouter unitSoundRouter;
    private java.util.function.Supplier<tw.sunlittown.ironroost.weapon.UnitCatalog> unitCatalog;
    private DamageByObserver damageByObserver;

    /** Observes the final outcome of a player-attributed {@link #damageBy} call. */
    @FunctionalInterface
    public interface DamageByObserver {
        void onDamageBy(UUID attacker, UUID target, tw.sunlittown.ironroost.combat.DamageResult result);
    }

    /** Wires resource-pack routing for bundled turret and drone firing, hit and explosion sounds. */
    public void unitSounds(tw.sunlittown.ironroost.gun.pack.PackSoundRouter router,
                           java.util.function.Supplier<tw.sunlittown.ironroost.weapon.UnitCatalog> catalog) {
        this.unitSoundRouter = router;
        this.unitCatalog = catalog;
        this.visuals.unitSoundRouter(router);
    }

    /** Wires an observer notified after every player-attributed {@link #damageBy} call finishes. */
    public void damageByObserver(DamageByObserver observer) {
        this.damageByObserver = observer;
    }

    public BukkitPlatform(JavaPlugin plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, TURRET_TYPE_KEY);
        this.ammoKey = new NamespacedKey(plugin, AMMO_KEY);
        this.bagKey = new NamespacedKey(plugin, "ammo_bag");
        this.standInKey = new NamespacedKey(plugin, "ammo_bag_bar");
        this.levelKey = new NamespacedKey(plugin, TURRET_LEVEL_KEY);
        this.usedKey = new NamespacedKey(plugin, TURRET_USED_KEY);
        this.turretEntities = new TurretEntities(plugin);
        this.visuals = new BukkitVisuals(plugin, turretEntities);
    }

    /** An entity came into the world; a turret's display entity that nobody holds any more is removed. */
    public void entityAddedToWorld(org.bukkit.entity.Entity entity) {
        turretEntities.added(entity);
        airEntities.added(entity);
    }

    private final AirEntities airEntities = new AirEntities(this::clearBelow);

    @Override
    public void airThreats(java.util.function.Consumer<tw.sunlittown.ironroost.target.AirThreat> to) {
        airEntities.each(to);
    }

    // ------------------------------------------------------------------ Platform

    @Override public Logger logger() { return plugin.getLogger(); }
    @Override public String pluginVersion() { return plugin.getPluginMeta().getVersion(); }

    @Override
    public boolean hasPlugin(String name) {
        org.bukkit.plugin.Plugin p = Bukkit.getPluginManager().getPlugin(name);
        return p != null && p.isEnabled();
    }
    @Override public Path dataFolder() { return plugin.getDataFolder().toPath(); }
    @Override public InputStream resource(String path) { return plugin.getResource(path); }

    @Override
    public Runnable repeat(Runnable task, long periodTicks) {
        BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, task, periodTicks, periodTicks);
        return t::cancel;
    }

    @Override
    public void async(Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        } else {
            task.run();
        }
    }

    @Override
    public void nextTick(Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public void sync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override public boolean isMainThread() { return Bukkit.isPrimaryThread(); }
    @Override public Player player(UUID id) { return Bukkit.getPlayer(id); }
    @Override public org.bukkit.entity.LivingEntity living(UUID id) {
        return Bukkit.getEntity(id) instanceof org.bukkit.entity.LivingEntity e ? e : null;
    }
    @Override public Player player(String name) { return Bukkit.getPlayerExact(name); }
    @Override public Collection<? extends Player> onlinePlayers() { return Bukkit.getOnlinePlayers(); }

    @Override
    public boolean isPlaceableBlock(String material) {
        Material m = Material.matchMaterial(material);
        return m != null && m.isBlock() && m.isItem() && !m.isAir();
    }

    @Override public WorldBridge worlds() { return this; }
    @Override public Damager damager() { return this; }
    @Override public Effects effects() { return this; }
    @Override public TurretItems items() { return this; }
    @Override public Icons icons() { return this; }
    @Override public PlayerItems inventories() { return this; }
    @Override public Holograms holograms() { return this; }
    @Override public EntityActions actions() { return visuals; }
    @Override public Visuals visuals() { return visuals; }

    @Override
    public Boolean offlinePermission(UUID player, String permission) {
        Player p = Bukkit.getPlayer(player);
        return p == null ? null : p.hasPermission(permission);
    }

    @Override
    public KnownPlayer knownPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return new KnownPlayer(online.getUniqueId(), online.getName());
        }
        org.bukkit.OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
        if (off == null || !off.hasPlayedBefore()) {
            return null;
        }
        return new KnownPlayer(off.getUniqueId(), off.getName() == null ? name : off.getName());
    }

    @Override
    public KnownPlayer knownPlayer(UUID id) {
        org.bukkit.OfflinePlayer off = Bukkit.getOfflinePlayer(id);
        return off.getName() == null || !off.isOnline() && !off.hasPlayedBefore() ? null : new KnownPlayer(id, off.getName());
    }

    @Override
    public String heldItem(Player player, boolean offHand) {
        ItemStack item = offHand ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
        return item == null || item.getType().isAir() ? null : item.getType().name();
    }

    @Override
    public TownBridge towns() {
        // looked up on first use, after every plugin (Towny included) has started
        if (towns == null) {
            towns = TownyBridge.find(plugin.getLogger());
        }
        return towns;
    }

    @Override
    public RegionBridge regions() {
        // looked up on first use, after every plugin (WorldGuard included) has started
        if (regions == null) {
            regions = WorldGuardBridge.find(plugin.getLogger());
        }
        return regions;
    }

    @Override
    public boolean worldPvp(String world) {
        World w = Bukkit.getWorld(world);
        return w == null || w.getPVP();
    }

    @Override
    public Wallet wallet() {
        // looked up on first use, after every plugin (Vault included) has started
        if (wallet == null) {
            wallet = VaultWallet.find(plugin.getLogger());
        }
        return wallet;
    }

    @Override
    public MenuView shownMenu(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof MenuHolder holder ? holder.view() : null;
    }

    @Override
    public void askText(Player player, TextPrompt prompt, java.util.function.Consumer<String> answer) {
        UUID id = player.getUniqueId();
        java.util.function.Consumer<String> back = text -> sync(() -> {
            if (Bukkit.getPlayer(id) == player) { // not someone who has left (or joined again) since
                answer.accept(text);
            }
        });
        var once = net.kyori.adventure.text.event.ClickCallback.Options.builder().uses(1)
                .lifetime(java.time.Duration.ofMinutes(5)).build();
        var ok = ActionButton.builder(prompt.ok())
                .action(DialogAction.customClick((view, who) -> back.accept(view.getText("text")), once)).build();
        var cancel = ActionButton.builder(prompt.cancel())
                .action(DialogAction.customClick((view, who) -> back.accept(null), once)).build();
        Dialog dialog = Dialog.create(f -> f.empty()
                .base(DialogBase.builder(prompt.title()).inputs(List.of(DialogInput.text("text", prompt.label())
                        .initial(prompt.initial()).maxLength(TextPrompt.MAX_LENGTH).build())).build())
                .type(DialogType.confirmation(ok, cancel)));
        // a click in a menu asks for this: the menu closes first, outside the click event
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.closeInventory();
                player.showDialog(dialog);
            }
        });
    }

    @Override
    public void openMenu(Player player, MenuView view) {
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getHolder(false) instanceof MenuHolder holder && top.getSize() == view.size()
                && holder.view().page().equals(view.page())) {
            holder.setView(view);
            fill(top, view);
            return;
        }
        MenuHolder holder = new MenuHolder(view);
        Inventory inv = Bukkit.createInventory(holder, view.size(), view.title());
        holder.setInventory(inv);
        fill(inv, view);
        // Paper asks not to open or close inventories inside a click event, so this waits for the next tick.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.openInventory(inv);
            }
        });
    }

    private static void fill(Inventory inv, MenuView view) {
        inv.clear();
        for (int i = 0; i < view.size(); i++) {
            if (view.filler(i) != null) {
                inv.setItem(i, view.filler(i));
            }
        }
        for (Map.Entry<Integer, Button> e : view.buttons().entrySet()) {
            inv.setItem(e.getKey(), e.getValue().icon());
        }
    }

    @Override
    public <E extends org.bukkit.event.Event> E callEvent(E event) {
        plugin.getServer().getPluginManager().callEvent(event);
        return event;
    }

    @Override
    public void declarePermission(String node, String description) {
        var pm = plugin.getServer().getPluginManager();
        if (pm.getPermission(node) != null) {
            return;
        }
        try {
            pm.addPermission(new org.bukkit.permissions.Permission(node, description, org.bukkit.permissions.PermissionDefault.FALSE));
        } catch (IllegalArgumentException alreadyThere) {
            // declared meanwhile: fine
        }
    }

    @Override
    public void closeMenu(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder(false) instanceof MenuHolder) {
                player.closeInventory();
            }
        });
    }

    @Override
    public void teleport(Player player, BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        if (w != null) {
            player.teleport(new Location(w, pos.x() + 0.5, pos.y() + 1, pos.z() + 0.5, player.getLocation().getYaw(),
                    player.getLocation().getPitch()));
        }
    }

    // ------------------------------------------------------------------ WorldBridge

    @Override
    public boolean mobGriefing(World world) {
        return !Boolean.FALSE.equals(world.getGameRuleValue(org.bukkit.GameRules.MOB_GRIEFING));
    }

    @Override
    public World world(String name) {
        return Bukkit.getWorld(name);
    }

    @Override
    public boolean isLoaded(BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        return w != null && w.isChunkLoaded(pos.chunkX(), pos.chunkZ());
    }

    @Override
    public void load(BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        if (w != null) {
            w.getChunkAt(pos.chunkX(), pos.chunkZ());
        }
    }

    @Override
    public boolean isBlock(BlockPos pos, String material) {
        World w = Bukkit.getWorld(pos.world());
        return w != null && w.getBlockAt(pos.x(), pos.y(), pos.z()).getType().name().equals(material);
    }

    @Override
    public void setAir(BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        if (w != null) {
            w.getBlockAt(pos.x(), pos.y(), pos.z()).setType(Material.AIR);
        }
    }

    @Override
    public boolean isOpen(BlockPos pos) {
        World w = Bukkit.getWorld(pos.world());
        return w == null || w.getBlockAt(pos.x(), pos.y(), pos.z()).isPassable();
    }

    @Override
    public Location muzzle(BlockPos pos, double height) {
        return new Location(Bukkit.getWorld(pos.world()), pos.x() + 0.5, pos.y() + height, pos.z() + 0.5);
    }

    @Override
    public Collection<LivingEntity> nearby(Location centre, double radius) {
        if (centre.getWorld() == null) {
            return List.of();
        }
        boolean first = creatures.isEmpty();
        Collection<LivingEntity> found = creatures.around(centre, radius, Bukkit.getCurrentTick());
        if (first && !creatures.isEmpty()) {
            Bukkit.getScheduler().runTaskLater(plugin, creatures::clear, 100);
        }
        return found;
    }

    @Override
    public boolean clearLine(Location from, LivingEntity target) {
        return clear(from, TargetSelector.aimPoint(target)) || clear(from, target.getEyeLocation());
    }

    @Override
    public boolean clearBelow(org.bukkit.entity.Entity entity, double depth) {
        org.bukkit.util.BoundingBox b = entity.getBoundingBox();
        return !entity.getWorld().hasCollisionsIn(new org.bukkit.util.BoundingBox(b.getMinX(), b.getMinY() - depth, b.getMinZ(),
                b.getMaxX(), b.getMinY() - 0.01, b.getMaxZ()));
    }

    @Override
    public boolean clear(Location from, Location to) {
        if (from.getWorld() == null) {
            return false;
        }
        Vector dir = to.toVector().subtract(from.toVector());
        double dist = dir.length();
        if (dist < 0.01) {
            return true;
        }
        RayTraceResult r = from.getWorld().rayTraceBlocks(from, dir.normalize(), dist, FluidCollisionMode.NEVER, true);
        return r == null || r.getHitBlock() == null;
    }

    @Override
    public void drop(BlockPos pos, ItemStack item) {
        load(pos); // it may have unloaded again while the items waited for the database
        World w = Bukkit.getWorld(pos.world());
        if (w != null) {
            w.dropItemNaturally(new Location(w, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5), item);
        }
    }

    // ------------------------------------------------------------------ Damager

    @Override
    public tw.sunlittown.ironroost.combat.DamageResult damage(LivingEntity target, double amount, TurretType type,
                                                              Location from, String damageType) {
        DamageType dt = damageTypes.computeIfAbsent(damageType == null ? type.damageType() : damageType, this::lookupDamageType);
        // the damage event (if the server sends one) is seen by DamageMonitor while this hit is open
        damageWatch.begin(target.getUniqueId());
        boolean ended = false;
        try {
            target.damage(amount, DamageSource.builder(dt).withDamageLocation(from).build());
            ended = true;
            return damageWatch.end(target.isDead() || target.getHealth() <= 0);
        } finally {
            if (!ended) {
                damageWatch.end(false);
            }
        }
    }

    /** The target of the hit under way that must not push it, or null. */
    private UUID steady;

    @Override
    public tw.sunlittown.ironroost.combat.DamageResult ignoringHurtCooldown(
            LivingEntity target, java.util.function.Supplier<tw.sunlittown.ironroost.combat.DamageResult> hit) {
        int ticks = target.getNoDamageTicks();
        double last = target.getLastDamage();
        UUID before = steady;
        steady = target.getUniqueId();
        target.setNoDamageTicks(0);
        try {
            return hit.get();
        } finally {
            steady = before;
            target.setNoDamageTicks(ticks);
            target.setLastDamage(last);
        }
    }

    /** True while a hit that must not push this entity is being dealt. */
    public boolean heldSteady(UUID entity) {
        return entity.equals(steady);
    }

    @Override
    public tw.sunlittown.ironroost.combat.DamageResult damageBy(LivingEntity target, double amount, Player attacker,
                                                                Location from, String damageType) {
        DamageType dt = damageTypes.computeIfAbsent(damageType == null ? "minecraft:player_attack" : damageType, this::lookupDamageType);
        DamageSource.Builder source = DamageSource.builder(dt).withDamageLocation(from);
        if (attacker != null && attacker.isValid()) {
            // the owner is both the causing and the direct attacker, so every protection plugin sees a player attack
            source = DamageSource.builder(dt).withCausingEntity(attacker).withDirectEntity(attacker);
        }
        damageWatch.begin(target.getUniqueId());
        boolean ended = false;
        try {
            target.damage(amount, source.build());
            ended = true;
            tw.sunlittown.ironroost.combat.DamageResult result = damageWatch.end(target.isDead() || target.getHealth() <= 0);
            DamageByObserver obs = damageByObserver;
            if (obs != null && attacker != null) {
                obs.onDamageBy(attacker.getUniqueId(), target.getUniqueId(), result);
            }
            return result;
        } finally {
            if (!ended) {
                damageWatch.end(false);
            }
        }
    }

    private final tw.sunlittown.ironroost.combat.DamageWatch damageWatch = new tw.sunlittown.ironroost.combat.DamageWatch();

    /** Ties damage events back to the hits that asked for them (see {@link tw.sunlittown.turrets.listener.DamageMonitor}). */
    public tw.sunlittown.ironroost.combat.DamageWatch damageWatch() {
        return damageWatch;
    }

    private BukkitDroneBodies droneBodies;
    private BukkitDroneItems droneItems;
    private BukkitDroneSeats droneSeats;
    private java.util.function.Supplier<ModelMode> artMode = () -> ModelMode.CUSTOM_MODEL_DATA;

    public InventoryArtListener inventoryArtListener() {
        return new InventoryArtListener(plugin, artMode);
    }

    public void inventoryArt(java.util.function.Supplier<ModelMode> mode) {
        this.artMode = mode;
    }
    private final tw.sunlittown.ironroost.gun.BukkitGunPort guns = new tw.sunlittown.ironroost.gun.BukkitGunPort();

    @Override
    public tw.sunlittown.ironroost.gun.GunPort guns() {
        return guns;
    }

    @Override
    public tw.sunlittown.ironroost.drone.DroneSeats droneSeats() {
        if (droneSeats == null) {
            droneSeats = new BukkitDroneSeats(plugin, visuals);
        }
        return droneSeats;
    }

    @Override
    public tw.sunlittown.ironroost.drone.DroneBodies droneBodies() {
        if (droneBodies == null) {
            droneBodies = new BukkitDroneBodies(plugin);
        }
        return droneBodies;
    }

    @Override
    public tw.sunlittown.ironroost.drone.DroneItems droneItems() {
        if (droneItems == null) {
            droneItems = new BukkitDroneItems(plugin, () -> artMode.get());
        }
        return droneItems;
    }

    private java.util.List<tw.sunlittown.ironroost.hooks.ProtectionHook> protectionHooks;

    @Override
    public java.util.List<tw.sunlittown.ironroost.hooks.ProtectionHook> protectionHooks() {
        // looked up on first use, after every plugin (Lands, GriefPrevention included) has started
        if (protectionHooks == null) {
            java.util.List<tw.sunlittown.ironroost.hooks.ProtectionHook> found = new java.util.ArrayList<>();
            tw.sunlittown.ironroost.hooks.ProtectionHook lands = tw.sunlittown.ironroost.hooks.LandsHook.find(plugin, plugin.getLogger());
            if (lands != null) {
                found.add(lands);
            }
            tw.sunlittown.ironroost.hooks.ProtectionHook gp = tw.sunlittown.ironroost.hooks.GriefPreventionHook.find(plugin.getLogger());
            if (gp != null) {
                found.add(gp);
            }
            protectionHooks = java.util.List.copyOf(found);
        }
        return protectionHooks;
    }

    @Override
    public double heal(LivingEntity target, double amount) {
        return visuals.heal(target, amount);
    }

    private DamageType lookupDamageType(String key) {
        NamespacedKey k = NamespacedKey.fromString(key.toLowerCase(Locale.ROOT));
        DamageType dt = k == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.DAMAGE_TYPE).get(k);
        if (dt == null) {
            warnOnce("damage-type " + key, "damage-type '" + key + "' doesn't exist, using minecraft:arrow");
            dt = DamageType.ARROW;
        }
        return dt;
    }

    // ------------------------------------------------------------------ Effects

    @Override
    public void shoot(TurretType type, Location muzzle) {
        shoot(type, muzzle, -1);
    }

    @Override
    public void shoot(TurretType type, Location muzzle, int firingFor) {
        String weaponId = type != null && type.weapon() != null ? type.weapon().id() : null;
        playUnitShoot(weaponId, type == null ? null : type.effects(), muzzle, firingFor);
    }

    @Override
    public void stopped(TurretType type, Location muzzle) {
        playPackOnly(muzzle, tw.sunlittown.ironroost.gun.pack.UnitSounds.stopCue(weaponId(type), type.effects()));
    }

    @Override
    public void stopped(TurretType.Effects e, String where, Location muzzle) {
        playPackOnly(muzzle, tw.sunlittown.ironroost.gun.pack.UnitSounds.stopCue(resolveWeaponId(where), e));
    }

    @Override
    public void hum(TurretType type, Location muzzle, int piece) {
        playPackOnly(muzzle, tw.sunlittown.ironroost.gun.pack.UnitSounds.humCue(weaponId(type), type.effects(), piece));
    }

    @Override
    public void hum(TurretType.Effects e, String where, Location muzzle, int piece) {
        playPackOnly(muzzle, tw.sunlittown.ironroost.gun.pack.UnitSounds.humCue(resolveWeaponId(where), e, piece));
    }

    private static String weaponId(TurretType type) {
        return type.weapon() == null ? null : type.weapon().id();
    }

    /** A sound that players without the pack don't hear anything for. */
    private void playPackOnly(Location at, tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue packed) {
        if (packed != null && unitSoundRouter != null && at != null && at.getWorld() != null) {
            unitSoundRouter.play(at, null, packed);
        }
    }

    @Override
    public void shoot(TurretType.Effects e, String where, Location muzzle) {
        playUnitShoot(resolveWeaponId(where), e, muzzle, -1);
    }

    private void playUnitShoot(String weaponId, TurretType.Effects e, Location muzzle, int firingFor) {
        if (e == null || muzzle == null || muzzle.getWorld() == null) {
            return;
        }
        String sound = e.shootSound();
        if (sound == null || sound.isBlank()) {
            return;
        }
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue packed = tw.sunlittown.ironroost.gun.pack.UnitSounds.shootCue(weaponId, e, firingFor);
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter router = unitSoundRouter;
        if (packed != null && router != null && NamespacedKey.fromString(sound) != null) {
            router.play(muzzle,
                    new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue(sound, e.shootVolume(), e.shootPitch()),
                    packed);
            return;
        }
        visuals.play(muzzle.getWorld(), muzzle, sound, e.shootVolume(), e.shootPitch());
    }

    private String resolveWeaponId(String where) {
        if (where == null || where.isBlank() || unitCatalog == null) {
            return null;
        }
        tw.sunlittown.ironroost.weapon.UnitCatalog cat = unitCatalog.get();
        if (cat == null) {
            return null;
        }
        return cat.weaponIdForFile(where);
    }

    /**
     * Returns the bundled pack firing cue ({@code ironroost:unit.<weapon_id>.shoot}) when {@code weaponId} is one of
     * the 9 bundled weapons and {@code e.shootSound()} still matches its bundled rare vanilla default, or {@code null}
     * to preserve custom configurations.
     */
    static tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue bundledUnitShootCue(String weaponId, TurretType.Effects e) {
        return tw.sunlittown.ironroost.gun.pack.UnitSounds.shootCue(weaponId, e);
    }

    /**
     * Returns the bundled pack hit cue ({@code ironroost:unit.<weapon_id>.hit}) when {@code weaponId} is a bundled
     * weapon with an audible hit sound and {@code e.hitSound()} still matches its bundled rare vanilla default, or
     * {@code null} to preserve custom configurations.
     */
    static tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue bundledUnitHitCue(String weaponId, TurretType.Effects e) {
        return tw.sunlittown.ironroost.gun.pack.UnitSounds.hitCue(weaponId, e);
    }

    @Override
    public void beam(TurretType type, Location from, LivingEntity target, boolean hit) {
        String weaponId = type != null && type.weapon() != null ? type.weapon().id() : null;
        playUnitBeam(weaponId, type.effects(), "turrets/" + type.id(), from, target, hit);
    }

    @Override
    public void beam(TurretType.Effects e, String where, Location from, LivingEntity target, boolean hit) {
        playUnitBeam(resolveWeaponId(where), e, where, from, target, hit);
    }

    @Override
    public void beam(TurretType type, Location from, Location to, boolean hit) {
        if (from.getWorld() != null) {
            line(type.effects(), "turrets/" + type.id(), from, to, hit);
        }
    }

    @Override
    public void shoot(String weaponId, TurretType.Effects effects, Location muzzle) {
        playUnitShoot(weaponId, effects, muzzle, -1);
    }

    @Override
    public void beam(TurretType.Effects e, String where, Location from, Location to, boolean hit) {
        if (from.getWorld() != null) {
            line(e, where, from, to, hit);
        }
    }

    /** How far away a line of particles is seen (blocks): the pilot of a drone sees all of its beam. */
    private static final double BEAM_SEEN = 64;

    /** What is seen of a shot between its two ends. */
    private void line(TurretType.Effects e, String where, Location from, Location to, boolean hit) {
        World w = from.getWorld();
        int tracer = Tracer.color(e.particle());
        Particle particle = tracer >= 0 ? null : particle(e.particle(), where);
        if (tracer >= 0) {
            Vector start = from.toVector();
            Vector end = to.toVector();
            if (!hit) {
                end.add(new Vector(0.6, 0.3, -0.6)); // a miss flies a little to the side
            }
            Vector way = end.clone().subtract(start);
            double length = way.length();
            if (length > 1e-6) {
                Tracer.fly(visuals, Tracer.near(w.getPlayers(), from, way.multiply(1 / length), length), w, start, end,
                        tracer, Tracer.DOTS);
            }
        } else if (particle != null) {
            Vector step = to.toVector().subtract(from.toVector());
            double len = step.length();
            if (!hit) {
                // a miss flies a little to the side
                step.add(new Vector(0.6, 0.3, -0.6));
            }
            step.normalize().multiply(e.particleSpacing());
            Location at = from.clone();
            for (double d = 0; d < len; d += e.particleSpacing()) {
                FarParticles.show(w, particle, at, 1, 0, 0, 0, 0, null, BEAM_SEEN);
                at.add(step);
            }
        }
    }

    private void playUnitBeam(String weaponId, TurretType.Effects e, String where, Location from, LivingEntity target, boolean hit) {
        World w = from.getWorld();
        if (w == null) {
            return;
        }
        line(e, where, from, TargetSelector.aimPoint(target), hit);
        if (hit) {
            playUnitHit(weaponId, e, target);
        }
    }

    private void playUnitHit(String weaponId, TurretType.Effects e, LivingEntity target) {
        String sound = e.hitSound();
        Location at = target.getLocation();
        if (sound == null || sound.isBlank() || at.getWorld() == null) {
            return;
        }
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue packed = bundledUnitHitCue(weaponId, e);
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter router = unitSoundRouter;
        if (packed != null && router != null && NamespacedKey.fromString(sound) != null) {
            router.play(at,
                    new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue(sound, e.hitVolume(), e.hitPitch()),
                    packed);
            return;
        }
        visuals.play(at.getWorld(), at, sound, e.hitVolume(), e.hitPitch());
    }

    @Override
    public void struck(TurretType type, LivingEntity target) {
        playUnitHit(type.weapon() == null ? null : type.weapon().id(), type.effects(), target);
    }

    @Override
    public void struck(TurretType.Effects e, String where, LivingEntity target) {
        playUnitHit(resolveWeaponId(where), e, target);
    }

    @Override
    public void sound(BlockPos pos, String sound, float volume, float pitch) {
        World w = Bukkit.getWorld(pos.world());
        if (w != null) {
            visuals.play(w, new Location(w, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5), sound, volume, pitch);
        }
    }

    private Particle particle(String name, String where) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) {
            return null;
        }
        try {
            Particle p = Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
            if (p.getDataType() != Void.class) {
                warnOnce("particle " + name, where + " effects.particle: " + name + " needs extra data and can't be used here, using CRIT");
                return Particle.CRIT;
            }
            return p;
        } catch (IllegalArgumentException ex) {
            warnOnce("particle " + name, where + " effects.particle: '" + name + "' doesn't exist, using CRIT");
            return Particle.CRIT;
        }
    }

    private void warnOnce(String key, String message) {
        if (warned.add(key)) {
            logger().warning(message);
        }
    }

    // ------------------------------------------------------------------ TurretItems and Icons

    /** The durability of a menu switch, whose line shows whether it is on. */
    private static final int BAR = 100;

    @Override
    public ItemStack create(TurretType type, int amount, int level, Component name, List<Component> lore) {
        Material m = Material.matchMaterial(type.block());
        ItemStack item = ItemStack.of(m == null ? Material.LODESTONE : m, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Lang.noItalic(name));
        meta.lore(lore.stream().map(Lang::noItalic).toList());
        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, type.id());
        if (level > 1) {
            meta.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER, level);
        }
        if (type.itemModel() == null || type.itemModel().isBlank()) {
            InventoryArt.apply(meta, artMode.get(), "turret/" + type.id(), item.getType());
        } else {
            NamespacedKey model = NamespacedKey.fromString(type.itemModel());
            if (model != null) {
                meta.setItemModel(model);
            } else {
                warnOnce("model " + type.itemModel(), "turrets/" + type.id() + " item-model: '" + type.itemModel() + "' is not a valid key");
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public int levelOf(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return 1;
        }
        Integer level = item.getPersistentDataContainer().get(levelKey, PersistentDataType.INTEGER);
        return level == null ? 1 : Math.max(1, level);
    }

    @Override
    public ItemStack markUsed(ItemStack item) {
        if (item != null && !item.isEmpty()) {
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(usedKey, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        return item;
    }

    @Override
    public boolean isUsed(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(usedKey);
    }

    @Override
    public String typeOf(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        return item.getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
    }

    @Override
    public ItemStack icon(String material, Component name, List<Component> lore, boolean glow) {
        Material m = Material.matchMaterial(material == null ? "" : material);
        if (m == null || !m.isItem() || m.isAir()) {
            warnOnce("icon " + material, "menus.yml: '" + material + "' is not an item, using STONE");
            m = Material.STONE;
        }
        ItemStack item = ItemStack.of(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        if (glow) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public ItemStack stack(String material, String itemModel, int amount, Component name, List<Component> lore,
                           boolean glow) {
        ItemStack item = icon(material, name, lore, glow);
        if (itemModel != null && !itemModel.isBlank()) {
            NamespacedKey model = NamespacedKey.fromString(itemModel);
            if (model != null) {
                ItemMeta meta = item.getItemMeta();
                meta.setItemModel(model);
                item.setItemMeta(meta);
            }
        }
        item.setAmount(Math.max(1, Math.min(99, amount)));
        return item;
    }

    @Override
    public ItemStack gear(ItemStack icon, String id, String model) {
        if (model != null && !model.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(model);
            if (key != null) {
                icon.editMeta(meta -> meta.setItemModel(key));
            }
        } else {
            icon.editMeta(meta -> InventoryArt.apply(meta, artMode.get(), id, icon.getType()));
        }
        return icon;
    }

    @Override
    public ItemStack art(ItemStack icon, String art) {
        icon.editMeta(meta -> MenuArt.apply(meta, artMode.get(), art, icon.getType()));
        return icon;
    }

    @Override
    public ItemStack bar(ItemStack icon, double full) {
        icon.editMeta(org.bukkit.inventory.meta.Damageable.class, meta -> {
            meta.setMaxStackSize(1); // the game allows durability only on items that don't stack
            meta.setMaxDamage(BAR);
            meta.setDamage(Math.clamp(Math.round(BAR * (1 - full)), 1, BAR - 1)); // undamaged shows no line at all
        });
        return icon;
    }

    @Override
    public ItemStack head(UUID player, String playerName, Component name, List<Component> lore) {
        ItemStack item = ItemStack.of(Material.PLAYER_HEAD);
        org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) item.getItemMeta();
        meta.setPlayerProfile(Bukkit.createProfile(player, playerName));
        meta.displayName(name);
        meta.lore(lore);
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public ItemStack textured(String texture, String material, Component name, List<Component> lore, boolean glow) {
        if (texture == null || texture.isBlank()) {
            return icon(material, name, lore, glow);
        }
        ItemStack item = ItemStack.of(Material.PLAYER_HEAD);
        try {
            org.bukkit.inventory.meta.SkullMeta meta = (org.bukkit.inventory.meta.SkullMeta) item.getItemMeta();
            org.bukkit.profile.PlayerProfile profile = Bukkit.createPlayerProfile(UUID.nameUUIDFromBytes(
                    texture.getBytes(java.nio.charset.StandardCharsets.UTF_8)), "ironroost_drone");
            org.bukkit.profile.PlayerTextures textures = profile.getTextures();
            textures.setSkin(java.net.URI.create(texture.trim()).toURL());
            profile.setTextures(textures);
            meta.setOwnerProfile(profile);
            meta.displayName(name);
            meta.lore(lore);
            if (glow) {
                meta.setEnchantmentGlintOverride(true);
            }
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
            item.setItemMeta(meta);
            return item;
        } catch (Exception e) {
            warnOnce("texture " + texture, "Head texture '" + texture + "' can't be used (" + e.getMessage() + "); using " + material);
            return icon(material, name, lore, glow);
        }
    }

    // ------------------------------------------------------------------ PlayerItems

    private static boolean usable(int slot) {
        return (slot >= 0 && slot <= 35) || slot == OFF_HAND;
    }

    @Override
    public Stack describe(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        var pdc = item.getPersistentDataContainer();
        String ammo = null;
        boolean badMark = false;
        if (pdc.has(ammoKey)) {
            try {
                ammo = pdc.get(ammoKey, PersistentDataType.STRING);
            } catch (IllegalArgumentException e) {
                ammo = null; // stored as another type of data: not a mark this plugin wrote
            }
            badMark = ammo == null || ammo.isBlank();
            if (badMark) {
                ammo = null;
            }
        }
        boolean tagged = ammo != null || badMark || pdc.has(typeKey) || !pdc.isEmpty() || special(item);
        return new Stack(item.getType().name(), ammo, item.getAmount(), tagged, badMark);
    }

    /**
     * True for an item that isn't an ordinary one of its material: renamed, with lore, a custom model or
     * enchantments. Such items usually come from another plugin or matter to the player, so plain-material
     * ammo and item costs leave them alone (marked items from other plugins are caught by their stored data).
     */
    private static boolean special(ItemStack item) {
        if (!item.hasItemMeta()) {
            return false;
        }
        var meta = item.getItemMeta();
        return meta.hasCustomName() || meta.hasItemName() || meta.hasLore() || meta.hasCustomModelData()
                || meta.hasItemModel() || meta.hasEnchants();
    }

    @Override
    public Stack slot(Player p, int slot) {
        if (slot == CURSOR) {
            return describe(p.getItemOnCursor());
        }
        return usable(slot) ? describe(p.getInventory().getItem(slot)) : null;
    }

    @Override
    public int takeSlot(Player p, int slot, int max) {
        if (slot == CURSOR) {
            return takeCursor(p, max);
        }
        if (!usable(slot) || max <= 0) {
            return 0;
        }
        ItemStack item = p.getInventory().getItem(slot);
        if (item == null || item.isEmpty()) {
            return 0;
        }
        int n = Math.min(max, item.getAmount());
        item.setAmount(item.getAmount() - n);
        p.getInventory().setItem(slot, item.getAmount() <= 0 ? null : item);
        return n;
    }

    private static int takeCursor(Player p, int max) {
        ItemStack item = p.getItemOnCursor();
        if (max <= 0 || item == null || item.isEmpty()) {
            return 0;
        }
        int n = Math.min(max, item.getAmount());
        ItemStack left = null;
        if (n < item.getAmount()) {
            left = item.clone();
            left.setAmount(item.getAmount() - n);
        }
        p.setItemOnCursor(left);
        return n;
    }

    @Override
    public int count(Player p, ItemMatch match) {
        int n = 0;
        for (int slot = 0; slot <= OFF_HAND; slot++) {
            if (usable(slot) && match.matches(slot(p, slot))) {
                n += p.getInventory().getItem(slot).getAmount();
            }
        }
        return n;
    }

    @Override
    public int take(Player p, ItemMatch match, int max) {
        int taken = 0;
        for (int slot = 0; slot <= OFF_HAND && taken < max; slot++) {
            if (usable(slot) && match.matches(slot(p, slot))) {
                taken += takeSlot(p, slot, max - taken);
            }
        }
        return taken;
    }

    @Override
    public int room(Player p, ItemStack sample) {
        if (sample == null || sample.isEmpty()) {
            return 0;
        }
        int max = sample.getMaxStackSize();
        long room = 0;
        for (int slot = 0; slot <= 35; slot++) {
            ItemStack in = p.getInventory().getItem(slot);
            if (in == null || in.isEmpty()) {
                room += max;
            } else if (in.isSimilar(sample)) {
                room += Math.max(0, max - in.getAmount());
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, room);
    }

    @Override
    public int emptySlots(Player p) {
        int n = 0;
        for (int slot = 0; slot <= 35; slot++) {
            ItemStack in = p.getInventory().getItem(slot);
            if (in == null || in.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    @Override
    public ItemStack plain(String material, int amount) {
        Material m = Material.matchMaterial(material);
        return ItemStack.of(m == null ? Material.STONE : m, Math.max(1, amount));
    }

    @Override
    public ItemStack ammo(tw.sunlittown.ironroost.ammo.AmmoItem a, int amount, Component name, List<Component> lore) {
        ItemStack item = plain(a.material(), amount);
        ItemMeta meta = item.getItemMeta();
        if (name != null) {
            meta.displayName(Lang.noItalic(name));
        }
        if (lore != null && !lore.isEmpty()) {
            meta.lore(lore.stream().map(Lang::noItalic).toList());
        }
        if (a.itemModel() == null || a.itemModel().isBlank()) {
            if (a.custom()) {
                InventoryArt.apply(meta, artMode.get(), "ammo/" + a.id(), item.getType());
            }
        } else {
            NamespacedKey model = NamespacedKey.fromString(a.itemModel());
            if (model != null) {
                meta.setItemModel(model);
            } else {
                warnOnce("ammo model " + a.itemModel(), "config.yml ammo.items." + a.id() + ".item-model: '" + a.itemModel() + "' has the wrong format");
            }
        }
        if (a.glow()) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id())) {
            meta.setMaxStackSize(1);
        }
        meta.getPersistentDataContainer().set(ammoKey, PersistentDataType.STRING, a.id());
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public Bag bag(ItemStack item) {
        if (item == null || item.isEmpty() || !item.getType().name().endsWith("BUNDLE")) {
            return null;
        }
        var data = item.getPersistentDataContainer();
        if (!data.has(bagKey, PersistentDataType.STRING) || !data.has(ammoKey, PersistentDataType.STRING)) {
            return null;
        }
        java.util.Map<String, Integer> holds = new java.util.LinkedHashMap<>();
        for (String part : data.get(bagKey, PersistentDataType.STRING).split(";")) {
            int eq = part.indexOf('=');
            try {
                int n = eq < 1 ? 0 : Integer.parseInt(part.substring(eq + 1));
                if (n > 0) {
                    holds.put(part.substring(0, eq), n);
                }
            } catch (NumberFormatException ignored) {
                // not written by this plugin
            }
        }
        return new Bag(data.get(ammoKey, PersistentDataType.STRING), holds);
    }

    @Override
    public ItemStack bag(ItemStack old, tw.sunlittown.ironroost.ammo.AmmoItem kind, java.util.Map<String, Integer> holds,
                         ItemStack shown, Component name, List<Component> lore) {
        ItemStack item = old == null ? ammo(kind, 1, name, lore) : old.clone();
        String text = holds.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(java.util.stream.Collectors.joining(";"));
        item.editMeta(meta -> {
            meta.displayName(Lang.noItalic(name));
            meta.lore(lore.stream().map(Lang::noItalic).toList());
            meta.setMaxStackSize(1);
            meta.getPersistentDataContainer().set(bagKey, PersistentDataType.STRING, text);
        });
        var contents = io.papermc.paper.datacomponent.item.BundleContents.bundleContents();
        if (shown != null) {
            shown.editMeta(meta -> {
                meta.setMaxStackSize(64); // a bundle counts an item by its stack size
                meta.getPersistentDataContainer().remove(ammoKey);
                meta.getPersistentDataContainer().set(standInKey, PersistentDataType.BOOLEAN, true);
            });
            contents.add(shown);
        }
        item.setData(DataComponentTypes.BUNDLE_CONTENTS, contents.build());
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, io.papermc.paper.datacomponent.item.TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.BUNDLE_CONTENTS).build());
        // the game starts using a bundle in the off hand while a gun fires: it must not slow the player down
        item.setData(DataComponentTypes.USE_EFFECTS, io.papermc.paper.datacomponent.item.UseEffects.useEffects()
                .canSprint(true).speedMultiplier(1f).build());
        return item;
    }

    @Override
    public List<ItemStack> inBundle(ItemStack bundle) {
        var contents = bundle.getData(DataComponentTypes.BUNDLE_CONTENTS);
        return contents == null ? List.of() : contents.contents().stream().filter(i -> !isStandIn(i)).toList();
    }

    @Override
    public boolean isStandIn(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(standInKey);
    }

    @Override
    public ItemStack item(Player p, int slot) {
        return usable(slot) ? p.getInventory().getItem(slot) : null;
    }

    @Override
    public void setItem(Player p, int slot, ItemStack item) {
        if (usable(slot)) {
            p.getInventory().setItem(slot, item);
        }
    }

    @Override
    public int maxStack(String material) {
        Material m = Material.matchMaterial(material);
        return m == null ? 64 : m.getMaxStackSize();
    }

    @Override
    public boolean isItem(String material) {
        Material m = Material.matchMaterial(material == null ? "" : material);
        return m != null && m.isItem() && !m.isAir();
    }

    @Override
    public Component materialName(String material) {
        Material m = Material.matchMaterial(material);
        return m == null ? Component.text(material) : Component.translatable(m.translationKey());
    }

    // ------------------------------------------------------------------ Holograms

    private org.bukkit.entity.TextDisplay display(UUID turret) {
        return turretEntities.usable(turret, TurretEntities.Part.TEXT, org.bukkit.entity.TextDisplay.class);
    }

    @Override
    public boolean update(UUID turret, BlockPos pos, Component text, Style style, boolean visibleToAll) {
        World w = Bukkit.getWorld(pos.world());
        if (w == null) {
            return false;
        }
        org.bukkit.entity.TextDisplay d = display(turret);
        if (d != null) {
            d.text(text);
            return false;
        }
        remove(turret); // one that can't be used any more goes before its successor is made
        Location at = new Location(w, pos.x() + 0.5, pos.y() + style.height(), pos.z() + 0.5);
        org.bukkit.entity.TextDisplay made = w.spawn(at, org.bukkit.entity.TextDisplay.class, n -> {
            n.setPersistent(false);
            n.setVisibleByDefault(visibleToAll);
            turretEntities.mark(n, turret, TurretEntities.Part.TEXT);
            n.text(text);
            n.setBillboard(org.bukkit.entity.Display.Billboard.valueOf(style.billboard()));
            n.setShadowed(style.shadow());
            n.setSeeThrough(style.seeThrough());
            n.setDefaultBackground(style.useDefaultBackground());
            if (!style.useDefaultBackground()) {
                n.setBackgroundColor(Color.fromARGB(style.background()));
            }
            n.setLineWidth(style.lineWidth());
            n.setViewRange(style.viewRange());
            if (style.scale() != 1f) {
                n.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(),
                        new org.joml.AxisAngle4f(), new org.joml.Vector3f(style.scale()), new org.joml.AxisAngle4f()));
            }
        });
        turretEntities.track(turret, pos, TurretEntities.Part.TEXT, made);
        return true;
    }

    @Override
    public void remove(UUID turret) {
        turretEntities.remove(turret, TurretEntities.Part.TEXT);
    }

    @Override
    public void forget(UUID turret, BlockPos pos) {
        turretEntities.forget(turret, pos);
    }

    @Override
    public void removeAll() {
        turretEntities.removeAll(TurretEntities.Part.TEXT);
    }

    @Override
    public void show(UUID turret, Player player, boolean visible) {
        // also one that can't be used right now: the server remembers who sees it for when it is back
        org.bukkit.entity.Entity d = turretEntities.held(turret, TurretEntities.Part.TEXT);
        if (d == null) {
            return;
        }
        if (visible) {
            player.showEntity(plugin, d);
        } else {
            player.hideEntity(plugin, d);
        }
    }

    @Override
    public BlockPos lookingAt(Player player, double maxDistance) {
        org.bukkit.block.Block b = player.getTargetBlockExact((int) Math.ceil(maxDistance));
        return b == null ? null : new BlockPos(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }
}
