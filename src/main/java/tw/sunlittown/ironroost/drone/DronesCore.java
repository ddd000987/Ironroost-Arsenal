package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.DamageScale;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.store.PlayerLeases;
import tw.sunlittown.turrets.ammo.HeldHandOvers;
import tw.sunlittown.ironroost.store.PackChoice;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.ironroost.weapon.Upgrades;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Platform;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToIntFunction;
import java.util.random.RandomGenerator;

/**
 * The drone part of the plugin (the machine-gun drone end to end): players' drone data, summoning, following,
 * parking, hits on drones, loading ammo, and moving between servers. Uses the turret
 * part's shared services — the ammo service, the target rules, the protection hooks, the storage and the plugin's one
 * clock — and never a copy of them. Main thread only, except database work, which runs on the platform's async
 * executor and comes back to the main thread before it changes anything.
 */
public final class DronesCore {

    /** Why a summon (or another request) was refused: a language key under {@code drone.}. */
    public record Answer(boolean ok, String key, Object[] placeholders) {
        static Answer ok(String key, Object... ph) { return new Answer(true, key, ph); }
        static Answer no(String key, Object... ph) { return new Answer(false, key, ph); }
    }

    public static final String PERM_USE = "ironroost.arsenal.drone.use";
    public static final String PERM_TYPE = "ironroost.arsenal.drone.type.";
    public static final String PERM_TYPE_ALL = "ironroost.arsenal.drone.type.all";
    public static final String PERM_INFINITE = "ironroost.arsenal.drone.ammo.infinite.";
    /** Fly one's drone by hand. */
    public static final String PERM_PILOT = "ironroost.arsenal.drone.pilot";
    public static final String PERM_TARGET_PLAYERS = "ironroost.arsenal.drone.target.players";
    public static final String PERM_GROUP = "ironroost.arsenal.drone.group.";
    public static final String PERM_BYPASS_LIMIT = "ironroost.arsenal.drone.bypass.limit";
    public static final String PERM_BYPASS_COOLDOWN = "ironroost.arsenal.drone.bypass.cooldown";
    public static final String PERM_BYPASS_REGION = "ironroost.arsenal.drone.bypass.region";

    private final Platform platform;
    private final TurretsCore turrets;
    private final GameClock clock;
    private final RandomGenerator random;
    /** Drones' own timers and locks: never shared with turrets, whose upkeep forgets anything that isn't a turret. */
    private final RuntimeTable runtimes = new RuntimeTable();
    /**
     * The tick from which a drone's weapon may act again, kept while the drone is
     * put away or given a new body, so neither recharges it. By drone id; memory only.
     */
    private final Map<UUID, Long> actionReady = new HashMap<>();
    /**
     * When each player last summoned or put away a drone, for {@code drones.summon-cooldown-seconds}; kept while they are
     * gone, so rejoining doesn't skip it. By player id; memory only.
     */
    private final Map<UUID, Long> cooldownFrom = new HashMap<>();
    private final DroneSessions sessions = new DroneSessions(this);
    private final DroneUpkeep upkeep = new DroneUpkeep(this);
    private final DroneLooks looks = new DroneLooks(this);
    private final DroneHits hits = new DroneHits(this);
    private final DroneAmmo ammo = new DroneAmmo(this);
    private final DroneOrders orders = new DroneOrders(this);
    /** Active drones by unit id (to find the drone a hit or an event is about). */
    private final Map<UUID, PlayerDrones> activeByUnit = new HashMap<>();
    private final DroneTicker ticker;
    /** Shells and missiles in the air. */
    private final DroneProjectiles projectiles = new DroneProjectiles();
    /** What the shield drones do, and who has a shield. */
    private final ShieldDuty shields = new ShieldDuty(this);
    private final DroneOutages outages = new DroneOutages(this);
    private final DronePilots pilots;
    private volatile DroneSettings settings = DroneSettings.DEFAULTS;
    private volatile Map<String, DroneType> types = Map.of();
    private volatile Map<String, DronePrices> prices = Map.of();
    private DamageScale damageScale = DamageScale.NONE;
    private Map<String, DamageScale> damageScales = Map.of();
    private final DroneTrade trade = new DroneTrade(this);
    private final DroneControl control = new DroneControl(this);
    private List<tw.sunlittown.turrets.upgrade.Cost> controllerPrice = List.of();
    private final DroneAdmin admin = new DroneAdmin(this);
    private final DroneMenus menus = new DroneMenus(this);
    private final GuardDuty guard = new GuardDuty(this);
    private final MobGrudges grudges = new MobGrudges(this);
    private long typesVersion = -1;
    private DroneStore store;
    private boolean running;
    private Runnable stopTick = () -> { };
    private Runnable stopUpkeep = () -> { };
    private Runnable stopAutosave = () -> { };
    private long actions;
    /** Items waiting for their write before they are handed over (see {@link HeldHandOvers}). */
    private final HeldHandOvers handOvers;
    private final LooseDrones loose;
    private final RotorHum rotors = new RotorHum();

    public DronesCore(Platform platform, TurretsCore turrets, GameClock clock, RandomGenerator random) {
        this.platform = platform;
        this.handOvers = new HeldHandOvers(platform);
        this.loose = new LooseDrones(this, handOvers);
        this.turrets = turrets;
        this.clock = clock;
        this.random = random;
        this.ticker = new DroneTicker(this);
        this.pilots = new DronePilots(this, turrets.filters());
        turrets.loadListeners.add(this::configLoaded);
        turrets.rules().droneKeepers = orders::keeper;
    }

    // ------------------------------------------------------------------ getters

    public RotorHum rotors() { return rotors; }

