package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.store.PlayerLeases;
import tw.sunlittown.turrets.ammo.HeldHandOvers;
import tw.sunlittown.ironroost.store.PackChoice;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.ironroost.weapon.Upgrades;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Visuals;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.random.RandomGenerator;

/**
 * The drone part of the plugin (M07: the machine-gun drone end to end): players' drone data, summoning, following,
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
    public static final String PERM_TARGET_PLAYERS = "ironroost.arsenal.drone.target.players";
    public static final String PERM_GROUP = "ironroost.arsenal.drone.group.";
    public static final String PERM_BYPASS_LIMIT = "ironroost.arsenal.drone.bypass.limit";

    /** Bundled drone types that carry {@code ironroost:drone/<id>} custom model data on {@code PLAYER_HEAD} helmets. */
    static final Set<String> BUNDLED_DRONE_MODELS = Set.of(
            "faf_missile", "healing", "laser", "machine_gun", "mortar", "rivet", "shield_generator");

    static final double LOW_HEALTH_SMOKE_RATIO = 0.25;
    static final String LOW_HEALTH_SMOKE_PARTICLE = "SMOKE";
    static final int LOW_HEALTH_SMOKE_COUNT = 2;
    static final double LOW_HEALTH_SMOKE_SPREAD = 0.15;
    static final String DESTROY_SPARK_PARTICLE = "ELECTRIC_SPARK";
    static final int DESTROY_SPARK_COUNT = 6;
    static final double DESTROY_SPARK_SPREAD = 0.35;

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
    private final Map<UUID, PlayerDrones> sessions = new LinkedHashMap<>();
    /** Active drones by unit id (to find the drone a hit or an event is about). */
    private final Map<UUID, PlayerDrones> activeByUnit = new HashMap<>();
    private final DroneTicker ticker;
    /** Shells and missiles in the air. */
    private final DroneProjectiles projectiles = new DroneProjectiles();
    /** What the shield drones do, and who has a shield. */
    private final ShieldDuty shields = new ShieldDuty(this);
    private volatile DroneSettings settings = DroneSettings.DEFAULTS;
    private volatile Map<String, DroneType> types = Map.of();
    private volatile Map<String, DronePrices> prices = Map.of();
    private final DroneTrade trade = new DroneTrade(this);
    private final DroneControl control = new DroneControl(this);
    private List<tw.sunlittown.turrets.upgrade.Cost> controllerPrice = List.of();
    private final DroneAdmin admin = new DroneAdmin(this);
    private final DroneMenus menus = new DroneMenus(this);
    private final GuardDuty guard = new GuardDuty(this);
    private final MobGrudges grudges = new MobGrudges(this);
    private long typesVersion = -1;
    private DroneStore store;
    private long tokens;
    private boolean running;
    private Runnable stopTick = () -> { };
    private Runnable stopUpkeep = () -> { };
    private Runnable stopAutosave = () -> { };
    private long actions;
    /** Items waiting for their write before they are handed over (see {@link HeldHandOvers}). */
    private final HeldHandOvers handOvers;
    private final LooseDrones loose;

    public DronesCore(Platform platform, TurretsCore turrets, GameClock clock, RandomGenerator random) {
        this.platform = platform;
        this.handOvers = new HeldHandOvers(platform);
        this.loose = new LooseDrones(this, handOvers);
        this.turrets = turrets;
        this.clock = clock;
        this.random = random;
        this.ticker = new DroneTicker(this);
        turrets.loadListeners.add(this::configLoaded);
        turrets.rules().droneKeepers = this::keeper;
    }

    // ------------------------------------------------------------------ getters

    public Platform platform() { return platform; }
    public TurretsCore turrets() { return turrets; }
    public GameClock clock() { return clock; }
    RandomGenerator random() { return random; }
    public RuntimeTable runtimes() { return runtimes; }
    public DroneSettings settings() { return settings; }
    public DroneTicker ticker() { return ticker; }
    public GuardDuty guard() { return guard; }
    public ShieldDuty shields() { return shields; }
    public MobGrudges grudges() { return grudges; }
    /** The drones that are items or lie on the ground. */
    public LooseDrones loose() { return loose; }
    public DroneControl control() { return control; }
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
        return sessions.values();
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

    // ------------------------------------------------------------------ files

    private void configLoaded(YamlConfiguration config, List<String> problems) {
        ConfigurationSection section = config.getConfigurationSection("drones");
        settings = DroneSettings.read(section, problems);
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
        for (UnitTypeDef def : c.types(UnitKind.DRONE)) {
            DroneType t = DroneType.read(def, targeting, problems);
            out.put(def.id(), t);
            price.put(def.id(), DronePrices.read(t, turrets.upgrades().costKinds(), settings.players().repair(), problems));
        }
        types = Map.copyOf(out);
        prices = Map.copyOf(price);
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
        if (!turrets.money().enabled()) {
            problems.add("config.yml money.enabled is false: drone prices in money (buying, upgrading, repairing) can't be paid");
        } else if (!platform.wallet().active()) {
            problems.add("No economy plugin found (needs Vault plus an economy plugin that works with Vault): drone prices in money"
                    + " (buying, upgrading, repairing) can't be paid for now; admins can still unlock drones with /ars drone unlock");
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
        store.onRefused(this::reread);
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
        stopUpkeep = platform.repeat(this::upkeep, 20);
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
        for (PlayerDrones s : new ArrayList<>(sessions.values())) {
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
        for (PlayerDrones s : sessions.values()) {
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

    private PlayerLeases leases() {
        return turrets.storage().leases();
    }

    /** Once a second: loads that failed are tried again, drones heal. */
    private void upkeep() {
        handOvers.tick();
        loose.upkeep();
        long now = platform.nowMillis();
        for (PlayerDrones s : new ArrayList<>(sessions.values())) {
            try {
                if (!s.ready() && !s.loading() && leases().ready(s.player()) && now >= s.nextLoad()) {
                    load(s);
                }
                if (s.ready()) {
                    refreshGroup(s);
                }
                ActiveDrone a = s.active();
                for (Drone d : s.drones()) {
                    regenerate(s, d, a != null && a.drone() == d ? a : null);
                }
                if (a != null) {
                    warn(s, a);
                    lowHealthSmoke(s, a);
                }
            } catch (RuntimeException e) {
                platform.logger().warning("Error in the drone upkeep of " + s.name() + ": " + e);
            }
        }
    }

    /** Health a drone gets back: out and with nothing to do, or, faster, in its bay. {@code a}: its body, or null. */
    private void regenerate(PlayerDrones s, Drone d, ActiveDrone a) {
        DroneType type = type(d.typeId());
        if (type == null || d.damageTaken() <= 0) {
            d.setNextRegen(Long.MIN_VALUE);
            return;
        }
        var regen = type.def().settings().getConfigurationSection("regen");
        ResolvedStats stats = stats(s, d);
        Map<String, Double> extra = stats == null ? Map.of() : stats.values().extra();
        // a level's own regen-amount and regen-seconds come first
        double amount = extra.containsKey("regen-amount") ? extra.get("regen-amount") : regen == null ? 0 : regen.getDouble("amount", 0);
        double every = extra.containsKey("regen-seconds") ? extra.get("regen-seconds")
                : regen == null ? 0 : regen.getDouble("every-seconds", 0);
        if (a == null) {
            every /= settings.loose().storedRegen();
        }
        if (!(amount > 0) || !(every > 0) || Double.isInfinite(every)) {
            return;
        }
        long now = clock.now();
        long step = Math.max(20, Math.round(every * 20));
        if (d.nextRegen() == Long.MIN_VALUE || d.nextRegen() > now + step) {
            d.setNextRegen(now + step);
            return;
        }
        if (now < d.nextRegen()) {
            return;
        }
        d.setNextRegen(now + step);
        UnitRuntime rt = a == null ? null : runtimes.find(d.id());
        if (rt != null && !rt.lock().isEmpty()) {
            return; // only while it has nothing to shoot
        }
        d.setDamageTaken(d.damageTaken() - amount); // never below 0, so never above the maximum
    }

    private void lowHealthSmoke(PlayerDrones s, ActiveDrone a) {
        if (a.dying() || !a.body().valid()) {
            return;
        }
        Drone d = a.drone();
        if (d.damageTaken() <= 0) {
            return;
        }
        double max = maxHealth(s, d);
        double health = d.health(max);
        if (health > 0 && health < max * LOW_HEALTH_SMOKE_RATIO) {
            Location at = a.body().middle();
            if (at != null) {
                platform.visuals().particle(at, LOW_HEALTH_SMOKE_PARTICLE, LOW_HEALTH_SMOKE_COUNT, LOW_HEALTH_SMOKE_SPREAD);
            }
        }
    }

    // ------------------------------------------------------------------ players arriving and leaving

    /** A player joined: their data is LOADING until this server holds their lease and has read it. */
    public void playerJoined(Player p) {
        PlayerDrones old = sessions.get(p.getUniqueId());
        if (old != null) {
            // joined again without the quit reaching us (or the plugin restarted with them online): what the old
            // session changed since the last autosave is queued first, so the new read doesn't lose it
            if (old.ready()) {
                boolean out = old.active() != null;
                retract(old, null);
                old.setResumeRequested(out);
                capture(old);
            } else if (old.active() != null) {
                retract(old, null);
            }
            sessions.remove(p.getUniqueId());
            if (store != null) {
                store.forget(p.getUniqueId(), old.drones().stream().map(Drone::id).toList());
            }
        }
        sessions.put(p.getUniqueId(), new PlayerDrones(p.getUniqueId(), p.getName(), ++tokens));
    }

    /** The player's data lease is held (at once with SQLite): read their data. */
    public void leaseReady(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null) {
            Player p = platform.player(player);
            if (p == null) {
                return;
            }
            s = new PlayerDrones(player, p.getName(), ++tokens);
            sessions.put(player, s);
        }
        if (!s.ready()) {
            load(s);
        }
    }

    /** The player's lease was lost: their drone goes away and nothing of theirs is written until it is back. */
    public void leaseLost(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null) {
            return;
        }
        if (s.active() != null) {
            retract(s, null);
        }
        List<UUID> ids = s.drones().stream().map(Drone::id).toList();
        s.unload();
        s.bumpLoad();
        if (store != null) {
            store.forget(player, ids);
        }
    }

    private void load(PlayerDrones s) {
        StorageService storage = turrets.storage();
        if (storage == null || store == null) {
            return;
        }
        s.setLoading(true);
        int seq = s.bumpLoad();
        UUID player = s.player();
        DroneStore st = store;
        platform.async(() -> {
            ProfileRecord profile;
            List<UnitRecord> records;
            String error = null;
            try {
                // writes of this player still waiting (they left and came back quickly) go first, so the read is current
                storage.queue().drain(true);
                if (st.unsaved(player)) {
                    // reading now would bring back what was taken out since the last save that worked
                    throw new IllegalStateException("their last changes are not saved yet");
                }
                profile = storage.units().loadProfile(player).orElse(null);
                records = storage.units().loadOwned(player, UnitKind.DRONE);
            } catch (SQLException | RuntimeException e) {
                profile = null;
                records = null;
                error = e.getMessage();
            }
            ProfileRecord fp = profile;
            List<UnitRecord> fr = records;
            String why = error;
            platform.sync(() -> loaded(s, seq, fp, fr, why));
        });
    }

    private void loaded(PlayerDrones s, int seq, ProfileRecord profile, List<UnitRecord> records, String error) {
        s.setLoading(false);
        if (sessions.get(s.player()) != s || s.loadSeq() != seq || !leases().ready(s.player()) || store == null) {
            return; // the player left, lost the lease meanwhile, or a newer read started: this one is out of date
        }
        if (error != null) {
            s.setNextLoad(platform.nowMillis() + 5000);
            platform.logger().warning("Reading the drones of " + s.name() + " failed (" + error + "); trying again in 5 seconds.");
            return;
        }
        if (profile != null) {
            store.loaded(profile);
        }
        for (UnitRecord r : records) {
            store.loaded(r);
        }
        Player p = platform.player(s.player());
        s.loaded(profile, records, p == null ? null : p.getName());
        if (p != null) {
            refreshGroup(s);
            for (Drone d : s.drones()) {
                setLevels(s, d, d::level); // no higher than its type's levels, which may be fewer than when it was saved
            }
            platform.callEvent(new tw.sunlittown.ironroost.api.event.DroneDataLoadedEvent(p,
                    s.drones().stream().map(d -> view(s, d)).toList()));
        }
        if (s.resumeRequested() && settings.enabled()) {
            // (on a server with drones switched off the request is kept as it is, for the next server)
            if (settings.resumeOnJoin() && p != null && s.lastType() != null) {
                Answer a = summon(p, s.lastType());
                if (!a.ok()) {
                    tell(p, a);
                }
            }
            s.setResumeRequested(s.active() != null);
            capture(s);
        }
    }

    /**
     * A player left (or moved to another server): their drone is put away (and remembered, so it comes back where
     * they arrive) and their changes are queued. The caller then gives up their lease once these writes are done.
     */
    public void playerLeft(UUID player) {
        PlayerDrones s = sessions.remove(player);
        if (s == null) {
            return;
        }
        if (s.ready()) {
            boolean out = s.active() != null;
            retract(s, null);
            s.setResumeRequested(out);
            capture(s);
        } else if (s.active() != null) {
            retract(s, null);
        }
        if (store != null) {
            store.forget(player, s.drones().stream().map(Drone::id).toList());
        }
    }

    /** The keys of a player's writes (to check they all went through before the lease is given up). */
    public List<String> writeKeys(UUID player, Collection<UUID> drones) {
        List<String> keys = new ArrayList<>();
        keys.add(DroneStore.PROFILE_PREFIX + player);
        for (UUID d : drones) {
            keys.add(DroneStore.DRONE_PREFIX + d);
        }
        return keys;
    }

    /** The database refused a write of this player's: read their data again. */
    private void reread(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null || !leases().ready(player)) {
            return;
        }
        if (s.active() != null) {
            retract(s, null);
        }
        List<UUID> ids = s.drones().stream().map(Drone::id).toList();
        s.unload();
        if (store != null) {
            store.forget(player, ids);
        }
        load(s);
    }

    // ------------------------------------------------------------------ summoning and putting away

    /** Sends a player the text of an answer. */
    public void tell(Player p, Answer a) {
        if ("none".equals(a.key())) {
            return; // whoever answered has told them, or will
        }
        lang().send(p, "drone." + a.key(), a.placeholders());
    }

    /** Summons the player's drone of a type (switching from the one that is out, if any). */
    public Answer summon(Player p, String typeId) {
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
        int maxOut = settings.players().maxOut();
        if (maxOut > 0 && old == null && activeByUnit.size() >= maxOut && !p.hasPermission(PERM_BYPASS_LIMIT)) {
            return Answer.no("server-full", "max", maxOut);
        }
        // a new generation for the new body; the old drone stays out until the new one is really there
        forgetRuntime(d.id());
        UnitRuntime rt = newRuntime(d.id());
        Location spawnAt = Flight.spawnPoint(at, type.stationary(), type.flight(), platform.droneBodies()::room);
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), spawnAt,
                look(type, p, s, d));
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

    private DroneBodies.Look look(DroneType type, Player owner, PlayerDrones s, Drone d) {
        DroneType.Look l = type.look(s.group(), d.level());
        Component name = l.name().isBlank() ? null : Lang.parse(l.name(), "type", typeName(type), "player",
                owner.getName(), "level", d.level());
        String customModelData = resolveCustomModelData(type, s.group(), d.level(), l);
        return new DroneBodies.Look(l.headTexture(), l.headMaterial(), name, customModelData);
    }

    static String resolveCustomModelData(DroneType type, String group, int level, DroneType.Look look) {
        if (type == null || look == null) {
            return "";
        }
        String explicit = explicitCustomModelData(type, group, level);
        if (explicit != null) {
            return explicit;
        }
        boolean isPlayerHead = (look.headTexture() != null && !look.headTexture().isBlank())
                || look.headMaterial() == null || look.headMaterial().isBlank()
                || "PLAYER_HEAD".equalsIgnoreCase(look.headMaterial().trim());
        if (!isPlayerHead) {
            return "";
        }
        String id = type.id() == null ? "" : type.id().toLowerCase(Locale.ROOT);
        return BUNDLED_DRONE_MODELS.contains(id) ? "ironroost:drone/" + id : "";
    }

    /** True for the model of a bundled type, which has one for the broken drone, too. */
    static boolean isBundledModel(String customModelData) {
        return customModelData.startsWith("ironroost:drone/")
                && BUNDLED_DRONE_MODELS.contains(customModelData.substring("ironroost:drone/".length()));
    }

    private static String explicitCustomModelData(DroneType type, String group, int level) {
        ConfigurationSection settings = type.def().settings();
        if (settings == null) {
            return null;
        }
        String value = null;
        ConfigurationSection base = settings.getConfigurationSection("appearance");
        if (base != null && base.contains("custom-model-data")) {
            value = base.getString("custom-model-data", "");
        }
        String g = group == null ? ResolvedStats.DEFAULT_GROUP : group;
        if (type.def().upgrades(g) != null && !type.def().upgrades(g).tracks().contains(UpgradeTrack.LEVEL)) {
            return value; // upgraded piece by piece: it always looks the same
        }
        ConfigurationSection lv = DronePrices.levelsSection(settings, g);
        if (lv == null && !ResolvedStats.DEFAULT_GROUP.equals(g)) {
            lv = DronePrices.levelsSection(settings, ResolvedStats.DEFAULT_GROUP);
        }
        if (lv != null) {
            for (int i = 1; i <= level; i++) {
                ConfigurationSection a = lv.getConfigurationSection(i + ".appearance");
                if (a != null && a.contains("custom-model-data")) {
                    value = a.getString("custom-model-data", "");
                }
            }
        }
        return value;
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
        retract(s, null);
        s.setResumeRequested(false);
        capture(s);
        return Answer.ok("deactivated");
    }

    /** Parks the drone where it is, or makes a parked drone follow again. */
    public Answer park(Player p) {
        ActiveDrone a = activeOf(p);
        if (a == null) {
            return Answer.no("none-out");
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
        DroneType type = type(a.drone().typeId());
        boolean parked = a.mode() == ActiveDrone.Mode.PARK;
        if (type == null || !parked && !type.stationary()) {
            return Answer.no("move.not-parked");
        }
        String world = p.getLocation().getWorld() == null ? null : p.getLocation().getWorld().getName();
        if (!settings.allows(world)) {
            return Answer.no("world-not-allowed", "world", String.valueOf(world));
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
     * goes away in a world drones may not be in. The old body and everything tied to it ends.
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
            retract(s, "left-world");
            s.setResumeRequested(false);
            capture(s);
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
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), at, look(type, p, s, d));
        if (body == null) {
            forgetRuntime(d.id());
            lang().send(p, "drone.cant-spawn");
            return false;
        }
        ActiveDrone fresh = new ActiveDrone(d, rt.generation(), body);
        fresh.setHealthWarned(a.healthWarned());
        fresh.setAmmoWarned(a.ammoWarned());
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

    /**
     * Something hurt the body of a drone that is out: {@code by} is who is behind it, or null (an explosion nobody
     * lit). Returns true if it counted.
     */
    boolean struck(DroneBodies.Tag tag, LivingEntity by, double damage) {
        if (by instanceof Player p) {
            return bodyHit(tag, p, damage);
        }
        UUID master = by instanceof org.bukkit.entity.Tameable pet ? pet.getOwnerUniqueId() : null;
        ActiveDrone a = active(tag.unitId());
        PlayerDrones s = ownerOfActive(tag.unitId());
        if (by instanceof org.bukkit.entity.Mob && settings.mobs() == DroneSettings.Mobs.IGNORE || !hittable(tag, a, s) || !(damage > 0)
                || master != null && (master.equals(s.player())
                || turrets.protection().pvpRefusal(master, a.body().location()) != null)) {
            return false;
        }
        hurt(s, a, by, damage);
        return true;
    }

    /**
     * A player hit a drone body (in melee, with a projectile or a gun). Counts only for another player than the owner, where
     * players may fight (the protection plugins and the world's pvp setting decide), and not within
     * {@code hit-cooldown-ticks} of the last hit that counted. Returns true if it counted.
     */
    public boolean bodyHit(DroneBodies.Tag tag, Player attacker, double damage) {
        if (!(damage > 0) || !bodyHitWouldCount(tag, attacker)) {
            return false;
        }
        hurt(ownerOfActive(tag.unitId()), active(tag.unitId()), attacker, damage);
        return true;
    }

    private void hurt(PlayerDrones s, ActiveDrone a, LivingEntity by, double damage) {
        a.setLastHitTick(clock.now());
        Drone d = a.drone();
        d.setLastHitMillis(platform.nowMillis());
        d.setDamageTaken(d.damageTaken() + damage);
        Player owner = platform.player(s.player());
        if (by != null) {
            guard.attacked(s.player(), by);
        }
        hitFeedback(a.body().eye(), damage, owner, by instanceof Player p ? p : null);
        double max = maxHealth(s, d);
        if (d.health(max) <= 0) {
            destroy(s, a);
        } else if (owner != null) {
            lang().send(owner, "drone.hit", "health", fmt(d.health(max)), "max", fmt(max));
        }
    }

    /** A flash blinds a drone: it lets go of its target, comes back if it was sent after one, and aims at nothing until then. */
    public void daze(DroneBodies.Tag tag, int ticks) {
        ActiveDrone a = active(tag.unitId());
        if (a == null || a.generation() != tag.generation() || a.dying() || ticks <= 0) {
            return;
        }
        DroneType type = type(a.drone().typeId());
        DroneWeapon weapon = type == null ? null : weapon(stats(ownerOfActive(tag.unitId()), a.drone()));
        if (weapon == null || weapon.aiming() == DroneWeapon.Aiming.PASSIVE) {
            return; // a shield needs no eyes
        }
        a.setDazedUntil(Math.max(a.dazedUntil(), clock.now() + ticks));
        if (a.chosen() != null) {
            release(a);
        }
        runtimes.get(a.drone().id(), clock.now()).lock().clear();
        a.setFacing(null, false);
    }

    /** True if a hit by this player on this body would count now ({@link #bodyHit}'s checks, changing nothing). */
    public boolean bodyHitWouldCount(DroneBodies.Tag tag, Player attacker) {
        ActiveDrone a = active(tag.unitId());
        PlayerDrones s = ownerOfActive(tag.unitId());
        return attacker != null && hittable(tag, a, s) && !attacker.getUniqueId().equals(s.player())
                && turrets.protection().pvpRefusal(attacker.getUniqueId(), a.body().location()) == null;
    }

    /** The drones that are out, for turrets that may shoot them ({@code intercept.enemy-drones}). */
    public void airThreats(java.util.function.Consumer<tw.sunlittown.ironroost.target.AirThreat> to) {
        for (PlayerDrones s : activeByUnit.values()) {
            ActiveDrone a = s.active();
            if (a != null && !a.dying()) {
                to.accept(new AirDrone(s, a));
            }
        }
    }

    private final class AirDrone implements tw.sunlittown.turrets.combat.AntiAirAttack.AirDrone {
        private final PlayerDrones s;
        private final ActiveDrone a;

        AirDrone(PlayerDrones s, ActiveDrone a) {
            this.s = s;
            this.a = a;
        }

        public Object key() { return a; }
        public UUID owner() { return s.player(); }
        public Location at() { return a.body().middle(); }

        public void hit(tw.sunlittown.turrets.model.Turret by, double damage) {
            var tag = new DroneBodies.Tag(a.drone().id(), a.generation(), s.player());
            if (damage > 0 && s.active() == a && hittable(tag, a, s)
                    && turrets.protection().pvpRefusal(by.owner(), a.body().location()) == null) {
                hurt(s, a, null, damage);
            }
        }
    }

    private boolean hittable(DroneBodies.Tag tag, ActiveDrone a, PlayerDrones s) {
        return a != null && s != null && a.generation() == tag.generation() && !a.dying()
                && (settings.hitCooldownTicks() <= 0 || a.lastHitTick() == Long.MIN_VALUE
                || clock.now() - a.lastHitTick() >= settings.hitCooldownTicks());
    }

    /** A counted hit: the hit sound and the floating damage number, as on a turret. */
    private void hitFeedback(Location at, double damage, Player owner, Player attacker) {
        DroneSettings.Feedback f = settings.feedback();
        platform.visuals().sound(at, f.hitSound(), f.hitVolume(), f.hitPitch());
        turrets.numbers().droneHit(at.clone().add(0, 0.5, 0), damage, owner, attacker);
    }

    static String fmt(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    /** The drone's health is gone: it breaks down once, and falls to the ground ({@link LooseDrones#breakDown}). */
    void destroy(PlayerDrones s, ActiveDrone a) {
        if (a.dying()) {
            return;
        }
        a.setDying();
        DroneSettings.Feedback f = settings.feedback();
        if (f.destroyEffect()) { // looks and sounds only: nothing really explodes
            Location at = a.body().middle();
            platform.visuals().blast(at, 1.5, new Visuals.BlastStyle("EXPLOSION", 1, f.destroySound(), 1f, 1f));
            if (at != null) {
                platform.visuals().particle(at, DESTROY_SPARK_PARTICLE, DESTROY_SPARK_COUNT, DESTROY_SPARK_SPREAD);
            }
        }
        if (!a.drone().ammo().busy()) {
            fallDown(s, a);
        } // while rounds are set aside (a volley in flight), it falls once the volley is paid (afterVolley)
    }

    /** After a volley is paid ({@link DroneSpend#finish}): a drone whose health went meanwhile falls now. */
    void afterVolley(PlayerDrones s, ActiveDrone a) {
        if (a.dying() && s.active() == a && !a.drone().ammo().busy()) {
            fallDown(s, a);
        }
    }

    private void fallDown(PlayerDrones s, ActiveDrone a) {
        Location from = a.body().location();
        retract(s, null);
        s.setResumeRequested(false);
        loose.breakDown(s, a.drone(), type(a.drone().typeId()), from);
        capture(s);
        turrets.storage().requestDrain();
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

    /** What every way of moving ammo into or out of a drone checks first; {@code refused} is null when it may go on. */
    private record AmmoAccess(PlayerDrones session, Drone drone, Answer refused) {
        static AmmoAccess no(String key, Object... placeholders) {
            return new AmmoAccess(null, null, Answer.no(key, placeholders));
        }
    }

    /** {@code putting}: items go into the drone, which must be unlocked and of a type that takes ammo. */
    private AmmoAccess ammoAccess(Player p, String typeId, boolean putting) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return AmmoAccess.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null || putting && !d.unlocked()) {
            return AmmoAccess.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        if (putting && !takesAmmo(d)) {
            return AmmoAccess.no("no-ammo-needed");
        }
        StorageService storage = turrets.storage();
        if (storage == null || storage.closed() || storage.queue().failing()
                || storage.queue().heldBack(DroneStore.DRONE_PREFIX + d.id())) {
            // a write the database may refuse would bring the drone back without the items put in, or with the
            // items taken out (R2)
            return AmmoAccess.no("storage-busy");
        }
        return new AmmoAccess(s, d, null);
    }

    /** True if the drone's type needs or takes ammo. */
    public boolean takesAmmo(Drone d) {
        AmmoRules r = ammoRules(d);
        return r.required() || !r.order().isEmpty() || r.acceptAll();
    }

    /** Puts every kind of ammo the drone takes from the player's inventory in, as much as fits whole. */
    public Answer load(Player p, String typeId) {
        AmmoAccess access = ammoAccess(p, typeId, true);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        AmmoService ammo = turrets.ammo();
        AmmoRules r = ammoRules(d);
        long cap = capacity(s, d);
        long items = 0;
        long rounds = 0;
        boolean full = false;
        for (AmmoItem kind : r.accepted(ammo.catalog())) {
            AmmoService.Exchange e = ammo.depositInto(p, d.ammo(), cap, r, kind, Integer.MAX_VALUE, -1);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.outcome() == AmmoLedger.Outcome.BUSY) {
                return Answer.no("busy");
            }
            items += e.items();
            rounds += e.rounds();
        }
        if (items == 0) {
            return Answer.no(full ? "ammo-full" : "no-ammo-carried");
        }
        capture(s);
        return Answer.ok("loaded", "items", items, "rounds", rounds, "total", d.ammo().total(), "max", cap);
    }

    /**
     * Puts up to {@code maxItems} of the ammo in one place (an inventory slot, or
     * {@link tw.sunlittown.turrets.platform.PlayerItems#CURSOR}) into the drone, as many as fit whole.
     */
    public Answer loadFrom(Player p, String typeId, int source, int maxItems) {
        AmmoAccess access = ammoAccess(p, typeId, true);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        AmmoService ammo = turrets.ammo();
        AmmoRules r = ammoRules(d);
        if (ammo.holdsBox(p, source)) {
            return loadBox(p, s, d, source);
        }
        var held = platform.inventories().slot(p, source);
        AmmoItem kind = r.accepted(ammo.catalog()).stream()
                .filter(a -> tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.of(a).matches(held))
                .findFirst().orElse(null);
        if (kind == null) {
            return Answer.no("not-accepted");
        }
        long cap = capacity(s, d);
        AmmoService.Exchange e = ammo.depositInto(p, d.ammo(), cap, r, kind, maxItems, source);
        return switch (e.outcome()) {
            case DONE -> {
                capture(s);
                // "loaded-full": only part of what was asked for fitted
                boolean partly = e.items() < maxItems && AmmoLedger.room(d.ammo(), kind, cap) == 0;
                yield Answer.ok(partly ? "loaded-full" : "loaded", "items", e.items(), "rounds", e.rounds(),
                        "total", d.ammo().total(), "max", cap);
            }
            case FULL -> Answer.no("ammo-full");
            case BUSY, CLOSED -> Answer.no("busy");
            case NONE -> Answer.no("no-ammo-carried");
            case NOT_ACCEPTED -> Answer.no("not-accepted");
        };
    }

    /** The infinite ammo box placed by hand into a drone: one per drone, never by "put all in". */
    private Answer loadBox(Player p, PlayerDrones s, Drone d, int source) {
        AmmoService.Exchange e = turrets.ammo().depositBox(p, d.ammo(), source);
        return switch (e.outcome()) {
            case DONE -> {
                capture(s);
                yield Answer.ok("box-loaded");
            }
            case FULL -> Answer.no("box-already");
            case NONE -> Answer.no("no-ammo-carried");
            default -> Answer.no("busy");
        };
    }

    /** What menus and lists show as the drone's rounds: the count, or "infinite" while the box is in. */
    public Object ammoShown(Drone d) {
        return d.ammo().hasBox() ? tw.sunlittown.turrets.config.LocalText.key("ammo.infinite") : d.ammo().total();
    }

    /**
     * Takes everything that may come out of the drone into the player's inventory, as much as fits: the infinite ammo
     * box, and with {@code ammo.take-out} on every kind of ammo (free rounds never come out). The drone is saved without them before they are handed over (the write barrier); if the database
     * refuses that write, nothing is handed over.
     */
    public Answer unload(Player p, String typeId) {
        boolean ammoToo = turrets.ammo().config().takeOut();
        var catalog = turrets.ammo().catalog();
        List<AmmoItem> kinds = new java.util.ArrayList<>(ammoToo ? catalog.items().values() : List.of());
        kinds.add(catalog.box());
        AmmoAccess access = ammoAccess(p, typeId, false);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        if (d.ammo().busy()) {
            return Answer.no("busy");
        }
        StorageService storage = turrets.storage();
        AmmoService ammo = turrets.ammo();
        AmmoService.Room room = ammo.room(p);
        Map<AmmoItem, Long> out = new LinkedHashMap<>();
        boolean full = false;
        for (AmmoItem a : kinds) {
            AmmoService.Exchange e = tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id())
                    ? ammo.withdrawBox(d.ammo(), room) : ammo.withdrawFrom(p, d.ammo(), a, Long.MAX_VALUE, room);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.items() > 0) {
                out.put(a, e.items());
            }
        }
        if (out.isEmpty()) {
            return Answer.no(full ? "inventory-full" : ammoToo ? "nothing-to-unload" : "ammo-stays-in");
        }
        long total = out.values().stream().mapToLong(Long::longValue).sum();
        long refusedBefore = store.refusals(d.id());
        UUID who = p.getUniqueId();
        capture(s);
        DroneStore st = store;
        BlockPos where = pos(p.getLocation());
        handOvers.hold(storage.queue(), DroneStore.DRONE_PREFIX + d.id(), who, outcome -> {
            Player now = platform.player(who);
            if (outcome != WriteQueue.Outcome.SAVED || st.refusals(d.id()) != refusedBefore) {
                // the database had another version: it is read again (rounds included), nothing is handed over
                if (now != null) {
                    lang().send(now, "drone.unload-refused");
                }
                return;
            }
            out.forEach((a, n) -> ammo.handOver(who, a, n, now == null ? where : pos(now.getLocation())));
            if (now != null) {
                lang().send(now, "drone.unloaded", "items", total, "total", d.ammo().total());
            }
        }, () -> {
            Player now = platform.player(who);
            if (now != null) {
                lang().send(now, "drone.unload-waiting");
            }
        });
        return Answer.ok("unloading", "items", total);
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

    // ------------------------------------------------------------------ friends and target groups

    public Answer trust(Player p, String name) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Platform.KnownPlayer k = platform.knownPlayer(name);
        if (k == null) {
            return Answer.no("unknown-player", "player", name);
        }
        if (k.id().equals(p.getUniqueId())) {
            return Answer.no("trust-self");
        }
        if (s.friends().size() >= 100 && !s.isFriend(k.id())) {
            return Answer.no("trust-full");
        }
        s.friends().put(k.id(), k.name());
        capture(s);
        return Answer.ok("trusted", "player", k.name());
    }

    public Answer untrust(Player p, String name) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        UUID found = null;
        for (Map.Entry<UUID, String> e : s.friends().entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) {
                found = e.getKey();
            }
        }
        if (found == null) {
            Platform.KnownPlayer k = platform.knownPlayer(name);
            found = k == null || !s.isFriend(k.id()) ? null : k.id();
        }
        if (found == null) {
            return Answer.no("not-trusted", "player", name);
        }
        s.friends().remove(found);
        capture(s);
        return Answer.ok("untrusted", "player", name);
    }

    /** Switches one target group of the chosen drone on or off. */
    public Answer setTarget(Player p, String typeId, TargetCategory category, boolean on) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null) {
            return Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (category == TargetCategory.PLAYERS) {
            return setPlayers(p, typeId, !on ? PlayerTargets.OFF
                    : firstAttackersOnly(d) && !mayChooseFirst(p) ? PlayerTargets.FIRST : PlayerTargets.ON);
        }
        d.setTargets(category, on);
        UnitRuntime rt = runtimes.find(d.id());
        if (rt != null) {
            rt.lock().markStale();
        }
        capture(s);
        return Answer.ok(on ? "target-on" : "target-off", "group", category.key());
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

    /** Buys (unlocks) a drone type for the player at its {@code shop:} price. */
    public Answer buy(Player p, String typeId) {
        return trade.buy(p, typeId);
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

    private void setLevels(PlayerDrones s, Drone d, ToIntFunction<UpgradeTrack> levels) {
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

    private void refreshGroup(PlayerDrones s) {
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

    // ------------------------------------------------------------------ warnings

    /** Low health and low ammo warnings: each percentage once, until the drone is above it again. */
    private void warn(PlayerDrones s, ActiveDrone a) {
        Player p = platform.player(s.player());
        if (p == null || a.dying()) {
            return;
        }
        Drone d = a.drone();
        double max = maxHealth(s, d);
        int health = (int) Math.floor(100 * d.health(max) / max);
        int warnedH = threshold(settings.players().healthWarnings(), health);
        if (warnedH < a.healthWarned()) {
            lang().send(p, "drone.low-health", "type", typeName(type(d.typeId())), "percent", health);
        }
        a.setHealthWarned(warnedH);
        if (!usesAmmo(p, d)) {
            return;
        }
        long cap = Math.max(1, capacity(s, d));
        int ammo = (int) Math.floor(100.0 * Math.min(cap, d.ammo().total()) / cap);
        int warnedA = threshold(settings.players().ammoWarnings(), ammo);
        if (warnedA < a.ammoWarned()) {
            lang().send(p, ammo <= 0 ? "drone.out-of-ammo" : "drone.low-ammo", "type", typeName(type(d.typeId())), "percent", ammo);
        }
        a.setAmmoWarned(warnedA);
    }

    /** The lowest warning percentage at or above {@code now} (101 when it is above every one). */
    static int threshold(List<Integer> warnings, int now) {
        int out = 101;
        for (int w : warnings) {
            if (now <= w) {
                out = Math.min(out, w);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ attack mode

    public AttackMode mode(Drone d) {
        return d.attackMode();
    }

    /** Which players the drone attacks. Without peacekeeping on this server there is no "only who attacked first". */
    public PlayerTargets playerTargets(Drone d) {
        return !d.targets(TargetCategory.PLAYERS) ? PlayerTargets.OFF : firstAttackersOnly(d) ? PlayerTargets.FIRST : PlayerTargets.ON;
    }

    private boolean firstAttackersOnly(Drone d) {
        Boolean own = d.firstAttackersOnly();
        return (own != null ? own : settings.players().peacekeepingDefault()) && turrets.rules().config().peacekeeping().enabled();
    }

    /** Sets which players the chosen drone attacks. */
    public Answer setPlayers(Player p, String typeId, PlayerTargets want) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null) {
            return Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (want != PlayerTargets.OFF) {
            if (!p.hasPermission(PERM_TARGET_PLAYERS)) {
                return Answer.no("no-permission-players");
            }
            var pk = turrets.rules().config().peacekeeping();
            boolean first = want == PlayerTargets.FIRST;
            if (first && !pk.enabled()) {
                return Answer.no("peacekeeping.disabled");
            }
            if (first != firstAttackersOnly(d) && !mayChooseFirst(p)) { // for admins only on this server
                return Answer.no("peacekeeping.no-toggle");
            }
            if (pk.enabled()) {
                d.setFirstAttackersOnly(first);
            }
        }
        d.setTargets(TargetCategory.PLAYERS, want != PlayerTargets.OFF);
        targetsChanged(s, d);
        return Answer.ok("players." + want.key(), "type", typeName(type(d.typeId())));
    }

    private boolean mayChooseFirst(Player p) {
        return turrets.rules().config().peacekeeping().playerCanToggle() || p.hasPermission(DroneCommand.PERM_ADMIN);
    }

    /** The position a click on the menu's "attack players" switch leads to, of those this player may choose. */
    PlayerTargets nextPlayers(Player p, Drone d, boolean backwards) {
        List<PlayerTargets> offered = new ArrayList<>(List.of(PlayerTargets.OFF));
        if (!turrets.rules().config().peacekeeping().enabled()) {
            offered.add(PlayerTargets.ON);
        } else if (mayChooseFirst(p)) {
            offered.addAll(List.of(PlayerTargets.FIRST, PlayerTargets.ON));
        } else {
            offered.add(firstAttackersOnly(d) ? PlayerTargets.FIRST : PlayerTargets.ON);
        }
        return offered.get(Math.floorMod(offered.indexOf(playerTargets(d)) + (backwards ? -1 : 1), offered.size()));
    }

    /** The drone looks for a target again at once, by its new settings, and they are saved. */
    private void targetsChanged(PlayerDrones s, Drone d) {
        UnitRuntime rt = runtimes.find(d.id());
        if (rt != null) {
            rt.lock().markStale();
        }
        capture(s);
    }

    /** False for drones that never pick an enemy by themselves (healing, shield): they have no mode. */
    boolean attacksOnItsOwn(PlayerDrones s, Drone d) {
        DroneWeapon w = weapon(stats(s, d));
        return w != null && w.aiming() == DroneWeapon.Aiming.ENEMIES;
    }

    /** The rules of a shield drone by the server's files, or null if it is none. */
    ShieldRules shieldRules(PlayerDrones s, Drone d) {
        DroneType type = type(d.typeId());
        return type == null || !(weapon(stats(s, d)) instanceof tw.sunlittown.ironroost.drone.weapon.ShieldWeapon shield) ? null
                : ShieldRules.read(type.def().settings().getConfigurationSection(shield.id()));
    }

    /** Switches whom a shield drone protects. False if it isn't its owner's any more. */
    boolean flipProtect(PlayerDrones s, Drone d, HealTargets.Option option) {
        ShieldRules now = shieldRules(s, d);
        if (!stillTheirs(s, d) || now == null || !now.whom().mayChange(option)) {
            return false;
        }
        now.whom().flip(option, d.settings());
        targetsChanged(s, d);
        return true;
    }

    /** Sets whom a shield drone protects first. False if it isn't its owner's any more or they may not. */
    boolean setShieldPriority(PlayerDrones s, Drone d, ShieldRules.Priority priority) {
        ShieldRules now = shieldRules(s, d);
        if (!stillTheirs(s, d) || now == null || now.priorityLocked()) {
            return false;
        }
        d.settings().put(ShieldRules.PRIORITY, priority.key());
        targetsChanged(s, d);
        return true;
    }

    private boolean stillTheirs(PlayerDrones s, Drone d) {
        return sessions.get(s.player()) == s && s.ready() && s.drone(d.typeId()) == d;
    }

    /** Whom this drone heals by the server's files, or null if it is no healing drone. */
    HealTargets healTargets(PlayerDrones s, Drone d) {
        DroneType type = type(d.typeId());
        return type == null || !(weapon(stats(s, d)) instanceof tw.sunlittown.ironroost.drone.weapon.HealingWeapon healing) ? null
                : HealTargets.read(type.def().settings().getConfigurationSection(healing.id()));
    }

    /** Switches whom the drone heals. False if it isn't its owner's any more. */
    boolean flipHeal(PlayerDrones s, Drone d, HealTargets.Option option) {
        HealTargets now = healTargets(s, d);
        if (!stillTheirs(s, d) || now == null || !now.mayChange(option)) {
            return false;
        }
        now.flip(option, d.settings());
        targetsChanged(s, d);
        return true;
    }

    /** Sets the attack mode of the chosen drone. */
    public Answer setMode(Player p, String typeId, AttackMode mode) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null) {
            return Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (!attacksOnItsOwn(s, d)) {
            return Answer.no("attack-mode.no-attack", "type", typeName(type(d.typeId())));
        }
        d.setAttackMode(mode);
        targetsChanged(s, d);
        return Answer.ok("attack-mode.set-" + mode.key(), "type", typeName(type(d.typeId())));
    }

    /** For the shared peacekeeping rule: a drone that is out and keeps the peace, and where it is. */
    public Optional<tw.sunlittown.turrets.rule.RuleBook.Keeper> keeper(UUID unitId) {
        PlayerDrones s = activeByUnit.get(unitId);
        ActiveDrone a = s == null ? null : s.active();
        if (a == null || GuardDuty.guards(a.drone()) || !firstAttackersOnly(a.drone())) {
            return Optional.empty();
        }
        return Optional.of(new tw.sunlittown.turrets.rule.RuleBook.Keeper(pos(a.body().location())));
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
            owner.sendActionBar(lang().get("drone.killed", "type", type == null ? Component.text(a.drone().typeId()) : typeName(type),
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

    /** A player right-clicks a drone body: if it is their own, its menu opens. Returns true if it did. */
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
        menus.openDrone(p, a.drone().typeId());
        return true;
    }

    /** Removes drone bodies left in loaded worlds that belong to no drone out now. Returns how many. */
    public int prune() {
        return platform.droneBodies().removeStray(this::alive);
    }

    /** Used by tests and /ars status. */
    public int activeCount() {
        return activeByUnit.size();
    }

    Optional<PlayerDrones> sessionOf(UUID player) {
        return Optional.ofNullable(sessions.get(player));
    }

    long nextAction() {
        return ++actions;
    }
}
