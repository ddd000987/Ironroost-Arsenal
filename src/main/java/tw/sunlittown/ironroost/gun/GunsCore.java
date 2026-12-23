package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The guns without the server (plan 3.1): the gun types ({@link GunRegistry}) read from {@code guns/} with every other
 * file, each online player's {@link GunHolder}, the key routing ({@link #input}), the gun items' identity and the
 * write-back points. The actions themselves are {@link GunActionHandler}s ({@link #registerHandlers}); G01 carries out
 * only {@link GunAction#SWITCH_MODE}, the others take their key and do nothing until their phase.
 * <p>
 * Server events reach it through {@code GunListener}; everything it needs from the server goes through the
 * {@link Platform#guns()} port. Its tick runs on the plugin's one clock ({@link tw.sunlittown.ironroost.IronroostCore}), like the turrets' and
 * drones' loops.
 */
public final class GunsCore {

    public static final String PERM_USE = "ironroost.gun.use";
    public static final String PERM_TYPE = "ironroost.gun.type.";
    public static final String PERM_TYPE_ALL = "ironroost.gun.type.all";
    public static final String PERM_GIVE = "ironroost.gun.command.give";
    public static final String PERM_LIST = "ironroost.gun.command.list";
    public static final String PERM_INFINITE = "ironroost.gun.ammo.infinite";

    /**
     * The gun files bundled in the jar, written to {@code guns/} once (one the owner deleted is not written again). Each
     * phase adds its default guns here (G02 rifle, pistol, smg; G03 shotgun; G04 sniper, lmg; G05 grenade,
     * rocket-launcher; G07 the knife, injection, flashbang, cluster grenade, airstrike, sticky grenade, revolver and
     * marksman rifle), one per line.
     */
    public static final List<String> BUNDLED_GUNS = List.of(
            "rifle.yml",  // G02
            "pistol.yml", // G02
            "smg.yml",    // G02
            "shotgun.yml", // G03
            "sniper.yml",  // G04
            "lmg.yml",     // G04
            "grenade.yml",         // G05
            "rocket-launcher.yml", // G05
            "knife.yml",           // G07
            "stim.yml",            // G07
            "flashbang.yml",       // G07
            "cluster-grenade.yml", // G07
            "airstrike.yml",       // G07
            "semtex.yml",          // G07
            "revolver.yml",        // G07
            "marksman-rifle.yml"   // G07
    );

    /** Bundled firearm ids eligible for subtle pack mechanism cues (equip and unmuted action fallbacks). */
    public static final java.util.Set<String> BUNDLED_FIREARM_IDS = java.util.Set.of(
            "rifle",
            "pistol",
            "smg",
            "shotgun",
            "sniper",
            "lmg",
            "rocket-launcher",
            "revolver",
            "marksman-rifle"
    );

    /** Subtle private pack-only equip cue for confirmed packed listeners. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue EQUIP_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.equip", 0.35f, 1.0f);
    /** Packed action-open cue routed via {@code playUnmuted} when a bundled gun configures vanilla action-open without explicit pack-sounds. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue ACTION_OPEN_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.open", 0.5f, 1.0f);
    /** Packed action-close cue routed via {@code playUnmuted} when a bundled gun configures vanilla action-close without explicit pack-sounds. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue ACTION_CLOSE_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.close", 0.5f, 1.0f);

    /** What a pressed key comes to: left to the server and the rest of the plugin, or taken by the gun. */
    public enum Input {
        PASS,
        HANDLED;

        public boolean handled() {
            return this == HANDLED;
        }
    }

    /** The gun a player has in hand, as {@link #inHand} found it. */
    public record Held(GunHolder holder, GunType type, GunStack stack, int slot) {
    }

    private final Platform platform;
    private final TurretsCore turrets;
    private final GameClock clock;
    private final GunRegistry registry = new GunRegistry();
    private final GunIdentities identities = new GunIdentities();
    private final Map<UUID, GunHolder> holders = new HashMap<>();
    private final Map<GunAction, GunActionHandler> handlers = new EnumMap<>(GunAction.class);
    private final List<GunPart<?>> parts = new ArrayList<>();
    /** Work for the start of the next tick (a drop-key action, once the server has put the gun back in hand). */
    private final List<Runnable> nextTick = new ArrayList<>();
    private GunSettings settings = GunSettings.DEFAULTS;
    private final GunFiring firing;
    private final GunReloading reloading;
    private final GunScoping scoping;
    private final GunExplosions explosions;
    private final tw.sunlittown.ironroost.gun.pack.GunPackService pack;
    private final tw.sunlittown.ironroost.gun.pack.PackSoundRouter soundRouter;
    private final GunShop shop = new GunShop(this);
    private final GunRepair repair = new GunRepair(this);
    private final GunMenus menus = new GunMenus(this);
    private Runnable stopTick = () -> { };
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
                turrets.ammo(), turrets::money));
        this.pack = new tw.sunlittown.ironroost.gun.pack.GunPackService(platform, turrets::lang, clock::now);
        this.soundRouter = new tw.sunlittown.ironroost.gun.pack.PackSoundRouter(platform, pack);
        this.scoping = new GunScoping(this);
        registerParts();
        registerHandlers();
        turrets.extraFiles.add(this::readFiles);
    }

    /** The sections of the gun files added by later phases ({@link GunPart}), one {@link #addPart} per line. */
    private void registerParts() {
        addPart(tw.sunlittown.ironroost.gun.damage.DamageSpec.PART); // G02
        addPart(ShotEffects.PART);                                    // G02
        addPart(ReloadEffects.PART);                                  // G03
        addPart(PackSounds.PART);                                     // G04R
        addPart(tw.sunlittown.ironroost.gun.shoot.RecoilSpec.PART);   // G04
        addPart(ScopeEffects.PART);                                   // G04
        addPart(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.PART); // G05
        addPart(tw.sunlittown.ironroost.gun.explode.ThrowSpec.PART);     // G05
        addPart(MeleeSpec.PART);                                      // G07
        addPart(InjectionSpec.PART);                                  // G07
        addPart(AirstrikeEffects.PART);                               // G07
        addPart(DualWieldSpec.PART);                                  // G07b
    }

    /** Who carries out each action. Later phases replace the {@link GunActionHandler#NOT_YET}s, one per line. */
    private void registerHandlers() {
        handlers.put(GunAction.SHOOT, firing::shoot);                  // G02

        handlers.put(GunAction.RELOAD, reloading::reload);             // G03

        handlers.put(GunAction.SWITCH_AMMO, reloading::switchAmmo);    // G03

        handlers.put(GunAction.SCOPE, scoping::scope);                 // G04

        handlers.put(GunAction.SWITCH_MODE, this::switchMode);
    }

    /** Adds a section of the gun files; read from the next start or reload on. */
    public void addPart(GunPart<?> part) {
        parts.add(part);
    }

    /** Sets who carries out an action. */
    public void handle(GunAction action, GunActionHandler handler) {
        handlers.put(action, java.util.Objects.requireNonNull(handler));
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
    /** Who counts as a player's friend for friendly fire (the drone friends list), besides towns (plan 5.2). */
    public void friends(java.util.function.BiPredicate<UUID, UUID> friends) {
        firing.friends(friends);
    }

    /**
     * Counts a gun's hit on one of Ironroost's drone bodies (G07): set by {@code IronroostCore} to the drones' own hit
     * counting ({@code DronesCore#bodyHit}), which applies the drone's hit damage, its cooldown and where players may
     * fight. Returns true if the hit counted.
     */
    @FunctionalInterface
    public interface DroneHits {
        boolean hit(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, Player shooter);

        /**
         * True if a hit by this shooter would count now (asked before {@code GunHitEvent} is called, so the event comes
         * only for hits that count, not for every pellet in the drone's hit cooldown; R3).
         */
        default boolean wouldCount(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, Player shooter) {
            return true;
        }
    }

    private DroneHits droneHits = (body, shooter) -> false;

    /** Who counts gun hits on drone bodies (G07). */
    public void droneHits(DroneHits hits) {
        this.droneHits = hits == null ? (body, shooter) -> false : hits;
    }

    DroneHits droneHits() {
        return droneHits;
    }

    /** A gun's blast at {@code at}: turrets nearby lose health as in any explosion, in the shooter's name (R3). */
    void turretBlast(Player shooter, org.bukkit.Location at) {
        if (at != null && at.getWorld() != null) {
            turrets.blast(at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), shooter);
        }
    }

    /** The block a bullet hit at {@code point} (just inside the face it struck, or a step back along its flight). */
    static tw.sunlittown.turrets.model.BlockPos blockHit(org.bukkit.World world, org.bukkit.util.Vector point,
                                                         org.bukkit.util.Vector face, org.bukkit.util.Vector direction) {
        if (world == null || point == null) {
            return null;
        }
        org.bukkit.util.Vector in = point.clone();
        if (face != null && face.lengthSquared() > 1e-9) {
            in.subtract(face.clone().normalize().multiply(0.01));
        } else if (direction != null && direction.lengthSquared() > 1e-9) {
            in.add(direction.clone().normalize().multiply(0.01));
        }
        return new tw.sunlittown.turrets.model.BlockPos(world.getName(), (int) Math.floor(in.getX()),
                (int) Math.floor(in.getY()), (int) Math.floor(in.getZ()));
    }

    /** The drone mark of an entity, or null if it is no drone body (G07). */
    tw.sunlittown.ironroost.drone.DroneBodies.Tag droneTag(org.bukkit.entity.Entity e) {
        return e == null ? null : platform.droneBodies().tagOf(e);
    }

    /** Shooting: fire modes, bullets, hits (G02). */
    public GunFiring firing() { return firing; }
    public GunReloading reloading() { return reloading; }
    /** Explosions, grenades and rockets (G05). */
    public GunExplosions explosions() { return explosions; }
    /** Scopes and zoom (G04). */
    public GunScoping scoping() { return scoping; }
    /** Ironroost's resource pack for the guns (G04R). */
    public tw.sunlittown.ironroost.gun.pack.GunPackService pack() { return pack; }
    /** Shared sound routing between resource-pack cues and vanilla fallbacks. */
    public tw.sunlittown.ironroost.gun.pack.PackSoundRouter soundRouter() { return soundRouter; }
    public GunShop shop() { return shop; }
    public GunRepair repair() { return repair; }
    public GunMenus menus() { return menus; }
    public boolean running() { return running; }
    public Lang lang() { return turrets.lang(); }

    /** A player's gun state, made on first use; null for a null player. */
    public GunHolder holder(Player p) {
        return p == null ? null : holders.computeIfAbsent(p.getUniqueId(), GunHolder::new);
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
        warnAmmoTooBig(types, ammo, found);
        warnUnknownEffects(types, port()::knownEffect, found);
        GunSettings next = GunSettings.read(config.getConfigurationSection("guns"), found);
        GunCombatSettings combat = GunCombatSettings.read(config.getConfigurationSection("guns"), bundledHitboxes(), found);
        var packNext = pack.prepare(config.getConfigurationSection("guns.resource-pack"), next.modelMode(), packModels(types),
                fallbackSounds(types, files.unitCatalog()), found);
        var zoom = tw.sunlittown.ironroost.gun.scope.ZoomSettings.read(config.getConfigurationSection("guns.zoom"), found);
        boolean blockDamage = config.getBoolean("guns.block-damage", false);
        org.bukkit.configuration.ConfigurationSection repairSection = config.getConfigurationSection("guns.repair");
        var repairRules = GunRepair.read(repairSection, types, found);
        java.nio.file.Path ammoPath = files.dataFolder().resolve(AmmoCatalog.FILE);
        GunShop.Raw shopRaw = GunShop.raw(types, java.nio.file.Files.isRegularFile(ammoPath)
                ? YamlConfiguration.loadConfiguration(ammoPath.toFile()) : null);
        return () -> {
            explosions.apply(blockDamage);
            apply(types, next, combat);
            pack.active(next.enabled());
            pack.apply(packNext);
            applyZoom(zoom);
            // prices are read once the reload is accepted: an "ammo:" part needs the ammo kinds now in use (G06)
            repair.apply(repairSection, repairRules, found);
            shop.load(shopRaw, turrets.upgrades().costKinds(), turrets.ammo().catalog().items(), found);
            checkMoney(found);
        };
    }

    /** Warns when some gun price or repair needs money and money can't be paid on this server (G06). */
    private void checkMoney(List<String> problems) {
        if (!shop.usesMoney() && !repair.usesMoney(registry.types())) {
            return;
        }
        if (!turrets.money().enabled()) {
            problems.add("config.yml money.enabled is false: gun and ammo prices in money (shop, repair) can't be paid");
        } else if (!platform.wallet().active()) {
            problems.add("No economy plugin found (needs Vault plus an economy plugin that works with Vault): gun and ammo"
                    + " prices in money (shop, repair) can't be paid for now; prices in items still work");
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

    /** PacketEvents was switched on or off while the server runs (plan V15). */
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

    /**
     * The vanilla sounds the guns play next to pack sounds: the {@code sounds:} written in every {@code effects.<effect>}
     * that also has {@code pack-sounds}. The pack silences the rare ones ({@link tw.sunlittown.ironroost.gun.pack.PackBuilder#RARE_FALLBACKS})
     * for its players ({@code guns.resource-pack.sounds: both}); any other is only warned about.
     * Default sounds an effect plays when it names none are never silenced.
     */
    static java.util.Set<String> fallbackSounds(Map<String, GunType> types) {
        return fallbackSounds(types, null);
    }

    static java.util.Set<String> fallbackSounds(Map<String, GunType> types, tw.sunlittown.ironroost.weapon.UnitCatalog units) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (GunType t : types.values()) {
            PackSounds ps = t.part(PackSounds.class);
            if (ps == null) {
                continue;
            }
            for (Map.Entry<String, List<ShotEffects.Sound>> e : ps.byEffect().entrySet()) {
                if (e.getValue().isEmpty()) {
                    continue;
                }
                for (Object line : t.settings().getList("effects." + e.getKey() + ".sounds", List.of())) {
                    String[] parts = String.valueOf(line).trim().split("\\s+");
                    if (parts.length > 0 && !parts[0].isEmpty()) {
                        out.add(ShotEffects.soundKey(parts[0]));
                    }
                }
            }
        }
        out.addAll(tw.sunlittown.ironroost.gun.pack.UnitSounds.fallbackSounds(units));
        return out;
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

    /**
     * An effect the server doesn't know (a misspelt name) would only fail quietly when the weapon is used (G08a): it is
     * warned about when the files are read. The weapon still loads; the effect is skipped when used.
     */
    static void warnUnknownEffects(Map<String, GunType> types, java.util.function.Predicate<String> known,
                                   List<String> found) {
        for (GunType t : types.values()) {
            InjectionSpec injection = InjectionSpec.of(t);
            if (injection.enabled()) {
                warnEffects(t, "injection.effects", injection.effects(), known, found);
            }
            tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast = GunExplosions.explosion(t);
            if (blast.enabled()) {
                warnEffects(t, "explosion.effects", blast.effects(), known, found); // bomblets share these
            }
        }
    }

    private static void warnEffects(GunType t, String path, List<EffectSpec> effects,
                                    java.util.function.Predicate<String> known, List<String> found) {
        for (EffectSpec fx : effects) {
            if (!known.test(fx.effect())) {
                found.add(tw.sunlittown.ironroost.config.ConfigProblems.format(t.file(), path, fx.effect(),
                        "is not an effect this server knows (misspelt?); it will be skipped when the weapon is used"));
            }
        }
    }

    /** An ammo kind worth more rounds than a gun's magazine (or one load step) holds can never be loaded into it. */
    private static void warnAmmoTooBig(Map<String, GunType> types, AmmoCatalog ammo, List<String> found) {
        if (ammo == null) {
            return;
        }
        for (GunType t : types.values()) {
            ReloadSpec r = t.reload();
            int most = r.stepwise() ? r.roundsPerLoad() : r.magazine();
            for (String code : r.ammo()) {
                tw.sunlittown.ironroost.ammo.AmmoItem kind = ammo.get(code);
                long lot = kind == null ? 0 : AmmoLot.of(r, kind).rounds();
                if (lot > most) {
                    found.add(tw.sunlittown.ironroost.config.ConfigProblems.format(t.file(), "reload.ammo", code,
                            "one " + code + " item is worth " + lot + " rounds, more than "
                                    + (r.stepwise() ? "one load step (reload.rounds-per-load)" : "the magazine")
                                    + " holds, so this gun can never load it"));
                }
            }
        }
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
                clearStates(p); // the tick leaves guns alone while they're off; the models must not stay behind
            }
        }
        firing.apply(combat);
        if (!next.enabled()) {
            firing.stopAll(); // bullets would otherwise hang in the air: the tick leaves guns alone while they're off
            explosions.stopAll();
            scoping.endAll();
            for (GunHolder h : holders.values()) {
                Player p = platform.player(h.player());
                if (p != null) {
                    writeBack(p); // nothing is written back while guns are off
                }
                h.hands().forEach(GunHolder::rest); // no reload or burst carries over to when they're on again
            }
        }
        for (GunType t : types.values()) {
            platform.declarePermission(t.permission(), "Use the " + t.id() + " gun");
        }
        port().ammoBarSizes(id -> ammoBarMagazine(registry.get(id)));
        port().loreOnWrite(stack -> {
            GunType t = registry.get(stack.typeId());
            return t == null || consumed(t) ? null : gunLore(t, stack.durability());
        });
        // guns in hand follow the new numbers at once (plan V09): magazines cut to size, removed modes changed
        for (GunHolder h : holders.values()) {
            h.hands().forEach(GunHolder::resetBar);
            Player p = platform.player(h.player());
            if (p != null && h.holding()) {
                inHandAt(p, h.slot());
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
        port().alsoHit(e -> droneTag(e) != null); // bullets and blasts reach drone bodies (G07)
        port().passThrough((e, shooter) -> { // but a shooter's bullets fly through their own drone (G07 review)
            tw.sunlittown.ironroost.drone.DroneBodies.Tag t = shooter == null ? null : droneTag(e);
            return t != null && shooter.equals(t.owner());
        });
        menus.register();
        for (Player p : platform.onlinePlayers()) {
            playerJoined(p);
        }
    }

    /** Writes every magazine kept in memory back to its item (plan 6.5: the plugin stopping). */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        stopTick.run();
        stopTick = () -> { };
        firing.stopAll();
        explosions.stopAll(); // blocks waiting to regenerate come back now
        for (Player p : platform.onlinePlayers()) {
            clearStates(p);
            writeBack(p);
        }
        scoping.endAll();
        holders.clear();
        nextTick.clear();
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

    /** The player leaves (or moves to another server): their magazines are written to the items first (plan 8). */
    public void playerLeft(Player p) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h != null) {
            clearStates(p);
            writeBack(p);
            scoping.end(p, h); // before the player's data is saved: the walk speed way must be undone by then
            // a kick in the middle of a shot leaves the tick holding this: with no gun in hand it fires nothing more
            h.hands().forEach(GunHolder::unequip);
            holders.remove(p.getUniqueId());
        }
        identities.forget(p.getUniqueId());
        explosions.removeShooter(p.getUniqueId()); // nobody left to answer for them (plan 5.2)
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
        if (!nextTick.isEmpty()) {
            List<Runnable> now = new ArrayList<>(nextTick);
            nextTick.clear();
            now.forEach(Runnable::run);
        }
        if (!settings.enabled()) {
            return;
        }
        boolean look = ticks % 10 == 0;
        for (Player p : platform.onlinePlayers()) {
            GunHolder h = holders.get(p.getUniqueId());
            if (look) {
                inHand(p);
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
        writeBackIdle(clock.now());
        long now = clock.now();
        for (Player p : platform.onlinePlayers()) {
            GunHolder h = holders.get(p.getUniqueId());
            if (h != null) {
                for (GunHolder hand : h.hands()) {
                    showState(p, hand);
                    syncAmmoBar(p, hand, now);
                }
            }
        }
    }

    /**
     * Writes back the magazines of players who stopped firing {@code write-back-idle-ticks} ago (plan 6.5): shots only
     * changed memory, so a gun left alone is written once. A gun that couldn't be found is tried again a write-back
     * interval later.
     */
    private void writeBackIdle(long now) {
        int idle = settings.writeBackIdleTicks();
        for (Player p : platform.onlinePlayers()) {
            GunHolder h = holders.get(p.getUniqueId());
            if (h == null || !h.hasUnwritten()) {
                continue;
            }
            long last = Long.MIN_VALUE;
            boolean busy = false;
            for (GunHolder hand : h.hands()) { // both hands while dual wielding (G07b)
                busy |= hand.firing() || hand.burstLeft() > 0;
                last = Math.max(last, hand.lastShotTick());
            }
            if (busy) {
                continue;
            }
            long since = last == Long.MIN_VALUE ? idle : now - last;
            if (since >= idle && (since - idle) % idle == 0) {
                writeBack(p);
            }
        }
    }

    // ------------------------------------------------------------------ sounds

    /**
     * Plays a gun's {@code effect} sounds at {@code at} (plan 6.6): players who loaded Ironroost's resource pack hear the
     * effect's {@code pack-sounds}, everyone else its vanilla {@code sounds}. While nobody has the pack (or the effect
     * has no pack sounds) the vanilla sounds play the usual way, as one sound in the world.
     */
    public void sound(GunType type, String effect, org.bukkit.Location at, List<ShotEffects.Sound> vanilla) {
        PackSounds ps = type == null ? null : type.part(PackSounds.class);
        List<ShotEffects.Sound> packed = ps == null ? null : ps.of(effect);
        if (packed == null && type != null) {
            tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue mechanism = defaultActionPackSound(type, effect, vanilla);
            if (mechanism != null) {
                soundRouter.playUnmuted(at, toCues(vanilla), List.of(mechanism));
                return;
            }
        }
        soundRouter.play(at, toCues(vanilla), toCues(packed));
    }

    /** True for bundled firearm types (not melee, injection, or consumed throwables). */
    static boolean isBundledFirearm(GunType type) {
        return type != null
                && BUNDLED_FIREARM_IDS.contains(type.id())
                && !consumed(type)
                && !MeleeSpec.of(type).enabled()
                && !InjectionSpec.of(type).enabled();
    }

    /**
     * Default packed action cue for bundled firearms that configure vanilla {@code effects.action-open.sounds} or
     * {@code effects.action-close.sounds} without an explicit {@code pack-sounds} key (including explicit empty lists).
     */
    static tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue defaultActionPackSound(
            GunType type, String effect, List<ShotEffects.Sound> vanilla) {
        if (vanilla == null || vanilla.isEmpty() || !isBundledFirearm(type)) {
            return null;
        }
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue cue;
        if ("action-open".equals(effect)) {
            cue = ACTION_OPEN_CUE;
        } else if ("action-close".equals(effect)) {
            cue = ACTION_CLOSE_CUE;
        } else {
            return null;
        }
        org.bukkit.configuration.ConfigurationSection cfg = type.settings();
        String base = "effects." + effect;
        if (cfg == null || !cfg.contains(base + ".sounds", true) || cfg.contains(base + ".pack-sounds", true)) {
            return null;
        }
        return cue;
    }

    private static List<tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue> toCues(List<ShotEffects.Sound> sounds) {
        if (sounds == null || sounds.isEmpty()) {
            return List.of();
        }
        List<tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue> out = new ArrayList<>(sounds.size());
        for (ShotEffects.Sound s : sounds) {
            out.add(new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue(s.name(), s.volume(), s.pitch()));
        }
        return out;
    }

    // ------------------------------------------------------------------ the gun in hand

    /**
     * The gun in the player's main hand, as kept in memory (newer than its item between shots), or null if they hold no
     * gun of a known type. Taking a gun in hand is noticed here: the gun before is written back, a copied id is replaced
     * (plan 3.2) and the item is made to fit its type as it is now.
     */
    public Held inHand(Player p) {
        return inHandAt(p, port().slot(p, Hand.MAIN));
    }

    /**
     * {@link #take}, then the off hand ({@link #syncOffHand}), then the view follows (a zoom ends with the gun leaving the
     * hand, and when the player starts dual wielding).
     */
    private Held inHandAt(Player p, int slot) {
        Held held = take(p, Hand.MAIN, slot);
        GunHolder h = holder(p);
        if (syncOffHand(p, held) != null && h.zooming()) {
            scoping.zoomOut(p, h); // two guns can't be aimed (G07b)
        }
        scoping.sync(p, h);
        return held;
    }

    /**
     * The gun in the off hand while the player dual wields (G07b), taken in hand like the main hand's: both hands hold
     * guns whose files allow it ({@code dual-wield: true}) and {@code guns.dual-wield.enabled} is on. Otherwise the off
     * hand's gun is let go (written back) and null is returned: a gun alone in the off hand does nothing.
     */
    private Held syncOffHand(Player p, Held main) {
        GunHolder mainHand = holder(p);
        GunType offType = port().held(p, Hand.OFF).map(s -> registry.get(s.typeId())).orElse(null);
        // both guns must allow it and the player may use both (design note): otherwise the main hand's gun keeps all
        // its keys, its scope included, instead of losing the left click to a gun that can't fire
        boolean dual = main != null && settings.dualWield() && DualWieldSpec.allows(main.type())
                && DualWieldSpec.allows(offType) && mayUse(p, main.type()) && mayUse(p, offType);
        if (!dual) {
            GunHolder off = mainHand.offHandIfAny();
            if (off != null && off.holding()) {
                clearState(p, off);
                writeBack(p);
                off.unequip();
            }
            return null;
        }
        boolean was = mainHand.offHandIfAny() != null && mainHand.offHandIfAny().holding();
        Held off = take(p, Hand.OFF, GunPort.OFF_HAND_SLOT);
        if (off != null && !was) {
            p.sendActionBar(lang().get("gun.dual.started", "main", name(main.type()), "off", name(off.type())));
        }
        return off;
    }

    /** True if the player holds a gun in each hand and both count (G07b), as last looked at. */
    public boolean dualWielding(Player p) {
        GunHolder h = holders.get(p.getUniqueId());
        GunHolder off = h == null ? null : h.offHandIfAny();
        return off != null && off.holding() && h.holding();
    }

    /** The gun in the hand {@code h} is for, as {@link #inHand} finds it (the off hand's only while dual wielding). */
    public Held inHandOf(Player p, GunHolder h) {
        Held main = inHand(p);
        if (h.hand() == Hand.MAIN) {
            return main;
        }
        GunHolder off = holder(p).offHandIfAny();
        return main != null && off != null && off.holding() ? take(p, Hand.OFF, GunPort.OFF_HAND_SLOT) : null;
    }

    private Held take(Player p, Hand hand, int slot) {
        GunPort port = port();
        Optional<GunStack> raw = port.at(p, slot);
        GunHolder h = hand == Hand.MAIN ? holder(p) : holder(p).offHand();
        GunType type = raw.map(s -> registry.get(s.typeId())).orElse(null);
        if (raw.isEmpty() || type == null) {
            if (h.holding()) {
                clearState(p, h);
                writeBack(p);
                h.unequip();
            }
            return null;
        }
        GunStack item = raw.get();
        if (h.holding() && item.gunId().equals(h.gunId()) && h.slot() == slot) {
            GunStack now = newest(h, item);
            GunStack fitted = type.fit(now);
            if (fitted != now) {
                port.write(p, slot, fitted);
                h.remember(fitted, false);
            } else if (!now.equals(h.current())) {
                h.remember(now, !now.equals(item)); // the item changed under memory: the item (or fewer rounds) wins
            }
            return new Held(h, type, fitted, slot);
        }
        if (h.holding()) {
            clearState(p, h);
            writeBack(p);
            h.unequip();
            // the write-back may have written this very gun (it was in the other hand, or memory held it unwritten):
            // read it again, or the item's count from before would win over memory's lower one (G07b)
            item = port.at(p, slot).orElse(item);
        }
        GunIdentities.Place here = new GunIdentities.Place(p.getUniqueId(), slot);
        UUID id = item.gunId();
        GunStack base = newest(h, item);
        boolean write = false;
        if (consumed(type)) {
            // a stack of grenades: every one shares the type's id and nothing is kept per item, so copies are harmless
            GunStack fitted = type.fit(base.gunId().equals(stackId(type)) ? base : base.withGunId(stackId(type)));
            if (fitted != item) {
                port.write(p, slot, fitted);
            }
            h.equip(fitted, slot, clock.now(), false);
            return new Held(h, type, fitted, slot);
        }
        if (!identities.mayKeep(id, here, place -> stillThere(place, id))) {
            base = base.withGunId(UUID.randomUUID());
            write = true;
        }
        GunStack fitted = type.fit(base);
        if (write || fitted != base) {
            port.write(p, slot, fitted);
        }
        identities.claim(fitted.gunId(), here);
        h.equip(fitted, slot, clock.now(), !fitted.equals(port.at(p, slot).orElse(null)));
        return new Held(h, type, fitted, slot);
    }

    /**
     * The gun as it is now, from its item and what memory holds for its id. Memory is newer than the item only while it
     * holds rounds not yet written back; even then it may only ever have fewer rounds and less wear than the item (shots
     * only take away, and everything that adds, like a finished reload, is written at once). Anything else means the
     * item changed somewhere memory didn't see (it was put in a chest and used by another player, an admin edited it):
     * the item wins. So taking a gun in hand can lose rounds, never gain them (plan 6.5).
     */
    private static GunStack newest(GunHolder h, GunStack item) {
        GunStack cached = h.cached(item.gunId());
        if (cached == null || !h.unwritten(item.gunId()) || cached.equals(item)) {
            return item;
        }
        if (!cached.typeId().equals(item.typeId()) || !cached.ammoId().equals(item.ammoId())) {
            return item; // not the same loaded gun any more: memory's rounds can't be counted on it
        }
        GunStack lower = cached.withMagazine(Math.min(cached.magazine(), item.magazine()))
                .withDurability(Math.min(cached.durability(), item.durability()));
        // nor more paid-for rounds than either says (R2): what may come back as items only ever shrinks too
        int paid = Math.min(lower.paidRounds(), Math.min(cached.paidRounds(), item.paidRounds()));
        return lower.withFreeRounds(lower.magazine() - paid);
    }

    private boolean stillThere(GunIdentities.Place place, UUID id) {
        Player q = platform.player(place.player());
        return q != null && port().at(q, place.slot()).map(s -> s.gunId().equals(id)).orElse(false);
    }

    /** The type of the gun in the main hand, or null. Cheap: doesn't take the gun in hand. */
    public GunType typeInHand(Player p) {
        return port().held(p, Hand.MAIN).map(s -> registry.get(s.typeId())).orElse(null);
    }

    /** True if the item is a gun (of any type, known or not). */
    public boolean isGun(ItemStack item) {
        return item != null && port().read(item).isPresent();
    }

    /** True if {@code p} may use guns of this type (ironroost.gun.use, and the type's own or .all, not set false). */
    public boolean mayUse(Player p, GunType type) {
        String own = type.permission();
        return p.hasPermission(PERM_USE) && (p.hasPermission(own) || p.hasPermission(PERM_TYPE_ALL))
                && !(p.isPermissionSet(own) && !p.hasPermission(own));
    }

    // ------------------------------------------------------------------ keys

    /**
     * A key pressed with a gun in the main hand (plan 6.3). Returns {@link Input#HANDLED} when the gun takes the key: the
     * listener then cancels the event, so the base item does nothing and other plugins' and Ironroost's own handlers of
     * that event (the drone hotkey) leave it alone. A key no action of the gun uses is {@link Input#PASS}.
     */
    public Input input(Player p, GunTrigger.Key key) {
        if (!running || !settings.enabled() || p.getGameMode() == GameMode.SPECTATOR) {
            return Input.PASS;
        }
        Held held = inHand(p);
        if (held == null) {
            return Input.PASS;
        }
        long tick = clock.now();
        GunHolder h = held.holder();
        Boolean earlier = h.answeredThisTick(key, tick);
        if (earlier != null) {
            return earlier ? Input.HANDLED : Input.PASS; // one press the server reported twice
        }
        Input answer = decide(p, key, held, tick);
        h.answered(key, tick, answer.handled());
        return answer;
    }

    private Input decide(Player p, GunTrigger.Key key, Held held, long tick) {
        GunHolder h = held.holder();
        if (key == GunTrigger.Key.LEFT_CLICK && h.justDroppedGun(tick)) {
            return Input.HANDLED; // the client swings the arm after a drop; that is no left click
        }
        Held off = dualPartner(p, held);
        if (off != null) {
            // dual wielding (G07b): the left click fires the off hand's gun, the drop key reloads both, nothing aims
            if (key == GunTrigger.Key.LEFT_CLICK) {
                use(p, off, GunAction.SHOOT, key, tick);
                return Input.HANDLED;
            }
            if (key == GunTrigger.Key.DROP) {
                off.type().keys().actionFor(key, p.isSneaking()).filter(a -> a == GunAction.RELOAD)
                        .ifPresent(a -> use(p, off, a, key, tick));
            }
        }
        Optional<GunAction> action = held.type().keys().actionFor(key, p.isSneaking());
        if (action.isEmpty()) {
            return off != null && key == GunTrigger.Key.DROP ? Input.HANDLED : Input.PASS;
        }
        if (off != null && action.get() == GunAction.SCOPE) {
            return Input.HANDLED; // two guns can't be aimed
        }
        return use(p, held, action.get(), key, tick);
    }

    /** The off hand's gun while the player dual wields with {@code main} in the main hand, else null (G07b). */
    private Held dualPartner(Player p, Held main) {
        GunHolder off = main.holder().offHandIfAny();
        return off == null || !off.holding() ? null : take(p, Hand.OFF, GunPort.OFF_HAND_SLOT);
    }

    /** Runs an action of the gun in one hand, if the player may use it there now. */
    private Input use(Player p, Held held, GunAction action, GunTrigger.Key key, long tick) {
        GunHolder h = held.holder();
        if (!mayUse(p, held.type())) {
            if (h.mayTellDenied(tick)) {
                lang().send(p, "gun.no-permission", "gun", name(held.type()));
            }
            return Input.HANDLED;
        }
        if (circumstances(held.type(), action).blockedBy(h.situations(p, held.stack())) != null) {
            return Input.HANDLED;
        }
        handlers.get(action).handle(new GunUse(p, h, held.type(), held.stack(), held.slot(), action, key, tick));
        return Input.HANDLED;
    }

    /** The deny-when/only-when of an action ({@code shoot:} for shooting, {@code scope:} for scoping; none for the rest). */
    static Circumstances circumstances(GunType type, GunAction action) {
        return switch (action) {
            case SHOOT -> type.shoot().circumstances();
            case SCOPE -> type.scope().circumstances();
            default -> Circumstances.NONE;
        };
    }

    /**
     * The drop key was used and the server is about to drop {@code dropped}. Returns true to cancel the drop: the gun
     * stays and its drop-key action (reload) runs next tick, once the gun is back in hand. A drop from an inventory screen
     * (an inventory click came just before), a dead player's drop and a gun with nothing on the drop key really drop,
     * with the magazine kept in memory written onto the dropped item first.
     */
    public boolean dropKey(Player p, ItemStack dropped) {
        Optional<GunItemData.Read> read = port().read(dropped);
        if (read.isEmpty()) {
            return false;
        }
        GunStack stack = read.get().stack();
        GunHolder h = holder(p);
        long tick = clock.now();
        GunType type = registry.get(stack.typeId());
        boolean keyUsed = type != null && running && settings.enabled() && p.getGameMode() != GameMode.SPECTATOR
                && !p.isDead() && !h.clickedInventoryRecently(tick) && mayUse(p, type)
                && (type.keys().actionFor(GunTrigger.Key.DROP, p.isSneaking()).isPresent()
                        || h.current() != null && h.current().gunId().equals(stack.gunId()) && offHandUsesDropKey(p, h));
        if (!keyUsed) {
            released(p, dropped, stack);
            return false;
        }
        h.droppedGun(tick);
        UUID kept = stack.gunId();
        nextTick.add(() -> {
            // only for the gun Q was pressed on: after a quick slot change the key must not reload the next one
            if (platform.player(p.getUniqueId()) != null
                    && port().held(p, Hand.MAIN).filter(s -> s.gunId().equals(kept)).isPresent()) {
                input(p, GunTrigger.Key.DROP);
            }
        });
        return true;
    }

    /**
     * True while the player dual wields and the off hand's gun reloads with the drop key (G08a): the drop key is then the
     * off hand's reload, so a main-hand gun with nothing on that key stays in hand instead of being thrown away. Only a
     * reload counts, the one off-hand action {@code decide} runs on Q; any other action there would keep the gun from
     * being dropped while doing nothing.
     */
    private boolean offHandUsesDropKey(Player p, GunHolder main) {
        GunHolder off = main.offHandIfAny();
        if (off == null || !off.holding() || !main.holding() || off.current() == null) {
            return false;
        }
        GunType offType = registry.get(off.current().typeId());
        return offType != null && mayUse(p, offType)
                && offType.keys().actionFor(GunTrigger.Key.DROP, p.isSneaking()).filter(a -> a == GunAction.RELOAD)
                        .isPresent();
    }

    /** A gun item leaves the player (dropped, put in a chest): the newest magazine goes onto it, and memory forgets it. */
    public void released(Player p, ItemStack item, GunStack onItem) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h == null) {
            return;
        }
        GunStack newest = newest(h, onItem);
        if (!newest.equals(onItem)) {
            port().rewrite(item, newest);
        }
        clearStateOn(item, onItem);
        if (onItem.gunId().equals(h.gunId())) {
            h.unequip();
            scoping.sync(p, h);
        }
        GunHolder off = h.offHandIfAny();
        if (off != null && onItem.gunId().equals(off.gunId())) {
            off.unequip();
        }
        h.forget(onItem.gunId());
    }

    /**
     * The swap-hands key with a gun in the main hand, after the gun and the drone hotkey had their turn
     * ({@code cancel.swap-hands}): true if the gun must still not move to the off hand.
     */
    public boolean keepsGunInHand(Player p) {
        GunType type = typeInHand(p);
        return type != null && settings.enabled() && type.cancel().swapHands();
    }

    /** The hands' items were swapped: both hands are looked at again next tick, once the server has moved them (G07b). */
    public void handsSwapped(Player p) {
        if (running) {
            nextTick.add(() -> {
                if (platform.player(p.getUniqueId()) != null) {
                    inHand(p);
                }
            });
        }
    }

    /** True if the gun in the main hand may not break blocks ({@code cancel.break-blocks}). */
    public boolean blocksBreaking(Player p) {
        GunType type = typeInHand(p);
        return type != null && settings.enabled() && type.cancel().breakBlocks();
    }

    /** The player selects another hotbar slot: the gun before is written back, the new one (if any) taken in hand. */
    public void slotChanged(Player p, int newSlot) {
        if (!running || p == null) {
            return;
        }
        GunHolder before = holders.get(p.getUniqueId());
        UUID previousGunId = before != null && before.holding() ? before.gunId() : null;
        int previousSlot = before != null && before.holding() ? before.slot() : -1;
        Held held = inHandAt(p, newSlot);
        if (held != null && settings.enabled() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR
                && (previousSlot != held.slot() || !held.stack().gunId().equals(previousGunId))
                && isBundledFirearm(held.type())) {
            soundRouter.playPrivateConfirmed(p, EQUIP_CUE);
        }
    }

    /**
     * An inventory click: a drop right after it comes from the inventory screen, not the drop key. The click runs before
     * anything moves, so magazines are written to the items here first: the server is never told when a player opens
     * their own inventory, and a gun moved onto the cursor or into the crafting grid could not be found later.
     */
    public void inventoryClicked(Player p) {
        holder(p).inventoryClicked(clock.now());
        writeBack(p);
    }

    /** An inventory screen opens (plan 6.5): magazines are written to the items, which the player may now move. */
    public void inventoryOpened(Player p) {
        writeBack(p);
    }

    /** The player died (plan 6.5): magazines are written to the items about to drop, then to the ones kept. */
    public void died(Player p, List<ItemStack> drops) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h == null) {
            return;
        }
        List<UUID> dropped = new ArrayList<>();
        for (ItemStack item : drops) {
            port().read(item).ifPresent(r -> {
                GunStack newest = newest(h, r.stack());
                if (!newest.equals(r.stack())) {
                    port().rewrite(item, newest);
                }
                clearStateOn(item, r.stack());
                if (h.unwritten(newest.gunId())) {
                    h.remember(newest, true); // what the inventory's item gets below: the same as the dropped one
                }
                dropped.add(r.stack().gunId());
            });
        }
        clearStates(p); // a gun that stays (keepInventory, a grave plugin) keeps no state model either
        // the inventory too, before memory forgets the dropped guns: a grave plugin may take the items from there (R2)
        writeBack(p);
        dropped.forEach(h::forget);
        h.unequip();
        if (h.offHandIfAny() != null) {
            h.offHandIfAny().unequip();
        }
        scoping.end(p, h);
    }

    /**
     * A creative-mode inventory action put {@code item} on the cursor or in a slot. In creative mode the middle click
     * copies an item whole, id included, so a gun coming this way gets a new id (plan 3.2, V07). Returns true if the item
     * was changed.
     */
    public boolean creativeItem(Player p, ItemStack item) {
        Optional<GunItemData.Read> read = port().read(item);
        if (read.isEmpty()) {
            return false;
        }
        GunStack s = read.get().stack();
        if (consumed(registry.get(s.typeId()))) {
            return false; // grenades share one id per type and keep nothing of their own (G05)
        }
        GunHolder h = holders.get(p.getUniqueId());
        GunStack newest = h == null ? s : newest(h, s);
        port().rewrite(item, newest.withGunId(UUID.randomUUID()));
        return true;
    }

    /** Writes every magazine of the player kept in memory that differs from its item back onto the item (plan 6.5). */
    public void writeBack(Player p) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h == null) {
            return;
        }
        for (GunStack s : h.takeUnwritten()) {
            if (!writeOnto(p, h, s)) {
                // not in the inventory now (on the cursor, in the crafting grid, given away): memory keeps the lower count,
                // which is used if the gun comes back into this player's hand (see newest), so its item can't gain rounds
                h.remember(s, true);
            }
        }
        h.trim();
    }

    /** Writes a gun onto its item: the slot it is held in first (a copy elsewhere with the same id must not get it). */
    private boolean writeOnto(Player p, GunHolder h, GunStack s) {
        for (GunHolder hand : h.hands()) { // the hand holding it first, the off hand's too (G07b)
            if (s.gunId().equals(hand.gunId()) && hand.slot() >= 0
                    && port().at(p, hand.slot()).map(onItem -> onItem.gunId().equals(s.gunId())).orElse(false)) {
                return port().write(p, hand.slot(), s);
            }
        }
        return port().writeBack(p, s);
    }

    /** The magazine size shown on the durability bar for {@code type} (0 = no bar). */
    int ammoBarMagazine(GunType type) {
        return settings.ammoBarEnabled() && AmmoBar.hasBar(type) ? type.reload().magazine() : 0;
    }

    /** Updates the held gun's durability bar live from memory (throttled by {@code guns.ammo-bar}). */
    private void syncAmmoBar(Player p, GunHolder h, long now) {
        if (!h.holding()) {
            return;
        }
        GunStack s = h.current();
        if (s == null) {
            return;
        }
        int mag = ammoBarMagazine(registry.get(h.typeId()));
        int want = mag > 0 ? AmmoBar.damage(s.magazine(), mag) : 0;
        if (want == h.shownBarDamage()) {
            return;
        }
        int every = pack.usesPackSounds(p.getUniqueId()) ? settings.ammoBarUpdateTicks() : settings.ammoBarTicksWithoutPack();
        if (h.shownBarDamage() >= 0 && h.lastBarUpdateTick() != Long.MIN_VALUE && now - h.lastBarUpdateTick() < every) {
            return;
        }
        boolean sent = port().showAmmoBar(p, h.slot(), h.gunId(), s.magazine(), mag);
        h.shownBarDamage(want, now, sent);
    }

    // ------------------------------------------------------------------ state models (G07b, plan 6.6)

    /** The states a gun in hand can show, best first; each is the second custom model data string. */
    public static final List<String> STATES = ModelMode.STATES;
    /** Ticks after a shot before a sprinting player's gun is lowered again. */
    static final int SPRINT_POSE_AFTER_SHOT = 20;

    /**
     * What the gun in a hand is doing, as its model shows it ({@code guns.resource-pack.state-models}): reloading or
     * working its action, else aimed (with {@code guns.aim-pose} raised, before all others), else empty, else carried sprinting (not while firing); "" for none.
     */
    String stateOf(Player p, GunHolder h, GunType type) {
        if (p.isDead()) {
            return ""; // a kept gun is taken in hand again while its owner is dead
        }
        if (h.zooming() && settings.aimPose()) {
            return ModelMode.RAISED; // also while the action is worked: the arms stay up, so the gun must fit them
        }
        if (h.job() != null) {
            return "reload";
        }
        if (h.zooming()) {
            return "aim";
        }
        GunStack s = h.current();
        if (s != null && s.magazine() <= 0 && !MeleeSpec.of(type).enabled()) {
            return "empty";
        }
        boolean firing = h.lastShotTick() != Long.MIN_VALUE && clock.now() - h.lastShotTick() < SPRINT_POSE_AFTER_SHOT;
        return p.isSprinting() && !firing ? "sprint" : "";
    }

    /** The custom model data strings of a gun item of this type showing {@code state} ("" = none), or null for no model. */
    List<String> modelStrings(GunType type, String state) {
        if (type == null || !type.item().hasModel()) {
            return null;
        }
        String cmd = ModelMode.customModelData(type.item().model());
        if (state.isEmpty()) {
            return settings.modelMode() == ModelMode.ITEM_MODEL ? List.of() : List.of(cmd);
        }
        return List.of(cmd, state);
    }

    /**
     * Shows the state of the gun in one hand on its item when it changed (G07b). Only the custom model data strings
     * change, never the gun's data. With the setting off nothing is touched, except the items this server marked.
     */
    private void showState(Player p, GunHolder h) {
        if (!h.holding()) {
            return;
        }
        GunType type = registry.get(h.typeId());
        boolean usable = type != null && !consumed(type);
        boolean on = settings.stateModels() && usable && type.item().hasModel();
        boolean raised = settings.aimPose() && usable && type.item().hasModel() && h.zooming();
        String want = on ? stateOf(p, h, type) : raised ? ModelMode.RAISED : "";
        String shown = h.shownState();
        if (shown == null && usable && !MeleeSpec.of(type).enabled()) {
            port().stillArm(p, h.slot(), h.gunId()); // the left click aims or fires; it is no punch
        }
        if (shown == null && !on) {
            takeLeftoverStateOff(p, h, type); // a gun that left a hand while showing a state, before the setting went off
            shown = "";
            h.shownState(shown);
        }
        if (want.equals(shown)) {
            return;
        }
        List<String> strings = modelStrings(type, want);
        if (strings != null) {
            port().modelStrings(p, h.slot(), h.gunId(), strings);
        }
        h.shownState(want);
    }

    /**
     * With state models off, a gun just taken in hand may still carry one: it left a hand some way the server doesn't
     * report (moved in the player's own inventory) while the setting was on. Only such an item is touched; one without a
     * state string never is, so with the setting off from the start nothing is ever rewritten.
     */
    private void takeLeftoverStateOff(Player p, GunHolder h, GunType type) {
        List<String> now = port().modelStrings(p, h.slot(), h.gunId());
        if (now == null || now.size() < 2 || !STATES.contains(now.get(1))) {
            return;
        }
        List<String> plain = modelStrings(type, "");
        port().modelStrings(p, h.slot(), h.gunId(), plain != null ? plain : List.of(now.get(0)));
    }

    /** Takes the state models off the guns in both of a player's hands. */
    private void clearStates(Player p) {
        GunHolder h = holders.get(p.getUniqueId());
        if (h != null) {
            for (GunHolder hand : h.hands()) {
                clearState(p, hand);
            }
        }
    }

    /** The gun in a hand leaves it: a state it shows is taken off its item (still in that slot). */
    private void clearState(Player p, GunHolder h) {
        String shown = h.shownState();
        if (shown == null || shown.isEmpty() || !h.holding()) {
            return;
        }
        List<String> strings = modelStrings(registry.get(h.typeId()), "");
        if (strings != null) {
            port().modelStrings(p, h.slot(), h.gunId(), strings);
        }
        h.shownState("");
    }

    /** A gun item leaves the player (dropped, dying): no state model goes with it. */
    private void clearStateOn(ItemStack item, GunStack onItem) {
        if (!settings.stateModels() && !anyStateShown()) {
            return;
        }
        List<String> strings = modelStrings(registry.get(onItem.typeId()), "");
        if (strings != null) {
            port().modelStrings(item, strings);
        }
    }

    private boolean anyStateShown() {
        for (GunHolder h : holders.values()) {
            for (GunHolder hand : h.hands()) {
                if (hand.shownState() != null && !hand.shownState().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ G01's own action

    /** The mode key: the next fire mode of the gun's {@code shoot.modes}, written to the item at once. */
    private void switchMode(GunUse use) {
        FireMode next = use.type().shoot().next(use.stack().mode());
        if (next == use.stack().mode()) {
            return;
        }
        GunStack changed = use.stack().withMode(next);
        use.holder().remember(changed, false);
        port().write(use.player(), use.slot(), changed);
        lang().send(use.player(), "gun.mode.switched", "mode", lang().get("gun.mode." + next.key()), "gun", name(use.type()));
    }

    // ------------------------------------------------------------------ items

    /** A new gun item of this type with a full magazine (an admin's give; the shop decides its own in G06). */
    public ItemStack newItem(GunType type) {
        GunStack stack = type.newStack(consumed(type) ? stackId(type) : UUID.randomUUID());
        return port().create(stack, look(type, stack));
    }

    /**
     * True for a gun used up when thrown (a grenade; G05). Such items carry no magazine of their own and share one id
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

    /** A read-only picture of a gun for the API and the placeholders (G06). */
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

    /** How a gun item of this type looks in the shop (plan 6.6: the model as config.yml's model-mode says). */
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