    public Platform platform() { return platform; }
    public TurretsCore turrets() { return turrets; }
    public GameClock clock() { return clock; }
    RandomGenerator random() { return random; }
    public RuntimeTable runtimes() { return runtimes; }
    public DroneSettings settings() { return settings; }
    public DroneTicker ticker() { return ticker; }
    public GuardDuty guard() { return guard; }
    public ShieldDuty shields() { return shields; }
    /** Drones that have no power. */
    public DroneOutages outages() { return outages; }
    /** Players who fly their drone by hand. */
    public DronePilots pilots() { return pilots; }
    public MobGrudges grudges() { return grudges; }
    /** The drones that are items or lie on the ground. */
    public LooseDrones loose() { return loose; }
    public DroneControl control() { return control; }
    /** The players who are here, arriving and leaving. */
    public DroneSessions sessions() { return sessions; }
    DroneLooks looks() { return looks; }
    /** Hits on drones that are out. */
    public DroneHits hits() { return hits; }
    /** Loading and unloading drones. */
    public DroneAmmo ammo() { return ammo; }
    /** Friends, targets and attack modes. */
    public DroneOrders orders() { return orders; }
    HeldHandOvers handOvers() { return handOvers; }
    List<tw.sunlittown.turrets.upgrade.Cost> controllerPrice() { return controllerPrice; }
    public DroneStore store() { return store; }
    public DroneProjectiles projectiles() { return projectiles; }
    public boolean running() { return running; }
    Lang lang() { return turrets.lang(); }

    /** The drone types in use (made again when the files change). */
    public Map<String, DroneType> types() {
        UnitCatalog c = turrets.catalog();
        if (c.version() != typesVersion) {
            rebuildTypes(new ArrayList<>());
        }
        return types;
    }

    public DroneType type(String id) {
        return id == null ? null : types().get(id.toLowerCase(java.util.Locale.ROOT));
    }

    /** A player's drone data here, or null if they aren't online here. */
    public PlayerDrones player(UUID id) {
        return sessions.get(id);
    }

    public Collection<PlayerDrones> players() {
        return sessions.all();
    }

    /** The numbers of a drone at its owner's group and with its upgrades. */
    public ResolvedStats stats(PlayerDrones owner, Drone d) {
        return turrets.catalog().stats(UnitKind.DRONE, d.typeId(), owner == null ? null : owner.group(), d::level);
    }

    /** The level one upgrade of a drone has, within what its owner's group allows. */
    int level(PlayerDrones s, Drone d, UpgradeTrack track) {
        DroneType type = type(d.typeId());
        return type == null ? d.level(track) : type.def().upgrades(s.group()).clamp(track, d.level(track));
    }

    /** How many upgrades a drone has had, and how many it can have. */
    public int[] upgrades(PlayerDrones s, Drone d) {
        DroneType type = type(d.typeId());
        int[] out = new int[2];
        if (type != null) {
            var up = type.def().upgrades(s.group());
            for (UpgradeTrack t : up.tracks()) {
                out[0] += level(s, d, t) - 1;
                out[1] += up.max(t) - 1;
            }
        }
        return out;
    }

    public double maxHealth(PlayerDrones owner, Drone d) {
        ResolvedStats s = stats(owner, d);
        return s == null ? 1 : Math.max(1, s.health(40));
    }

    public long capacity(PlayerDrones owner, Drone d) {
        ResolvedStats s = stats(owner, d);
        long fallback = turrets.ammo().config() == null ? 576 : turrets.ammo().config().defaultCapacity();
        return s == null ? fallback : Math.max(0, s.maxAmmo(fallback));
    }

    /**
     * Free rounds for a drone held here (the API's addAmmo): a kind it takes, up to its capacity; they never come out
     * as items. True if any were added.
     */
    public boolean addAmmo(UUID unitId, String kind, long rounds) {
        for (PlayerDrones s : players()) {
            for (Drone d : s.ready() ? s.drones() : List.<Drone>of()) {
                if (d.id().equals(unitId)) {
                    AmmoRules r = ammoRules(d);
                    long total = d.ammo().total();
                    long add = Math.min(rounds, capacity(s, d) - total);
                    if (!r.accepts(kind, turrets.ammo().catalog()) || add <= 0
                            || !tw.sunlittown.ironroost.ammo.AmmoLedger.setTotal(d.ammo(), total + add, r, turrets.ammo().catalog())) {
                        return false;
                    }
                    capture(s);
                    return true;
                }
            }
        }
        return false;
    }

    /** Puts away the drone a player has out, as in a world drones may not be in (the API's putAwayDrone). False if none is. */
    public boolean putAway(UUID owner) {
        PlayerDrones s = player(owner);
        if (s == null || !s.ready() || s.active() == null || s.active().dying()) {
            return false;
        }
        putAway(s, null);
        return true;
    }

    /** Gives a drone held here all its health back for free (the API's repair). False if it isn't hurt or is breaking down. */
    public boolean mend(UUID unitId) {
        for (PlayerDrones s : players()) {
            for (Drone d : s.ready() ? s.drones() : List.<Drone>of()) {
                if (d.id().equals(unitId)) {
                    if (d.damageTaken() <= 0.0001 || s.active() != null && s.active().drone() == d && s.active().dying()) {
                        return false;
                    }
                    d.setDamageTaken(0);
                    capture(s);
                    return true;
                }
            }
        }
        return false;
    }

    public AmmoRules ammoRules(Drone d) {
        return turrets.droneAmmo().getOrDefault(d.typeId(), AmmoRules.NONE);
    }

    /** {@link #ammoRules} for one action at these numbers: a level may use more rounds per action. */
    AmmoRules shotRules(Drone d, ResolvedStats stats) {
        AmmoRules rules = ammoRules(d);
        Double level = stats.values().extra().get("rounds-per-shot");
        if (level == null || level < 1 || Math.round(level) == rules.roundsPerShot()) {
            return rules;
        }
        return new AmmoRules(rules.required(), rules.order(), rules.acceptAll(), Math.round(level), rules.startingAmmo());
    }

    /** True if firing this drone uses up ammo now (ammo is on, its weapon needs it, its owner has no infinite ammo). */
    public boolean usesAmmo(Player owner, Drone d) {
        var config = turrets.ammo().config();
        if (config == null || !config.enabled() || !ammoRules(d).required() || d.ammo().hasBox()) {
            return false;
        }
        return !(config.infinitePermission() && owner != null && owner.hasPermission(PERM_INFINITE + d.typeId()));
    }

    /** What the hits of this drone type are multiplied by (config.yml {@code damage-scale.drones}, its file can change it). */
    DamageScale damageScale(String typeId) {
        return damageScales.getOrDefault(typeId, damageScale);
    }

