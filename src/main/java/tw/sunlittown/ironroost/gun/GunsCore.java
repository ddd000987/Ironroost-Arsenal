package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.combat.DamageScale;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The guns without the server: the gun types ({@link GunRegistry}) read from {@code guns/} with every other
 * file, each online player's {@link GunHolder}, the key routing ({@link GunInput}), the gun items' identity and the
 * write-back points. The actions themselves are {@link GunActionHandler}s ({@link #registerHandlers}).
 * <p>
 * Server events reach it through {@code GunListener}; everything it needs from the server goes through the
 * {@link Platform#guns()} port. Its tick runs on the plugin's one clock ({@link tw.sunlittown.ironroost.IronroostCore}), like the turrets' and
 * drones' loops.
 */
public final class GunsCore {

    public static final String PERM_USE = "ironroost.arsenal.gun.use";
    public static final String PERM_TYPE = "ironroost.arsenal.gun.type.";
    public static final String PERM_TYPE_ALL = "ironroost.arsenal.gun.type.all";
    public static final String PERM_GIVE = "ironroost.arsenal.gun.command.give";
    public static final String PERM_LIST = "ironroost.arsenal.gun.command.list";
    public static final String PERM_INFINITE = "ironroost.arsenal.gun.ammo.infinite";
    public static final String PERM_BYPASS_WORLD = "ironroost.arsenal.gun.bypass.world";
    public static final String PERM_BYPASS_REGION = "ironroost.arsenal.gun.bypass.region";

    /**
     * The gun files bundled in the jar, written to {@code guns/} once (one the owner deleted is not written again).
     */
    public static final List<String> BUNDLED_GUNS = List.of(
            "rifle.yml",
            "pistol.yml",
            "smg.yml",
            "shotgun.yml",
            "sniper.yml",
            "lmg.yml",
            "grenade.yml",
            "rocket-launcher.yml",
            "stim.yml",
            "flashbang.yml",
            "emp-grenade.yml",
            "cluster-grenade.yml",
            "airstrike.yml",
            "revolver.yml",
            "marksman-rifle.yml",
            "rivet-gun.yml",
            "guided-launcher.yml"
    );

    /** What a pressed key comes to: left to the server and the rest of the plugin, or taken by the gun. */
    public enum Input {
        PASS,
        HANDLED;

        public boolean handled() {
            return this == HANDLED;
        }
    }

    /** The gun a player has in hand, as {@link GunHands#inHand} found it. */
    public record Held(GunHolder holder, GunType type, GunStack stack, int slot) {
    }

    private final Platform platform;
    private final TurretsCore turrets;
    private final GameClock clock;
    private final GunRegistry registry = new GunRegistry();
    private final GunHands hands = new GunHands(this);
    private final GunInput keys = new GunInput(this);
    private final GunStates states = new GunStates(this);
    private final GunSounds sounds = new GunSounds(this);
    private final Map<UUID, GunHolder> holders = new HashMap<>();
    private final List<GunPart<?>> parts = new ArrayList<>();
    private GunSettings settings = GunSettings.DEFAULTS;
    private DamageScale damageScale = DamageScale.NONE;
    private Map<String, DamageScale> damageScales = Map.of();
    private final GunFiring firing;
    private final GunReloading reloading;
    private final GunScoping scoping;
    private final GunLocks locks = new GunLocks(this);
    private final GunExplosions explosions;
    private final MobDaze daze = new MobDaze(this);
    private final Pulses pulses = new Pulses(this);
    private final tw.sunlittown.ironroost.gun.pack.GunPackService pack;
    private final tw.sunlittown.ironroost.gun.pack.PackSoundRouter soundRouter;
    private final GunShop shop = new GunShop(this);
    private final GunRepair repair = new GunRepair(this);
    private final GunMenus menus = new GunMenus(this);
    private Runnable stopTick = () -> { };
    private Runnable onReload = () -> { };
    private String lastZoomLog = "";
    private boolean running;
    private long ticks;

    public GunsCore(Platform platform, TurretsCore turrets, GameClock clock) {
        this(platform, turrets, clock, new java.util.SplittableRandom());
    }

    public GunsCore(Platform platform, TurretsCore turrets, GameClock clock, java.util.random.RandomGenerator random) {
        this.platform = platform;
        this.turrets = turrets;
        this.clock = clock;
        this.firing = new GunFiring(this, random);
        this.explosions = new GunExplosions(this, random);
        this.reloading = new GunReloading(this, new tw.sunlittown.ironroost.gun.reload.PlatformAmmoPouch(platform,
                turrets.ammo(), turrets::money, turrets.purse()));
        this.pack = new tw.sunlittown.ironroost.gun.pack.GunPackService(platform, turrets::lang, clock::now);
        this.soundRouter = new tw.sunlittown.ironroost.gun.pack.PackSoundRouter(platform, pack);
        this.scoping = new GunScoping(this);
        registerParts();
        registerHandlers();
        turrets.extraFiles.add(this::readFiles);
    }

    /** The sections of the gun files read by a part of their own ({@link GunPart}), one {@link #addPart} per line. */
    private void registerParts() {
        addPart(tw.sunlittown.ironroost.gun.damage.DamageSpec.PART);
        addPart(ShotEffects.PART);
        addPart(ReloadEffects.PART);
        addPart(PackSounds.PART);
        addPart(tw.sunlittown.ironroost.gun.shoot.RecoilSpec.PART);
        addPart(ScopeEffects.PART);
        addPart(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.PART);
        addPart(tw.sunlittown.ironroost.gun.explode.ThrowSpec.PART);
        addPart(MeleeSpec.PART);
        addPart(InjectionSpec.PART);
        addPart(AirstrikeEffects.PART);
        addPart(DualWieldSpec.PART);
        addPart(GuidedSpec.PART);
    }

    /** Who carries out each action. */
    private void registerHandlers() {
        keys.handle(GunAction.SHOOT, firing::shoot);
        keys.handle(GunAction.RELOAD, reloading::reload);
        keys.handle(GunAction.SWITCH_AMMO, reloading::switchAmmo);
        keys.handle(GunAction.SCOPE, scoping::scope);
        keys.handle(GunAction.SWITCH_MODE, this::switchMode);
    }

    /** Adds a section of the gun files; read from the next start or reload on. */
    public void addPart(GunPart<?> part) {
        parts.add(part);
    }

    // ------------------------------------------------------------------ getters

    public Platform platform() { return platform; }
    public TurretsCore turrets() { return turrets; }
    public GameClock clock() { return clock; }
    public GunRegistry registry() { return registry; }
    public GunSettings settings() { return settings; }
    public GunPort port() { return platform.guns(); }
    /** True if gun wear is switched on ({@code guns.durability.enabled} in config.yml). */
    public boolean wearEnabled() { return settings.durabilityEnabled(); }
    /** The max durability of {@code type} as configured now: 0 when wear is off or the gun has none. */
    public int maxDurability(GunType type) {
        return !settings.durabilityEnabled() || type == null ? 0 : Math.max(0, type.durability());
    }
    /** Who counts as a player's friend for friendly fire (the drone friends list), besides towns. */
    public void friends(java.util.function.BiPredicate<UUID, UUID> friends) {
        firing.friends(friends);
    }

    /**
     * Counts a gun's hit on one of Ironroost-Arsenal's drone bodies: set by {@code IronroostCore} to the drones' own hit
     * counting ({@code DroneHits#bodyHit} of the drone part), which applies where players may fight.
     * Every {@code shot} counts, blows and blasts only outside the drone's hit cooldown. Returns true if the hit counted.
     */
    @FunctionalInterface
    public interface DroneHits {
        boolean hit(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, Player shooter, double damage, boolean shot);

        /**
         * True if a hit by this shooter would count now (asked before {@code GunHitEvent} is called, so the event comes
         * only for hits that count, not for every pellet in the drone's hit cooldown).
         */
        default boolean wouldCount(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, Player shooter, boolean shot) {
            return true;
        }

        /** The share of its damage a bullet does to a drone. */
        default double bulletShare() {
            return 1;
        }

        /** A flashbang reached this drone: it loses its target and finds none for this long. */
        default void daze(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, int ticks) {
        }

        /** A pulse shuts this drone down for this long (0 = until its owner turns it on). */
        default void shutDown(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, Player by, int ticks) {
        }
    }

    private DroneHits droneHits = (body, shooter, damage, shot) -> false;

    /** Who counts gun hits on drone bodies. */
    /** Players who fly a drone by hand: they sit unseen where it is. */
    private java.util.function.Predicate<org.bukkit.entity.Entity> atTheirDrone = e -> false;

    public void pilots(java.util.function.Predicate<org.bukkit.entity.Entity> atTheirDrone) {
        this.atTheirDrone = atTheirDrone;
    }

    public void droneHits(DroneHits hits) {
        this.droneHits = hits == null ? (body, shooter, damage, shot) -> false : hits;
    }

    DroneHits droneHits() {
        return droneHits;
    }

    /** What a hit of this gun on {@code target} is multiplied by (config.yml {@code damage-scale.guns}, its file). */
    double damageScale(String gunType, org.bukkit.entity.LivingEntity target) {
        return damageScales.getOrDefault(gunType, damageScale).of(target, platform.droneSeats());
    }

    /** What bullets fly through: the server's world, with the upper halves of turrets. */
    tw.sunlittown.ironroost.gun.projectile.BulletWorld bulletWorld() {
        return new tw.sunlittown.ironroost.gun.projectile.TowerWorld(port().bulletWorld(), turrets);
    }

    /** A gun's blast at {@code at}: turrets nearby lose health as in any explosion, in the shooter's name. */
    void turretBlast(Player shooter, org.bukkit.Location at, double damage) {
        if (at != null && at.getWorld() != null) {
            turrets.blast(at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), shooter, damage);
        }
    }

    /**
     * The block a bullet hit: just inside the face it struck, or a step on along its flight; the turret's own block when
     * it hit the upper half of one.
     */
    static tw.sunlittown.turrets.model.BlockPos blockHit(org.bukkit.World world,
                                                         tw.sunlittown.ironroost.gun.projectile.BulletHit hit,
                                                         org.bukkit.util.Vector direction) {
        if (world == null || hit.point() == null) {
            return null;
        }
        if (hit.turret() != null) {
            return hit.turret();
        }
        org.bukkit.util.Vector face = hit.face();
        org.bukkit.util.Vector in = hit.point().clone();
        if (face != null && face.lengthSquared() > 1e-9) {
            in.subtract(face.clone().normalize().multiply(0.01));
        } else if (direction != null && direction.lengthSquared() > 1e-9) {
            in.add(direction.clone().normalize().multiply(0.01));
        }
        return new tw.sunlittown.turrets.model.BlockPos(world.getName(), (int) Math.floor(in.getX()),
                (int) Math.floor(in.getY()), (int) Math.floor(in.getZ()));
    }

    /** The drone mark of an entity, or null if it is no drone body. */
    tw.sunlittown.ironroost.drone.DroneBodies.Tag droneTag(org.bukkit.entity.Entity e) {
        return e == null ? null : platform.droneBodies().tagOf(e);
    }

    /** Shooting: fire modes, bullets, hits. */
    public GunFiring firing() { return firing; }
    public GunReloading reloading() { return reloading; }
    /** Explosions, grenades and rockets. */
    public GunExplosions explosions() { return explosions; }
    /** Mobs a flashbang has dazed. */
    public MobDaze daze() { return daze; }
    /** What electromagnetic pulses do. */
    public Pulses pulses() { return pulses; }
    /** Scopes and zoom. */
    public GunScoping scoping() { return scoping; }
    /** What guided launchers lock onto. */
    public GunLocks locks() { return locks; }
    /** Ironroost-Arsenal's resource pack for the guns. */
    public tw.sunlittown.ironroost.gun.pack.GunPackService pack() { return pack; }
    /** Shared sound routing between resource-pack cues and vanilla fallbacks. */
    public tw.sunlittown.ironroost.gun.pack.PackSoundRouter soundRouter() { return soundRouter; }
    /** The guns in players' hands. */
    public GunHands hands() { return hands; }
    /** What the keys do with a gun in hand. */
    public GunInput keys() { return keys; }
    GunStates states() { return states; }
    /** Current visual state of a held gun ({@code reload}, {@code aim}, {@code raised}, {@code empty}, {@code sprint}, or {@code ""}). */
    public String stateOf(Player p, GunHolder h, GunType type) { return states.stateOf(p, h, type); }
    /** Called after gun files and pack settings have been applied during start or reload. */
    public void onReload(Runnable onReload) { this.onReload = onReload == null ? () -> { } : onReload; }
    GunSounds sounds() { return sounds; }
    public GunShop shop() { return shop; }
    public GunRepair repair() { return repair; }
    public GunMenus menus() { return menus; }
    public boolean running() { return running; }
    public Lang lang() { return turrets.lang(); }

    /** A player's gun state, made on first use; null for a null player. */
    public GunHolder holder(Player p) {
        return p == null ? null : holders.computeIfAbsent(p.getUniqueId(), GunHolder::new);
    }

    /** The gun state of everyone who has one. */
    java.util.Collection<GunHolder> holders() {
        return holders.values();
    }

    /** A player's gun state if they have one yet. */
    public GunHolder holderIfAny(UUID player) {
        return holders.get(player);
    }

    // ------------------------------------------------------------------ files

    /**
     * Reads {@code guns/} and config.yml {@code guns:} with every other file (see {@link TurretsCore.ExtraFiles}).
     * Errors refuse the start or reload; the returned task puts the guns in use when it is accepted.
     */
    private Runnable readFiles(TurretsCore.FileAccess files, YamlConfiguration config, AmmoCatalog ammo, ConfigProblems found)
            throws IOException {
        files.offerBundled("guns", BUNDLED_GUNS, "bundled-guns.txt", found);
        Map<String, YamlConfiguration> raw = files.folder("guns", found);
        for (Map.Entry<String, YamlConfiguration> e : raw.entrySet()) {
            if (GunFiles.upgrade(e.getKey(), e.getValue(), files.bundled("guns/" + e.getKey()), found)) {
                GunFiles.save(files.dataFolder(), e.getKey(), e.getValue(), found);
            }
        }
        GunTypeLoader loader = new GunTypeLoader(platform.inventories()::isItem,
                code -> ammo != null && ammo.items().containsKey(code), parts);
        Map<String, GunType> types = loader.load(raw, found);
        GunFileChecks.warnAmmoTooBig(types, ammo, found);
        GunFileChecks.warnUnknownEffects(types, port()::knownEffect, found);
        GunSettings next = GunSettings.read(config.getConfigurationSection("guns"), found);
        DamageScale scale = DamageScale.read(config, "damage-scale.guns", DamageScale.NONE, "config.yml", found);
        Map<String, DamageScale> typeScales = new HashMap<>();
        for (GunType t : types.values()) {
            typeScales.put(t.id(), DamageScale.read(t.settings(), "damage-scale", scale, t.file(), found));
        }
        GunCombatSettings combat = GunCombatSettings.read(config.getConfigurationSection("guns"), bundledHitboxes(), found);
        var packNext = pack.prepare(config.getConfigurationSection("guns.resource-pack"), next.modelMode(), packModels(types),
                found);
        var zoom = tw.sunlittown.ironroost.gun.scope.ZoomSettings.read(config.getConfigurationSection("guns.zoom"), found);
        boolean blockDamage = config.getBoolean("guns.block-damage", false);
        org.bukkit.configuration.ConfigurationSection repairSection = config.getConfigurationSection("guns.repair");
        var repairRules = GunRepair.read(repairSection, types, found);
        java.nio.file.Path ammoPath = files.dataFolder().resolve(AmmoCatalog.FILE);
        GunShop.Raw shopRaw = GunShop.raw(types, java.nio.file.Files.isRegularFile(ammoPath)
                ? YamlConfiguration.loadConfiguration(ammoPath.toFile()) : null);
        return () -> {
            explosions.apply(blockDamage);
            damageScale = scale;
            damageScales = Map.copyOf(typeScales);
            apply(types, next, combat);
            pack.active(next.enabled());
            pack.apply(packNext);
            applyZoom(zoom);
            // prices are read once the reload is accepted: an "ammo:" part needs the ammo kinds now in use
            repair.apply(repairSection, repairRules, found);
            shop.load(shopRaw, turrets.upgrades().costKinds(), turrets.ammo().catalog(), found);
            checkMoney(found);
            onReload.run();
        };
    }

    /** Warns when some gun price or repair needs money and money can't be paid on this server. */
    private void checkMoney(List<String> problems) {
        if (!shop.usesMoney() && !repair.usesMoney(registry.types())) {
            return;
        }
        String problem = turrets.purse().problem();
        if (problem != null) {
            problems.add(problem + ": gun and ammo prices in money (shop, repair) can't be paid for now; prices in items still work");
        }
    }

    /** Puts the zoom settings in use (every zoom ends) and says once on the console how scopes zoom, when that changed. */
    private void applyZoom(tw.sunlittown.ironroost.gun.scope.ZoomSettings zoom) {
        List<String> log = scoping.apply(zoom);
        String line = String.join(" ", log);
        if (!line.equals(lastZoomLog)) {
            lastZoomLog = line;
            log.forEach(platform.logger()::info);
        }
    }

    /** PacketEvents was switched on or off while the server runs. */
    public void zoomPluginChanged() {
        zoomPluginChanged(false);
    }

    /**
     * PacketEvents was switched on, or is being switched off ({@code leaving}): Paper calls the disable event while the
     * plugin still counts as enabled, so the port is told it is going and must not be chosen again.
     */
    public void zoomPluginChanged(boolean leaving) {
        port().packetEventsLeaving(leaving);
        List<String> log = scoping.backendChanged();
        lastZoomLog = String.join(" ", log);
        log.forEach(platform.logger()::info);
    }

    /** The looks the guns need in the resource pack: every gun with a model, on its base item. */
    static List<tw.sunlittown.ironroost.gun.pack.PackModel> packModels(Map<String, GunType> types) {
        List<tw.sunlittown.ironroost.gun.pack.PackModel> out = new ArrayList<>();
        for (GunType t : types.values()) {
            if (t.item().hasModel()) {
                out.add(new tw.sunlittown.ironroost.gun.pack.PackModel(t.item().model(),
                        t.item().material().toLowerCase(java.util.Locale.ROOT)));
            }
        }
        return out;
    }

    /** The bundled hit zone table ({@code gun-hitboxes.yml} in the jar; not copied to the plugin folder). */
    private org.bukkit.configuration.ConfigurationSection bundledHitboxes() {
        try (java.io.InputStream in = platform.resource("gun-hitboxes.yml")) {
            if (in == null) {
                return null;
            }
            YamlConfiguration y = YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            return y.getConfigurationSection("hitboxes");
        } catch (IOException e) {
            return null;
        }
    }

    private void apply(Map<String, GunType> types, GunSettings next, GunCombatSettings combat) {
        registry.replace(types);
        settings = next;
        if (!next.enabled() || !next.stateModels()) {
            for (Player p : platform.onlinePlayers()) {
                states.clearStates(p); // the tick leaves guns alone while they're off; the models must not stay behind
            }
        }
        firing.apply(combat);
        if (!next.enabled()) {
            firing.stopAll(); // bullets would otherwise hang in the air: the tick leaves guns alone while they're off
            explosions.stopAll();
            scoping.endAll();
            locks.clear();
            for (GunHolder h : holders.values()) {
                Player p = platform.player(h.player());
                if (p != null) {
                    hands.writeBack(p); // nothing is written back while guns are off
                }
                h.hands().forEach(GunHolder::rest); // no reload or burst carries over to when they're on again
            }
        }
        for (GunType t : types.values()) {
            platform.declarePermission(t.permission(), "Use the " + t.id() + " gun");
        }
        port().ammoBarSizes(id -> states.ammoBarMagazine(registry.get(id)));
        port().loreOnWrite(stack -> {
            GunType t = registry.get(stack.typeId());
            return t == null || consumed(t) ? null : gunLore(t, stack.durability());
        });
        // guns in hand follow the new numbers at once: magazines cut to size, removed modes changed
        for (GunHolder h : holders.values()) {
            h.hands().forEach(GunHolder::resetBar);
            Player p = platform.player(h.player());
            if (p != null && h.holding()) {
                hands.inHandAt(p, h.slot());
            }
        }
    }

    // ------------------------------------------------------------------ life cycle

    public void start() {
        if (running) {
            return;
        }
        running = true; // first: stop() undoes a start that failed half way
        stopTick = platform.repeat(this::tick, 1);
        port().alsoHit(e -> droneTag(e) != null); // bullets and blasts reach drone bodies
        port().passThrough((e, shooter) -> { // but a shooter's bullets fly through their own drone
            tw.sunlittown.ironroost.drone.DroneBodies.Tag t = shooter == null ? null : droneTag(e);
            return t != null && shooter.equals(t.owner()) || atTheirDrone.test(e); // nor do they hit its pilot instead of it
        });
        menus.register();
        for (Player p : platform.onlinePlayers()) {
            playerJoined(p);
        }
    }

    /** Writes every magazine kept in memory back to its item (the plugin stopping). */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        stopTick.run();
        stopTick = () -> { };
        firing.stopAll();
        daze.stopAll();
        pulses.clear();
        explosions.stopAll(); // blocks waiting to regenerate come back now
        for (Player p : platform.onlinePlayers()) {
            states.clearStates(p);
            hands.writeBack(p);
        }
        scoping.endAll();
        locks.clear();
        holders.clear();
        keys.clear();
        closeHooks();
    }

    /**
     * After a start that failed: {@link #stop}, and also closes what reading the files had already opened before
     * {@link #start} ran (the pack's web server, the PacketEvents listener).
     */
    public void abortStart() {
        stop();
        closeHooks();
    }

    private void closeHooks() {
        pack.stop();
        // picking a method without packets takes the PacketEvents listener off
        port().selectZoom(tw.sunlittown.ironroost.gun.scope.ZoomMethod.ATTRIBUTE, new ArrayList<>());
    }

    public void playerJoined(Player p) {
        port().restoreView(p); // a zoom the server stopped in the middle of (a crash)
        holder(p);
        pack.playerJoined(p);
    }

    /** The player leaves (or moves to another server): their magazines are written to the items first. */
    public void playerLeft(Player p) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h != null) {
            states.clearStates(p);
            hands.writeBack(p);
            scoping.end(p, h); // before the player's data is saved: the walk speed way must be undone by then
            // a kick in the middle of a shot leaves the tick holding this: with no gun in hand it fires nothing more
            h.hands().forEach(GunHolder::unequip);
            holders.remove(p.getUniqueId());
        }
        hands.forget(p.getUniqueId());
        locks.forget(p.getUniqueId());
        explosions.removeShooter(p.getUniqueId()); // nobody left to answer for them
        firing.removeShooter(p.getUniqueId());
        pack.playerLeft(p.getUniqueId());
    }

    /**
     * One tick: the drop-key actions waiting from the last tick, then the movement of everyone holding a gun; every 10
     * ticks, what each online player holds is checked (a gun picked up into the selected slot).
     */
    void tick() {
        ticks++;
        pack.tick();
        keys.tick();
        daze.tick();
        pulses.tick(clock.now());
        if (!settings.enabled()) {
            return;
        }
        boolean look = ticks % 10 == 0;
        for (Player p : platform.onlinePlayers()) {
            GunHolder h = holders.get(p.getUniqueId());
            if (look) {
                hands.inHand(p);
                h = holders.get(p.getUniqueId());
            }
            if (h != null && h.holding()) {
                Motion m = port().motion(p);
                for (GunHolder hand : h.hands()) {
                    hand.moved(m);
                }
            }
        }
        firing.tick(platform.onlinePlayers(), clock.now());
        explosions.tick(clock.now());
        reloading.tick(platform.onlinePlayers(), clock.now());
        scoping.tick(platform.onlinePlayers(), clock.now());
        locks.tick(clock.now());
        hands.writeBackIdle(clock.now());
        long now = clock.now();
        for (Player p : platform.onlinePlayers()) {
            GunHolder h = holders.get(p.getUniqueId());
            if (h != null) {
                for (GunHolder hand : h.hands()) {
                    states.showState(p, hand);
                    states.syncAmmoBar(p, hand, now);
                }
                if (h.holding()) {
                    pack.ask(p);
                }
            }
        }
    }

    // ------------------------------------------------------------------ the gun in hand

    /** True if the item is a gun (of any type, known or not). */
    public boolean isGun(ItemStack item) {
        return item != null && port().read(item).isPresent();
    }

    // ------------------------------------------------------------------ switching the fire mode

    /** The mode key: the next fire mode of the gun's {@code shoot.modes}, written to the item at once. */
    private void switchMode(GunUse use) {
        FireMode next = use.type().shoot().next(use.stack().mode());
        if (next == use.stack().mode()) {
            return;
        }
        GunStack changed = use.stack().withMode(next);
        use.holder().remember(changed, false);
        port().write(use.player(), use.slot(), changed);
        GuidedSpec guided = GuidedSpec.of(use.type());
        if (guided != null) {
            sounds.toOne(use.player(), use.type(), "switch-mode", guided);
        }
        use.player().sendActionBar(lang().message("gun.mode.switched", "mode", lang().get("gun.mode." + next.key()), "gun", name(use.type())));
    }

    // ------------------------------------------------------------------ items

    /** A new gun item of this type with a full magazine (an admin's give). */
    public ItemStack newItem(GunType type) {
        GunStack stack = type.newStack(consumed(type) ? stackId(type) : UUID.randomUUID());
        return port().create(stack, look(type, stack));
    }

    /**
     * True for a gun used up when thrown (a grenade). Such items carry no magazine of their own and share one id
     * per type ({@link #stackId}), so they stack; they are never written back and never get a new id when copied.
     */
    public static boolean consumed(GunType type) {
        return type != null && GunExplosions.flight(type).consumeItem();
    }

    /** The one id every item of a used-up-when-thrown gun type carries (so they stack). */
    public static UUID stackId(GunType type) {
        return UUID.nameUUIDFromBytes(("ironroost:stacked-gun:" + type.id()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The name of a gun type: its file's display-name, or this language's {@code gun-types.<id>.name}, or its id. */
    public Component name(GunType type) {
        Lang l = lang();
        String key = "gun-types." + type.id() + ".name";
        if (type.settings().contains("display-name") || !l.has(key)) {
            return Lang.noItalic(Lang.parse(type.displayName()));
        }
        return Lang.noItalic(l.get(key));
    }

    /** A read-only picture of a gun for the API and the placeholders. */
    public tw.sunlittown.ironroost.api.GunView view(GunType type, GunStack stack, boolean reloading) {
        int size = type == null ? 0 : type.reload().magazine();
        int max = maxDurability(type);
        return new tw.sunlittown.ironroost.api.GunView(stack.typeId(), stack.gunId(), stack.magazine(), size, stack.ammoId(),
                stack.mode().key(), max > 0 ? Math.min(max, stack.durability()) : 0, max, reloading);
    }

    /**
     * The gun a player held in their main hand when it was last looked at (every slot change, and every 10 ticks), as
     * memory has it (newer than its item between shots). Reads only: safe for placeholders asked between ticks.
     */
    public Optional<Held> lastHeld(UUID player) {
        GunHolder h = holders.get(player);
        if (h == null || !h.holding()) {
            return Optional.empty();
        }
        GunStack s = h.current();
        GunType t = s == null ? null : registry.get(s.typeId());
        return t == null ? Optional.empty() : Optional.of(new Held(h, t, s, h.slot()));
    }

    /** How a gun item of this type looks in the shop (the model as config.yml's model-mode says). */
    public GunLook look(GunType type) {
        return look(type, null);
    }

    /** How a specific gun item looks (with its current durability in the lore when {@code stack} is given). */
    public GunLook look(GunType type, GunStack stack) {
        Integer dur = stack == null ? null : stack.durability();
        return new GunLook(name(type), gunLore(type, dur), type.item().material(), type.item().model(),
                settings.modelMode(), GunExplosions.flight(type).stackSize());
    }

    private List<Component> gunLore(GunType type, Integer currentDurability) {
        return tw.sunlittown.ironroost.text.UnitDescriptions.gun(type, currentDurability, maxDurability(type),
                firing.settings().damage(), lang(), id -> {
                    var kind = turrets.ammo().catalog().get(id);
                    return kind == null ? Component.text(id) : turrets.ammo().name(kind, lang());
                });
    }
}