    /**
     * True if this player's drone may not be out where they are (config.yml {@code no-use-regions.drones}); while they fly
     * it, their body counts.
     */
    private boolean noDronesAt(Player p) {
        Set<String> regions = turrets.rules().config().noUse().drones();
        return !regions.isEmpty() && !p.hasPermission(PERM_BYPASS_REGION)
                && turrets.protection().inRegion(regions, pilots.bodyOf(p));
    }

    /** Puts the drone of a player who is now in a no-use region away, as in a world drones may not be in. */
    boolean leaveNoUseRegion(Player p, PlayerDrones s) {
        if (!noDronesAt(p)) {
            return false;
        }
        putAway(s, "left-region");
        return true;
    }

    /** The drone goes away and stays away: it doesn't come back by itself on the next join. */
    private void putAway(PlayerDrones s, String messageKey) {
        retract(s, messageKey);
        s.setResumeRequested(false);
        capture(s);
    }

    // ------------------------------------------------------------------ files

    private void configLoaded(YamlConfiguration config, List<String> problems) {
        ConfigurationSection section = config.getConfigurationSection("drones");
        settings = DroneSettings.read(section, problems);
        damageScale = DamageScale.read(config, "damage-scale.drones", DamageScale.NONE, "config.yml", problems);
        rotors.load(config.getConfigurationSection("sounds"), problems);
        ConfigurationSection sale = section == null ? null : section.getConfigurationSection("controller.shop");
        controllerPrice = sale == null ? List.of() : tw.sunlittown.turrets.upgrade.Payments.read(sale, "cost",
                turrets.upgrades().costKinds(), problems, "config.yml drones.controller.shop.cost");
        rebuildTypes(problems);
    }

    private void rebuildTypes(List<String> problems) {
        UnitCatalog c = turrets.catalog();
        var targeting = turrets.settings() == null ? tw.sunlittown.ironroost.target.Targeting.DEFAULTS : turrets.settings().targeting();
        Map<String, DroneType> out = new LinkedHashMap<>();
        Map<String, DronePrices> price = new LinkedHashMap<>();
        Map<String, DamageScale> scales = new LinkedHashMap<>();
        for (UnitTypeDef def : c.types(UnitKind.DRONE)) {
            DroneType t = DroneType.read(def, targeting, problems);
            out.put(def.id(), t);
            price.put(def.id(), DronePrices.read(t, turrets.upgrades().costKinds(), settings.players().repair(), problems));
            scales.put(def.id(), DamageScale.read(def.settings(), "damage-scale", damageScale, def.file(), problems));
        }
        types = Map.copyOf(out);
        prices = Map.copyOf(price);
        damageScales = Map.copyOf(scales);
        typesVersion = c.version();
        declarePermissions(out.keySet());
        if (problems != null && !out.isEmpty()) {
            checkMoney(price.values(), problems);
        }
    }

    /**
     * Permissions made from names in the files are declared as nobody's by default: on a server a permission that no
     * plugin declared is true for every operator, which would give operators infinite ammo for every type but the one
     * plugin.yml names, and put them in the first permission group.
     */
    private void declarePermissions(java.util.Collection<String> typeIds) {
        for (String id : typeIds) {
            platform.declarePermission(PERM_INFINITE + id, "Your " + id + " drone needs no ammo");
        }
        if (settings != null) {
            for (String g : settings.players().permissionGroups()) {
                platform.declarePermission(PERM_GROUP + g, "Drone numbers of the group " + g + " (config.yml drones.permission-groups)");
            }
        }
    }

    /** What a type costs (buying, levels, actions, repair). */
    public DronePrices prices(DroneType type) {
        types(); // (rebuilt with the types)
        return type == null ? DronePrices.NONE : prices.getOrDefault(type.id(), DronePrices.NONE);
    }

    /** Warns at start and reload when a drone price uses money but money can't be paid on this server. */
    private void checkMoney(java.util.Collection<DronePrices> all, List<String> problems) {
        boolean money = settings.controller().sold()
                && controllerPrice.stream().anyMatch(tw.sunlittown.turrets.upgrade.MoneyCost.class::isInstance);
        for (DronePrices p : all) {
            money |= p.shop().stream().anyMatch(tw.sunlittown.turrets.upgrade.MoneyCost.class::isInstance)
                    || p.levels().values().stream().flatMap(m -> m.values().stream()).flatMap(List::stream).flatMap(l -> l.cost().stream())
                    .anyMatch(tw.sunlittown.turrets.upgrade.MoneyCost.class::isInstance)
                    || p.actions().values().stream().flatMap(List::stream).anyMatch(tw.sunlittown.turrets.upgrade.MoneyCost.class::isInstance)
                    || p.repair().enabled() && p.repair().moneyPerHealth() > 0;
        }
        if (!money) {
            return;
        }
        String problem = turrets.purse().problem();
        if (problem != null) {
            problems.add(problem + ": drone prices in money (buying, upgrading, repairing) can't be paid for now; admins can"
                    + " still unlock drones with /ars drone unlock");
        }
    }

    // ------------------------------------------------------------------ life cycle

    /** Starts after the turret part (it needs the storage). */
    public void start() {
        if (running) {
            return;
        }
        running = true; // from here stop() has something to undo, also when the rest of this fails
        StorageService storage = turrets.storage();
        store = new DroneStore(storage, platform::sync, platform.logger());
        store.onRefused(sessions::reread);
        int stray = platform.droneBodies().removeStray((unit, gen) -> false);
        if (stray > 0) {
            platform.logger().info("Removed " + stray + " drone bodies left from before.");
        }
        menus.register();
        loose.start();
        stopTick = platform.repeat(() -> {
            ticker.run();
            loose.tick();
            grudges.tick();
        }, 1);
        stopUpkeep = platform.repeat(() -> {
            handOvers.tick();
            loose.upkeep();
            upkeep.tick();
        }, 20);
        int autosave = turrets.settings() == null ? 5 : Math.max(1, turrets.settings().autosaveSeconds());
        stopAutosave = platform.repeat(this::saveAll, autosave * 20L);
    }

    /** Puts every drone away and saves (before the turret part closes the storage). */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        stopTick.run();
        stopUpkeep.run();
        stopAutosave.run();
        stopTick = stopUpkeep = stopAutosave = () -> { };
        pilots.stopAll(); // before their drones go
        for (PlayerDrones s : new ArrayList<>(sessions.all())) {
            if (s.ready()) {
                boolean out = s.active() != null;
                retract(s, null);
                s.setResumeRequested(out);
                capture(s);
            } else if (s.active() != null) {
                retract(s, null);
            }
        }
        sessions.clear();
        activeByUnit.clear();
        projectiles.clear();
        shields.clear();
        loose.stop();
        grudges.clear();
        store = null;
    }

    /** After the last writes at shutdown: hands over items still waiting for their write. */
    public void finishHandOvers() {
        handOvers.finish(platform.logger());
    }

    /** Every few seconds: everything that changed goes to the queue. */
    public void saveAll() {
        for (PlayerDrones s : sessions.all()) {
            capture(s);
        }
    }

    /** Queues a player's changed drones and profile, if this server may write their data. */
    void capture(PlayerDrones s) {
        if (store == null || !s.ready() || !leases().ready(s.player())) {
            return;
        }
        boolean any = false;
        for (Drone d : s.drones()) {
            any |= store.capture(d);
        }
        any |= store.capture(s.profile());
        if (any) {
            turrets.storage().requestDrain();
        }
    }

    PlayerLeases leases() {
        return turrets.storage().leases();
    }

    // ------------------------------------------------------------------ summoning and putting away

    /** Sends a player the text of an answer. */
    public void tell(Player p, Answer a) {
        if ("none".equals(a.key())) {
            turrets.menus().sounds().own();
            return; // whoever answered has told them, or will
        }
        turrets.menus().sounds().answered(a.ok());
        lang().send(p, "drone." + a.key(), a.placeholders());
    }

    /** Summons the player's drone of a type (switching from the one that is out, if any), which everybody near hears. */
    public Answer summon(Player p, String typeId) {
        Answer a = bringOut(p, typeId, true);
        if (a.ok()) {
            startCooldown(p.getUniqueId());
        }
        ActiveDrone out = a.ok() ? activeOf(p) : null;
        if (out != null) {
            turrets.menus().sounds().drone(out.body().location(), true);
        }
        return a;
    }

    /** {@link #summon} without a sound or a cooldown: the drone comes along with a player who arrives. */
    Answer bringOut(Player p, String typeId) {
        return bringOut(p, typeId, false);
    }

    /** {@code asked}: the player asked for it, so the cooldown counts. */
    private Answer bringOut(Player p, String typeId, boolean asked) {
        if (!running) {
            return Answer.no("disabled");
        }
        if (!settings.enabled()) {
            return Answer.no("disabled");
        }
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        DroneType type = type(typeId);
        if (type == null) {
            return Answer.no("unknown-type", "type", String.valueOf(typeId));
        }
        if (!p.hasPermission(PERM_USE) || !(p.hasPermission(PERM_TYPE + type.id()) || p.hasPermission(PERM_TYPE_ALL))
                || p.isPermissionSet(PERM_TYPE + type.id()) && !p.hasPermission(PERM_TYPE + type.id())) {
            return Answer.no("no-permission", "type", type.id());
        }
        Drone d = s.drone(type.id());
        if (d == null || !d.unlocked()) {
            return Answer.no("locked", "type", type.id());
        }
        Location at = p.getLocation();
        String world = at.getWorld() == null ? null : at.getWorld().getName();
        if (!settings.allows(world)) {
            return Answer.no("world-not-allowed", "world", String.valueOf(world));
        }
        if (noDronesAt(p)) {
            return Answer.no("region-not-allowed");
        }
        if (d.health(maxHealth(s, d)) <= 0) {
            return Answer.no("broken", "type", type.id());
        }
        if (turrets.storage() != null && turrets.storage().backedUp()) {
            return Answer.no("storage-busy");
        }
        ActiveDrone old = s.active();
        if (old != null && old.drone() == d) {
            return Answer.no("already-out", "type", type.id());
        }
        Answer noPower = outages.refusal(old);
        if (noPower != null) {
            return noPower;
        }
        int maxOut = settings.players().maxOut();
        if (maxOut > 0 && old == null && activeByUnit.size() >= maxOut && !p.hasPermission(PERM_BYPASS_LIMIT)) {
            return Answer.no("server-full", "max", maxOut);
        }
        long wait = asked && !p.hasPermission(PERM_BYPASS_COOLDOWN) ? cooldownSeconds(p.getUniqueId()) : 0;
        if (wait > 0) {
            return Answer.no("summon-cooldown", "seconds", wait);
        }
        if (platform.callEvent(new tw.sunlittown.ironroost.api.event.DroneSummonEvent(p, view(s, d),
                asked ? tw.sunlittown.ironroost.api.event.DroneSummonEvent.Reason.ASKED
                        : tw.sunlittown.ironroost.api.event.DroneSummonEvent.Reason.RETURNED)).isCancelled()) {
            return Answer.no(asked ? "summon-stopped" : "none", "type", typeName(type)); // told only if they asked
        }
        // a new generation for the new body; the old drone stays out until the new one is really there
        forgetRuntime(d.id());
        UnitRuntime rt = newRuntime(d.id());
        Location spawnAt = Flight.spawnPoint(at, type.stationary(), type.flight(), platform.droneBodies()::room);
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), spawnAt,
                looks.look(type, p, s, d));
        if (body == null) {
            forgetRuntime(d.id());
            return Answer.no("cant-spawn");
        }
        if (old != null) {
            retract(s, null);
        }
        ActiveDrone a = new ActiveDrone(d, rt.generation(), body);
        s.setActive(a);
        s.setResumeRequested(true); // saved with the profile: after a crash it comes out where they go next
        activeByUnit.put(d.id(), s);
        capture(s);
        return Answer.ok("summoned", "type", typeName(type));
    }

    /** The name of a drone type: its own {@code display-name} if set, else {@code drone-types.<id>.name}, else its id. */
    public Component typeName(DroneType type) {
        String custom = type.def().settings().getString("display-name");
        if (custom != null && !custom.isBlank()) {
            return Lang.parse(custom);
        }
        String key = "drone-types." + type.id() + ".name";
        return lang().has(key) ? lang().get(key) : Component.text(type.id());
    }

    Component typeName(String id) {
        DroneType type = type(id);
        return type == null ? Component.text(id) : typeName(type);
    }

    /** Full description of a drone type at {@code group} and {@code level} (for the shop and menus). */
    public List<Component> droneDescription(DroneType type, String group, int level) {
        Lang l = lang();
        ResolvedStats st = turrets.catalog().stats(UnitKind.DRONE, type.id(), group, level);
        AmmoRules rules = turrets.droneAmmo().getOrDefault(type.id(), AmmoRules.NONE);
        return tw.sunlittown.ironroost.text.UnitDescriptions.drone(type, st, rules, turrets.ammo().catalog(), l,
                id -> {
                    var k = turrets.ammo().catalog().get(id);
                    return k == null ? Component.text(id) : turrets.ammo().name(k, l);
                });
    }

    /**
     * Puts the player's drone away (body gone, timers and lock forgotten, so nothing it fired lands any more).
     * {@code messageKey} null tells them nothing.
     */
    public void retract(PlayerDrones s, String messageKey) {
        ActiveDrone a = s.active();
        if (a == null) {
            return;
        }
        a.body().remove();
        forgetRuntime(a.drone().id());
        projectiles.forget(a.drone().id());
        activeByUnit.remove(a.drone().id());
        s.setActive(null);
        if (messageKey != null) {
            Player p = platform.player(s.player());
            if (p != null) {
                lang().send(p, "drone." + messageKey);
            }
        }
    }

    /** A new runtime (a new generation) for a drone's body; what is left of its weapon's cooldown carries over. */
    private UnitRuntime newRuntime(UUID drone) {
        UnitRuntime rt = runtimes.get(drone, clock.now());
        rt.setNextAction(Math.max(rt.nextAction(), actionReady.getOrDefault(drone, Long.MIN_VALUE)));
        return rt;
    }

    private void forgetRuntime(UUID drone) {
        UnitRuntime rt = runtimes.find(drone);
        if (rt != null) {
            rest(actionReady, drone, rt.nextAction());
        }
        runtimes.forget(drone);
    }

    private void rest(Map<UUID, Long> ready, UUID drone, long until) {
        long now = clock.now();
        ready.values().removeIf(t -> t <= now);
        if (until > now) {
            ready.put(drone, until);
        }
    }

    /** The player asked to put their drone away. */
    public Answer deactivate(Player p) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        if (s.active() == null) {
            return Answer.no("none-out");
        }
        Answer noPower = outages.refusal(s.active());
        if (noPower != null) {
            return noPower;
        }
        Location at = s.active().body().location();
        retract(s, null);
        s.setResumeRequested(false);
        capture(s);
        startCooldown(p.getUniqueId());
        turrets.menus().sounds().drone(at, false);
        return Answer.ok("deactivated");
    }

    /** The player summoned or put away a drone just now; waits that are over are forgotten. */
    private void startCooldown(UUID player) {
        long now = platform.nowMillis(), length = settings.players().summonCooldownSeconds() * 1000L;
        cooldownFrom.values().removeIf(from -> now - from >= length);
        if (length > 0) {
            cooldownFrom.put(player, now);
        }
    }

    /** Whole seconds (rounded up) until the player may bring a drone out again; 0 if they may now. */
    private long cooldownSeconds(UUID player) {
        Long from = cooldownFrom.get(player);
        if (from == null) {
            return 0;
        }
        long left = from + settings.players().summonCooldownSeconds() * 1000L - platform.nowMillis();
        if (left <= 0) {
            cooldownFrom.remove(player);
            return 0;
        }
        return (left + 999) / 1000;
    }

    /** Parks the drone where it is, or makes a parked drone follow again. */
    public Answer park(Player p) {
        ActiveDrone a = activeOf(p);
        if (a == null) {
            return Answer.no("none-out");
        }
        Answer noPower = outages.refusal(a);
        if (noPower != null) {
            return noPower;
        }
        if (a.mode() == ActiveDrone.Mode.PARK) {
            release(a);
            return Answer.ok("unparked");
        }
        Answer unpaid = trade.charge(p, type(a.drone().typeId()), "park");
        if (unpaid != null) {
            return unpaid;
        }
        release(a);
        a.park(null);
        return Answer.ok("parked");
    }

    /** Ends whatever its owner sent the drone out for: it flies back and keeps them company again. */
    void release(ActiveDrone a) {
        if (a.chosen() != null) {
            runtimes.get(a.drone().id(), clock.now()).lock().clear();
        }
        shields.released(a);
        a.setMode(a.mode() == ActiveDrone.Mode.FOLLOW ? ActiveDrone.Mode.FOLLOW : ActiveDrone.Mode.RETURN);
    }

    /**
     * Brings a parked or stationary drone back to its owner: a new body beside them, still
     * parked or stationary there.
     */
    public Answer move(Player p) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        ActiveDrone a = s == null ? null : s.active();
        if (a == null) {
            return Answer.no("none-out");
        }
        Answer noPower = outages.refusal(a);
        if (noPower != null) {
            return noPower;
        }
        DroneType type = type(a.drone().typeId());
        boolean parked = a.mode() == ActiveDrone.Mode.PARK;
        if (type == null || !parked && !type.stationary()) {
            return Answer.no("move.not-parked");
        }
        String world = p.getLocation().getWorld() == null ? null : p.getLocation().getWorld().getName();
        if (!settings.allows(world)) {
            return Answer.no("world-not-allowed", "world", String.valueOf(world));
        }
        if (noDronesAt(p)) {
            return Answer.no("region-not-allowed");
        }
        if (!relocate(s, a, p)) {
            return Answer.no("cant-spawn");
        }
        if (parked && s.active() != null) {
            s.active().park(null);
        }
        return Answer.ok("move.moved");
    }

    /**
     * The swap-hands key (config.yml {@code drones.hotkey}): puts the drone that is out away, or brings out the one used
     * last (or the only one unlocked). Returns null when the key should do its usual thing (nothing to do here).
     */
    public Answer hotkey(Player p) {
        if (!settings.players().hotkey() || !p.hasPermission(PERM_USE)) {
            return null;
        }
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return null;
        }
        if (s.active() != null) {
            Answer noPower = outages.refusal(s.active());
            if (noPower != null) {
                return noPower;
            }
            Answer unpaid = trade.charge(p, type(s.active().drone().typeId()), "swap");
            if (unpaid != null) {
                return unpaid;
            }
            return deactivate(p);
        }
        String typeId = s.lastType();
        Drone last = s.drone(typeId);
        if (last == null || !last.unlocked()) {
            List<Drone> open = s.drones().stream().filter(Drone::unlocked).toList();
            if (open.size() != 1) {
                return open.isEmpty() ? null : Answer.no("hotkey.choose");
            }
            typeId = open.getFirst().typeId();
        }
        return summon(p, typeId);
    }

    /** The player's drone that is out, or null. */
    public ActiveDrone activeOf(Player p) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        return s == null ? null : s.active();
    }

    /** The drone with this unit id if it is out, or null. */
    public ActiveDrone active(UUID unitId) {
        PlayerDrones s = activeByUnit.get(unitId);
        return s == null ? null : s.active();
    }

    /** The players who have a drone out. */
    Collection<PlayerDrones> withDroneOut() {
        return activeByUnit.values();
    }

    PlayerDrones ownerOfActive(UUID unitId) {
        return activeByUnit.get(unitId);
    }

    /** True if this unit id and generation is a drone that is out now (for leftover bodies). */
    public boolean alive(UUID unitId, long generation) {
        if (loose.lies(unitId, generation)) {
            return true;
        }
        ActiveDrone a = active(unitId);
        return a != null && a.generation() == generation;
    }

    // ------------------------------------------------------------------ the owner moving

    /**
     * The owner teleported or changed world (and it went through): the drone comes along as a new body by them, or
     * goes away in a world or region drones may not be in. The old body and everything tied to it ends.
     */
    public void ownerMoved(Player p) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || s.active() == null) {
            return;
        }
        ActiveDrone a = s.active();
        Location to = p.getLocation();
        String world = to.getWorld() == null ? null : to.getWorld().getName();
        if (!settings.allows(world)) {
            putAway(s, "left-world");
            return;
        }
        if (leaveNoUseRegion(p, s)) {
            return;
        }
        Location head = a.body().location();
        if (a.body().valid() && Worlds.same(head, to) && head.distanceSquared(to) < 16 * 16) {
            return; // a short hop: it just flies after them
        }
        relocate(s, a, p);
    }

    /** Makes a new body (new generation) beside the owner; the drone is put away if that can't be done. */
    boolean relocate(PlayerDrones s, ActiveDrone a, Player p) {
        return relocate(s, a, p, null);
    }

    /** {@code stay}: where the new body goes instead of beside the owner (null: beside them). */
    private boolean relocate(PlayerDrones s, ActiveDrone a, Player p, Location stay) {
        DroneType type = type(a.drone().typeId());
        Drone d = a.drone();
        a.body().remove();
        forgetRuntime(d.id());
        projectiles.forget(d.id());
        activeByUnit.remove(d.id());
        s.setActive(null);
        if (type == null) {
            return false;
        }
        UnitRuntime rt = newRuntime(d.id());
        Location at = stay != null ? stay : Flight.spawnPoint(p.getLocation(), type.stationary(), type.flight(), platform.droneBodies()::room);
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), at, looks.look(type, p, s, d));
        if (body == null) {
            forgetRuntime(d.id());
            lang().send(p, "drone.cant-spawn");
            return false;
        }
        ActiveDrone fresh = new ActiveDrone(d, rt.generation(), body);
        fresh.setHealthWarned(a.healthWarned());
        fresh.setAmmoWarned(a.ammoWarned());
        outages.carryOver(a, fresh);
        s.setActive(fresh);
        activeByUnit.put(d.id(), s);
        return true;
    }

    /** The owner died: the drone goes away. */
    public void ownerDied(Player p) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s != null && s.active() != null) {
            retract(s, "owner-died");
            s.setResumeRequested(false);
            capture(s);
        }
    }

    // ------------------------------------------------------------------ hits and destruction

    static String fmt(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    // ------------------------------------------------------------------ weapons

    /** The drone side of the weapon a drone carries at these numbers, or null (no such behavior for drones). */
    public DroneWeapon weapon(ResolvedStats stats) {
        return stats == null ? null : turrets.weapons().behavior(stats.behavior(), DroneWeapon.class);
    }

    // ------------------------------------------------------------------ ammo

    /** The drone a command means: the named type, else the one out, else the last one used. */
    public Drone chosen(PlayerDrones s, String typeId) {
        if (typeId != null) {
            return s.drone(typeId);
        }
        if (s.active() != null) {
            return s.active().drone();
        }
        Drone last = s.drone(s.lastType());
        if (last != null) {
            return last;
        }
        return s.drones().size() == 1 ? s.drones().iterator().next() : null;
    }

    static BlockPos pos(Location l) {
        return new BlockPos(l.getWorld() == null ? "world" : l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    // ------------------------------------------------------------------ the resource pack

    /** What the player said about the resource pack (kept in the same profile), or null while it isn't read yet. */
    public PackChoice packChoice(UUID player) {
        PlayerDrones s = sessions.get(player);
        return s == null || !s.ready() ? null : s.packChoice();
    }

    /** Saves what the player said about the resource pack. False while their data isn't here. */
    public boolean setPackChoice(UUID player, PackChoice choice) {
        PlayerDrones s = sessions.get(player);
        if (s == null || !s.ready() || !leases().ready(player)) {
            return false;
        }
        s.setPackChoice(choice);
        capture(s);
        return true;
    }

    // ------------------------------------------------------------------ admin

    /** Unlocks a drone type for an online player whose data is here (a new drone at level 1 the first time). */
    public Answer unlock(Player target, String typeId) {
        DroneType type = type(typeId);
        if (type == null) {
            return Answer.no("unknown-type", "type", String.valueOf(typeId));
        }
        PlayerDrones s = sessions.get(target.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("target-syncing", "player", target.getName());
        }
        Drone d = s.drone(type.id());
        if (d != null && d.unlocked()) {
            return Answer.no("already-unlocked", "player", target.getName(), "type", typeName(type));
        }
        grant(s, target.getUniqueId(), target.getName(), type);
        return Answer.ok("unlocked", "player", target.getName(), "type", typeName(type));
    }

    /** Locks a player's drone type again (it goes away if it is out). */
    public Answer lock(Player target, String typeId) {
        PlayerDrones s = sessions.get(target.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("target-syncing", "player", target.getName());
        }
        Drone d = s.drone(typeId);
        if (d == null || !d.unlocked()) {
            return Answer.no("not-unlocked", "player", target.getName(), "type", String.valueOf(typeId));
        }
        if (s.active() != null && s.active().drone() == d) {
            retract(s, null);
            s.setResumeRequested(false);
        }
        d.setUnlocked(false);
        capture(s);
        return Answer.ok("locked-now", "player", target.getName(), "type", d.typeId());
    }

    /**
     * Unlocks a type for a player whose data is here: a new drone at level 1, or the one they have that was locked.
     */
    void grant(PlayerDrones s, UUID owner, String ownerName, DroneType type) {
        Drone d = s.drone(type.id());
        if (d == null) {
            d = fresh(owner, ownerName, type.id());
            s.put(d);
        } else {
            d.setUnlocked(true);
        }
        capture(s);
    }

    /** A new drone at level 1, sparing peaceful players as the server sets new drones. */
    Drone fresh(UUID owner, String ownerName, String typeId) {
        Drone d = Drone.fresh(owner, ownerName, typeId);
        if (settings.players().peacekeepingDefault()) {
            d.setFirstAttackersOnly(true);
        }
        return d;
    }

    /** A drone that was loose is stored in this player's bay now: it is in there from here on, if they are still here. */
    void arrived(UUID owner, UnitRecord r) {
        PlayerDrones s = sessions.get(owner);
        if (s == null || !s.ready() || store == null) {
            return; // read with the rest of their drones
        }
        Drone old = s.drone(r.typeId());
        if (old != null && old.id().equals(r.unitId())) {
            return;
        }
        if (old != null) {
            store.forgetDrone(old.id());
        }
        store.loaded(r);
        Drone d = DroneRecords.fromRecord(r);
        s.put(d);
        setLevels(s, d, d::level); // no higher than this player's group goes
    }

    /** Takes a drone out of the player's bay as an item. */
    public Answer takeOut(Player p, String typeId) {
        return loose.takeOut(p, typeId);
    }

    // ------------------------------------------------------------------ buying, upgrading, repairing

    /** {@link #buy(Player, String, String)} outside a store. */
    public Answer buy(Player p, String typeId) {
        return buy(p, typeId, null);
    }

    /** Buys (unlocks) a drone type for the player at its {@code shop:} price, in {@code store} or outside one (null). */
    public Answer buy(Player p, String typeId, String store) {
        return trade.buy(p, typeId, store);
    }

    /** Raises the chosen drone, which must have only one thing to upgrade, one level at that level's price. */
    public Answer upgrade(Player p, String typeId) {
        return trade.upgrade(p, typeId, null);
    }

    /** Raises one upgrade of the chosen drone one level at that level's price. */
    public Answer upgrade(Player p, String typeId, UpgradeTrack track) {
        return trade.upgrade(p, typeId, track);
    }

    /** Pays to give the chosen drone its health back (config.yml drones.repair). */
    public Answer repair(Player p, String typeId) {
        return trade.repair(p, typeId);
    }

    DroneTrade trade() {
        return trade;
    }

    DroneAdmin admin() {
        return admin;
    }

    // the admin commands' changes for the API, for players online or not; true if made, told on the main thread

    public CompletableFuture<Boolean> adminUnlock(UUID player, String type) {
        return adminEdit(player, DroneAdmin.Edit.Kind.UNLOCK, type, null);
    }

    public CompletableFuture<Boolean> adminLock(UUID player, String type) {
        return adminEdit(player, DroneAdmin.Edit.Kind.LOCK, type, null);
    }

    /** A level below 1 is refused; one above the type's highest is set to that. */
    public CompletableFuture<Boolean> adminSetLevel(UUID player, String type, int level) {
        return level < 1 ? CompletableFuture.completedFuture(false)
                : adminEdit(player, DroneAdmin.Edit.Kind.SET_LEVEL, type, Integer.toString(level));
    }

    private CompletableFuture<Boolean> adminEdit(UUID player, DroneAdmin.Edit.Kind kind, String type, String value) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        if (!running || player == null || type(type) == null) {
            done.complete(false);
        } else {
            admin.apply(player, new DroneAdmin.Edit(kind, type(type).id(), value), a -> done.complete(a.ok()));
        }
        return done;
    }

    /** The drone menus (the list of a player's drones, one drone's page, the shop). */
    public DroneMenus menus() {
        return menus;
    }

    /** A drone's level changed: it is saved, and a drone that is out gets the new level's looks. */
    void levelChanged(PlayerDrones s, Drone d) {
        capture(s);
        ActiveDrone a = s.active();
        Player p = platform.player(s.player());
        if (a != null && a.drone() == d && p != null && !a.dying()) {
            // a drone that is away or stationary gets its new body where it is, and goes on with what it was sent for:
            // an upgrade is not the owner fetching it
            DroneType type = type(d.typeId());
            boolean away = a.mode() != ActiveDrone.Mode.FOLLOW;
            boolean returning = a.mode() == ActiveDrone.Mode.RETURN;
            LivingEntity chosen = a.chosen();
            Location post = a.post();
            Location stay = a.body().valid() && (away || type != null && type.stationary()) ? a.body().location() : null;
            if (relocate(s, a, p, stay) && away) {
                if (returning) {
                    s.active().setMode(ActiveDrone.Mode.RETURN);
                } else if (chosen != null) {
                    s.active().pursue(chosen);
                    runtimes.get(d.id(), clock.now()).lock().setManual(chosen, clock.now());
                } else {
                    s.active().park(post);
                }
            }
        }
    }

    /** Sets a player's drone to a level by command (kept within its levels). Returns the level set. */
    public int setLevel(PlayerDrones s, Drone d, int level) {
        DroneType type = type(d.typeId());
        int max = type == null ? Math.max(1, level) : type.def().maxLevel(s.group());
        int to = Math.max(1, Math.min(level, max));
        setLevels(s, d, t -> to);
        return to;
    }

    /** Sets one upgrade of a player's drone (kept within its levels). Returns the level set. */
    public int setLevel(PlayerDrones s, Drone d, UpgradeTrack track, int level) {
        setLevels(s, d, t -> t == track ? level : d.level(t));
        return level(s, d, track);
    }

    void setLevels(PlayerDrones s, Drone d, ToIntFunction<UpgradeTrack> levels) {
        DroneType type = type(d.typeId());
        if (type != null) {
            apply(d, type.def().upgrades(s.group()), levels);
        }
        levelChanged(s, d);
    }

    /** Writes each upgrade's level, no higher than it goes, and the level all of them have reached. */
    static void apply(Drone d, Upgrades up, ToIntFunction<UpgradeTrack> levels) {
        Map<UpgradeTrack, Integer> each = new java.util.EnumMap<>(UpgradeTrack.class);
        for (UpgradeTrack t : up.tracks()) {
            each.put(t, up.clamp(t, levels.applyAsInt(t)));
        }
        d.setLevels(up.reached(each::get), each);
    }

    // ------------------------------------------------------------------ groups

    /** The group from the player's permissions (the first of drones.permission-groups they hold), or null. */
    String permissionGroup(Player p) {
        for (String g : settings.players().permissionGroups()) {
            if (p.hasPermission(PERM_GROUP + g)) {
                return g;
            }
        }
        return null;
    }

    void refreshGroup(PlayerDrones s) {
        Player p = platform.player(s.player());
        if (p != null) {
            s.setPermissionGroup(permissionGroup(p));
        }
    }

    /** Sets the group a player keeps when no permission group applies (an admin's /ars drone group). */
    public void setSavedGroup(PlayerDrones s, String group) {
        s.setSavedGroup(group);
        refreshGroup(s);
        capture(s);
    }

    // ------------------------------------------------------------------ shots, hits and kills

    /** A drone fired (its rounds are paid for): tells other plugins. */
    void fired(PlayerDrones s, ActiveDrone a, List<LivingEntity> targets) {
        platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitFireEvent(view(s, a.drone()), targets));
    }

    /**
     * A drone's damage really reached a target (decided once, at the hit itself): other plugins hear of it, and a hit
     * that killed is the drone's kill (the owner's message above the hotbar, the type's on-kill commands, the event).
     */
    void hit(PlayerDrones s, ActiveDrone a, LivingEntity target, tw.sunlittown.ironroost.combat.DamageResult r) {
        tw.sunlittown.ironroost.api.UnitView v = view(s, a.drone());
        platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitHitEvent(v, target, r.finalDamage()));
        if (r.outcome() != tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
            grudges.provoked(a, target);
            return;
        }
        DroneType type = type(a.drone().typeId());
        Player owner = platform.player(s.player());
        if (owner != null && settings.players().killMessage()) {
            owner.sendActionBar(lang().message("drone.killed", "type", type == null ? Component.text(a.drone().typeId()) : typeName(type),
                    "target", target instanceof Player tp ? tp.getName() : target.getName() == null ? "?" : target.getName()));
        }
        if (type != null) {
            for (String cmd : type.def().settings().getStringList("commands.on-kill")) {
                turrets.hitEffects().runDroneCommand(cmd, a.drone(), s.name(), target, r.finalDamage());
            }
        }
        platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitKillEvent(v, target));
    }

    // ------------------------------------------------------------------ for the API and menus

    /** A read-only picture of one of a player's drones. */
    public tw.sunlittown.ironroost.api.UnitView view(PlayerDrones s, Drone d) {
        double max = maxHealth(s, d);
        boolean out = s.active() != null && s.active().drone() == d;
        String server = turrets.storage() == null ? "standalone" : turrets.storage().status().serverId();
        return new tw.sunlittown.ironroost.api.UnitView(d.id(), d.owner(), tw.sunlittown.ironroost.api.UnitView.Kind.DRONE,
                d.typeId(), d.level(), d.health(max), max, d.ammo().total(), capacity(s, d), out, server);
    }

    /** A player right-clicks a drone body: their own opens its menu, or is put away if they sneak. True if it was theirs. */
    public boolean bodyClicked(DroneBodies.Tag tag, Player p) {
        PlayerDrones s = activeByUnit.get(tag.unitId());
        ActiveDrone a = s == null ? null : s.active();
        if (loose.lies(tag.unitId(), tag.generation())) {
            loose.pickUp(p, tag.unitId());
            return true;
        }
        if (a == null || a.generation() != tag.generation() || !s.player().equals(p.getUniqueId())) {
            return false;
        }
        if (outages.clicked(s, a, p)) {
            return true;
        }
        if (p.isSneaking()) {
            tell(p, deactivate(p));
        } else {
            menus.openDrone(p, a.drone().typeId());
        }
        return true;
    }

    /** A click with a controller on the player's own drone starts one that has no power, as any click does. True if it had none. */
    boolean wakes(DroneBodies.Tag tag, Player p) {
        PlayerDrones s = activeByUnit.get(tag.unitId());
        ActiveDrone a = s == null ? null : s.active();
        return a != null && a.generation() == tag.generation() && s.player().equals(p.getUniqueId()) && outages.clicked(s, a, p);
    }

    /** Removes drone bodies left in loaded worlds that belong to no drone out now. Returns how many. */
    public int prune() {
        return platform.droneBodies().removeStray(this::alive);
    }

    /** Used by tests and /ars status. */
    public int activeCount() {
        return activeByUnit.size();
    }

    long nextAction() {
        return ++actions;
    }
}
