package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.store.PlayerLeases;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.target.Phase;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Platform;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The drone part of the plugin (M07: the machine-gun drone end to end): players' drone data, summoning, following,
 * parking and pursuing, the controller, hits on drones, loading ammo, and moving between servers. Uses the turret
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

    public static final String PERM_USE = "ironroost.drone.use";
    public static final String PERM_TYPE = "ironroost.drone.type.";
    public static final String PERM_TYPE_ALL = "ironroost.drone.type.all";
    public static final String PERM_INFINITE = "ironroost.drone.ammo.infinite.";
    public static final String PERM_TARGET_PLAYERS = "ironroost.drone.target.players";

    private final Platform platform;
    private final TurretsCore turrets;
    private final GameClock clock;
    private final RandomGenerator random;
    /** Drones' own timers and locks: never shared with turrets, whose upkeep forgets anything that isn't a turret. */
    private final RuntimeTable runtimes = new RuntimeTable();
    private final Map<UUID, PlayerDrones> sessions = new LinkedHashMap<>();
    /** Active drones by unit id (to find the drone a hit or an event is about). */
    private final Map<UUID, PlayerDrones> activeByUnit = new HashMap<>();
    private final DroneTicker ticker;
    /** Rockets, shells, missiles and flame jets in the air. */
    private final DroneProjectiles projectiles = new DroneProjectiles();
    /** Shields that took part of a hit on their owner and wait to hear whether the hit really happened. */
    private final Map<UUID, Shielding> shields = new HashMap<>();
    private volatile DroneSettings settings = DroneSettings.DEFAULTS;
    private volatile Map<String, DroneType> types = Map.of();
    private long typesVersion = -1;
    private DroneStore store;
    private long tokens;
    private boolean running;
    private Runnable stopTick = () -> { };
    private Runnable stopUpkeep = () -> { };
    private Runnable stopAutosave = () -> { };
    private long actions;
    /**
     * Items waiting for their write before they are handed over (see {@link #unload}). Once the plugin is being disabled
     * the server drops tasks sent to the main thread, so {@link #finishHandOvers()} hands over whatever still waits after
     * the last writes went to the database (or to data/pending-writes.dat).
     */
    private final java.util.Set<HandOver> handOvers = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Runs its task once, whoever gets there first: the write finishing, or the stop. */
    private final class HandOver implements Runnable {
        private final Runnable then;
        private final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();

        HandOver(Runnable then) {
            this.then = then;
        }

        @Override
        public void run() {
            if (done.compareAndSet(false, true)) {
                handOvers.remove(this);
                then.run();
            }
        }
    }

    public DronesCore(Platform platform, TurretsCore turrets, GameClock clock, RandomGenerator random) {
        this.platform = platform;
        this.turrets = turrets;
        this.clock = clock;
        this.random = random;
        this.ticker = new DroneTicker(this);
        turrets.loadListeners.add(this::configLoaded);
    }

    // ------------------------------------------------------------------ getters

    public Platform platform() { return platform; }
    public TurretsCore turrets() { return turrets; }
    public GameClock clock() { return clock; }
    RandomGenerator random() { return random; }
    public RuntimeTable runtimes() { return runtimes; }
    public DroneSettings settings() { return settings; }
    public DroneTicker ticker() { return ticker; }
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

    /** The numbers of a drone at its owner's group and its level. */
    public ResolvedStats stats(PlayerDrones owner, Drone d) {
        return turrets.catalog().stats(UnitKind.DRONE, d.typeId(), owner == null ? null : owner.group(), d.level());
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

    /** True if firing this drone uses up ammo now (ammo is on, its weapon needs it, its owner has no infinite ammo). */
    public boolean usesAmmo(Player owner, Drone d) {
        var config = turrets.ammo().config();
        if (config == null || !config.enabled() || !ammoRules(d).required()) {
            return false;
        }
        return !(config.infinitePermission() && owner != null && owner.hasPermission(PERM_INFINITE + d.typeId()));
    }

    // ------------------------------------------------------------------ files

    private void configLoaded(YamlConfiguration config, List<String> problems) {
        settings = DroneSettings.read(config.getConfigurationSection("drones"), problems);
        rebuildTypes(problems);
    }

    private void rebuildTypes(List<String> problems) {
        UnitCatalog c = turrets.catalog();
        var targeting = turrets.settings() == null ? tw.sunlittown.ironroost.target.Targeting.DEFAULTS : turrets.settings().targeting();
        Map<String, DroneType> out = new LinkedHashMap<>();
        for (UnitTypeDef def : c.types(UnitKind.DRONE)) {
            out.put(def.id(), DroneType.read(def, targeting, problems));
        }
        types = Map.copyOf(out);
        typesVersion = c.version();
    }

    // ------------------------------------------------------------------ life cycle

    /** Starts after the turret part (it needs the storage). */
    public void start() {
        if (running) {
            return;
        }
        StorageService storage = turrets.storage();
        store = new DroneStore(storage, platform::sync, platform.logger());
        store.onRefused(this::reread);
        int stray = platform.droneBodies().removeStray((unit, gen) -> false);
        if (stray > 0) {
            platform.logger().info("Removed " + stray + " drone bodies left from before.");
        }
        stopTick = platform.repeat(ticker, 1);
        stopUpkeep = platform.repeat(this::upkeep, 20);
        int autosave = turrets.settings() == null ? 5 : Math.max(1, turrets.settings().autosaveSeconds());
        stopAutosave = platform.repeat(this::saveAll, autosave * 20L);
        running = true;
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
        for (Shielding sh : shields.values()) {
            sh.spend().finish();
        }
        shields.clear();
        store = null;
    }

    /** After the last writes at shutdown: hands over items still waiting for their write. */
    public void finishHandOvers() {
        for (HandOver h : List.copyOf(handOvers)) {
            try {
                h.run();
            } catch (RuntimeException e) {
                platform.logger().warning("Handing over drone ammo while stopping failed: " + e);
            }
        }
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
        long now = platform.nowMillis();
        for (PlayerDrones s : new ArrayList<>(sessions.values())) {
            try {
                if (!s.ready() && !s.loading() && leases().ready(s.player()) && now >= s.nextLoad()) {
                    load(s);
                }
                ActiveDrone a = s.active();
                if (a != null) {
                    regenerate(s, a);
                }
            } catch (RuntimeException e) {
                platform.logger().warning("Error in the drone upkeep of " + s.name() + ": " + e);
            }
        }
    }

    private void regenerate(PlayerDrones s, ActiveDrone a) {
        DroneType type = type(a.drone().typeId());
        if (type == null || a.drone().damageTaken() <= 0) {
            return;
        }
        var regen = type.def().settings().getConfigurationSection("regen");
        if (regen == null) {
            return;
        }
        double amount = regen.getDouble("amount", 0);
        int every = regen.getInt("every-seconds", 0);
        if (amount <= 0 || every <= 0) {
            return;
        }
        long now = clock.now();
        if (a.nextRegen() == Long.MIN_VALUE) {
            a.setNextRegen(now + every * 20L);
            return;
        }
        if (now < a.nextRegen()) {
            return;
        }
        a.setNextRegen(now + every * 20L);
        UnitRuntime rt = runtimes.find(a.drone().id());
        if (rt != null && !rt.lock().isEmpty()) {
            return; // only while it has nothing to shoot
        }
        a.drone().setDamageTaken(a.drone().damageTaken() - amount); // never below 0, so never above the maximum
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
        platform.async(() -> {
            ProfileRecord profile;
            List<UnitRecord> records;
            String error = null;
            try {
                // writes of this player still waiting (they left and came back quickly) go first, so the read is current
                storage.queue().drain(true);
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
        // a new generation for the new body; the old drone stays out until the new one is really there
        runtimes.forget(d.id());
        UnitRuntime rt = runtimes.get(d.id(), clock.now());
        Location spawnAt = type.stationary() ? at.clone().add(0, type.flight().offsetY(), 0) : Flight.besideOwner(at, type.flight());
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), spawnAt,
                look(type, p));
        if (body == null) {
            runtimes.forget(d.id());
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

    private DroneBodies.Look look(DroneType type, Player owner) {
        Component name = type.name().isBlank() ? null : Lang.parse(type.name(), "player", owner.getName());
        return new DroneBodies.Look(type.headTexture(), type.headMaterial(), name);
    }

    /** The name of a drone type in this language ({@code drone-types.<id>.name}, else its id). */
    public Component typeName(DroneType type) {
        String key = "drone-types." + type.id() + ".name";
        return lang().has(key) ? lang().get(key) : Component.text(type.id());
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
        runtimes.forget(a.drone().id());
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
            a.setMode(ActiveDrone.Mode.FOLLOW);
            return Answer.ok("unparked");
        }
        a.setMode(ActiveDrone.Mode.PARK);
        return Answer.ok("parked");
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
        if (a.body().valid() && Flight.sameWorld(head, to) && head.distanceSquared(to) < 16 * 16) {
            return; // a short hop: it just flies after them
        }
        relocate(s, a, p);
    }

    /** Makes a new body (new generation) beside the owner; the drone is put away if that can't be done. */
    boolean relocate(PlayerDrones s, ActiveDrone a, Player p) {
        DroneType type = type(a.drone().typeId());
        Drone d = a.drone();
        a.body().remove();
        runtimes.forget(d.id());
        projectiles.forget(d.id());
        activeByUnit.remove(d.id());
        s.setActive(null);
        if (type == null) {
            return false;
        }
        UnitRuntime rt = runtimes.get(d.id(), clock.now());
        Location at = type.stationary() ? p.getLocation().add(0, type.flight().offsetY(), 0) : Flight.besideOwner(p.getLocation(), type.flight());
        DroneBodies.Body body = platform.droneBodies().spawn(new DroneBodies.Tag(d.id(), rt.generation(), d.owner()), at, look(type, p));
        if (body == null) {
            runtimes.forget(d.id());
            lang().send(p, "drone.cant-spawn");
            return false;
        }
        ActiveDrone fresh = new ActiveDrone(d, rt.generation(), body);
        fresh.setManual(a.manual());
        fresh.setShieldReady(a.shieldReady()); // a new body doesn't recharge the shield
        s.setActive(fresh);
        activeByUnit.put(d.id(), s);
        return true;
    }

    /** The owner died: the drone goes away (BattleDrones: dead.remove). */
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
     * A player hit a drone body (in melee or with a projectile). Counts only for another player than the owner, where
     * players may fight (the protection plugins and the world's pvp setting decide), and not within
     * {@code hit-cooldown-ticks} of the last hit that counted. Returns true if it counted.
     */
    public boolean bodyHit(DroneBodies.Tag tag, Player attacker) {
        ActiveDrone a = active(tag.unitId());
        PlayerDrones s = ownerOfActive(tag.unitId());
        if (a == null || s == null || a.generation() != tag.generation() || a.dying() || attacker == null
                || attacker.getUniqueId().equals(s.player())) {
            return false;
        }
        long now = clock.now();
        if (settings.hitCooldownTicks() > 0 && a.lastHitTick() != Long.MIN_VALUE && now - a.lastHitTick() < settings.hitCooldownTicks()) {
            return false;
        }
        if (turrets.protection().pvpRefusal(attacker.getUniqueId(), a.body().location()) != null) {
            return false;
        }
        DroneType type = type(a.drone().typeId());
        int damage = type == null ? 1 : type.hitDamage();
        if (damage <= 0) {
            return false;
        }
        a.setLastHitTick(now);
        Drone d = a.drone();
        d.setDamageTaken(d.damageTaken() + damage);
        Player owner = platform.player(s.player());
        if (d.health(maxHealth(s, d)) <= 0) {
            destroy(s, a, "destroyed-hit");
        } else if (owner != null) {
            lang().send(owner, "drone.hit", "health", fmt(d.health(maxHealth(s, d))), "max", fmt(maxHealth(s, d)));
        }
        return true;
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    /**
     * The drone is destroyed (plan 4.3: one state change, wherever it comes from): it goes away once, and its type's
     * {@code dead} rules apply (level, lock, ammo). The owner is told once.
     */
    void destroy(PlayerDrones s, ActiveDrone a, String messageKey) {
        if (a.dying()) {
            return;
        }
        a.setDying();
        Drone d = a.drone();
        DroneType type = type(d.typeId());
        DroneType.Dead dead = type == null ? DroneType.Dead.DEFAULTS : type.dead();
        if (s.active() == a) {
            retract(s, null);
        }
        if (dead.setLevel() > 0) {
            d.setLevel(dead.setLevel());
        }
        d.setUnlocked(dead.unlocked());
        if (!dead.keepAmmo() && !d.ammo().busy()) {
            d.ammo().load(List.of());
        }
        d.setDamageTaken(0);
        d.setWear(0);
        s.setResumeRequested(false);
        capture(s);
        Player owner = platform.player(s.player());
        if (owner != null) {
            lang().send(owner, "drone." + messageKey, "type", type == null ? Component.text(d.typeId()) : typeName(type));
        }
    }

    // ------------------------------------------------------------------ the controller

    public enum Click { LEFT, RIGHT }

    /**
     * The player used a controller (plan 6.2): shift + right click switches between automatic and aiming by hand;
     * right click lets go of the target; left click picks the entity they look at (aiming by hand only); shift + left
     * click starts or stops pursuing the target. One click is one action: the off hand does nothing while the main
     * hand holds a controller too. Durability is used only when the action happened.
     */
    public Answer controllerClick(Player p, boolean offHand, Click click, boolean sneaking, LivingEntity aimed) {
        DroneItems items = platform.droneItems();
        if (!items.isController(items.held(p, offHand))) {
            return Answer.no("controller.not-held");
        }
        if (offHand && items.isController(items.held(p, false))) {
            return Answer.no("controller.other-hand");
        }
        PlayerDrones s = sessions.get(p.getUniqueId());
        ActiveDrone a = s == null ? null : s.active();
        if (a == null) {
            return Answer.no("controller.no-drone");
        }
        UnitRuntime rt = runtimes.get(a.drone().id(), clock.now());
        boolean byHand = byHand(a, weapon(stats(s, a.drone())));
        if (click == Click.RIGHT && sneaking) {
            boolean manual = !a.manual();
            a.setManual(manual);
            rt.lock().clear();
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                a.setMode(ActiveDrone.Mode.FOLLOW);
            }
            items.wear(p, offHand, settings.wear("mode"));
            return Answer.ok(manual ? "controller.manual" : "controller.automatic");
        }
        if (click == Click.RIGHT) {
            if (!byHand || rt.lock().manual() == null && !rt.lock().byHand()) {
                return Answer.no("controller.no-target");
            }
            rt.lock().clear();
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                a.setMode(ActiveDrone.Mode.FOLLOW);
            }
            items.wear(p, offHand, settings.wear("clear"));
            return Answer.ok("controller.cleared");
        }
        if (sneaking) {
            if (a.mode() == ActiveDrone.Mode.PURSUE) {
                a.setMode(ActiveDrone.Mode.FOLLOW);
                items.wear(p, offHand, settings.wear("pursue"));
                return Answer.ok("controller.pursue-off");
            }
            boolean hasTarget = rt.lock().manual() != null || !rt.lock().targets().isEmpty();
            if (!hasTarget) {
                return Answer.no("controller.no-target");
            }
            a.setMode(ActiveDrone.Mode.PURSUE);
            items.wear(p, offHand, settings.wear("pursue"));
            return Answer.ok("controller.pursue-on");
        }
        if (!byHand) {
            return Answer.no("controller.automatic-mode");
        }
        if (aimed == null) {
            return Answer.no("controller.nothing-aimed");
        }
        Location eye = p.getEyeLocation() == null ? p.getLocation() : p.getEyeLocation();
        if (TargetPolicy.distanceSquared(eye, aimed) > settings.controllerReach() * settings.controllerReach()) {
            return Answer.no("controller.too-far");
        }
        TargetPolicy.Verdict v = aim(s, a, aimed);
        if (!v.allowed()) {
            return Answer.no("controller.refused", "reason", v.reason());
        }
        items.wear(p, offHand, settings.wear("select"));
        return Answer.ok("controller.selected", "target", aimed.getName() == null ? "?" : aimed.getName());
    }

    /**
     * Points a drone at one target by hand: it must pass every rule a target picked automatically passes (friends,
     * groups, protection …) and be within the weapon's reach from the drone; a wall in between only makes it wait.
     * Nothing changes when refused.
     */
    public TargetPolicy.Verdict aim(PlayerDrones s, ActiveDrone a, LivingEntity target) {
        DroneType type = type(a.drone().typeId());
        ResolvedStats stats = stats(s, a.drone());
        if (type == null || stats == null || target == null) {
            return TargetPolicy.Verdict.refuse("unknown");
        }
        Location muzzle = a.body().eye();
        DroneWeapon weapon = weapon(stats);
        if (weapon == null || weapon.aiming() == DroneWeapon.Aiming.PASSIVE) {
            return TargetPolicy.Verdict.refuse("no-target-needed");
        }
        DroneTicker.Check c = ticker.check(s, a, type, stats, muzzle, target, Phase.SELECT, weapon);
        if (c.verdict().allowed() || c.hidden()) {
            runtimes.get(a.drone().id(), clock.now()).lock().setManual(target, clock.now());
            return TargetPolicy.Verdict.ALLOW;
        }
        return c.verdict();
    }

    // ------------------------------------------------------------------ weapons, payment and wear

    /** The drone side of the weapon a drone carries at these numbers, or null (no such behavior for drones). */
    public DroneWeapon weapon(ResolvedStats stats) {
        return stats == null ? null : turrets.weapons().behavior(stats.behavior(), DroneWeapon.class);
    }

    /** True if the drone acts only on what its owner picks: aimed by hand, or a weapon that never picks on its own. */
    static boolean byHand(ActiveDrone a, DroneWeapon weapon) {
        return a.manual() || weapon != null && weapon.aiming() == DroneWeapon.Aiming.BY_HAND;
    }

    /**
     * Plan 4.3: every {@code wear-every-rounds} rounds used the drone loses 1 health; at 0 it is destroyed once. The
     * only wear of every weapon, the shield and the teleport (called by {@link DroneSpend#finish()}).
     */
    void wear(PlayerDrones s, ActiveDrone a, ResolvedStats stats, long rounds) {
        int every = stats.wearEveryRounds();
        if (rounds <= 0 || every <= 0) {
            return;
        }
        Drone d = a.drone();
        long progress = d.wear() + rounds;
        long lost = progress / every;
        d.setWear(progress % every);
        if (lost > 0) {
            d.setDamageTaken(d.damageTaken() + lost);
            if (d.health(maxHealth(s, d)) <= 0) {
                destroy(s, a, "destroyed-wear");
            }
        }
    }

    // ------------------------------------------------------------------ the shield

    /** A shield that took part of a hit and waits for the end of the damage event. */
    record Shielding(PlayerDrones owner, ActiveDrone drone, ResolvedStats stats, DroneSpend spend, double share) {
    }

    /**
     * An entity is hurting a player (the damage event, before it is final): if the player's drone out is a shield
     * that is ready and can pay, it takes its share of the hit. Returns the damage the hit should do now (unchanged
     * when no shield takes part). Rounds are set aside here and paid only by {@link #shieldDone} once the hit really
     * happened.
     */
    public double shieldHit(Player victim, org.bukkit.entity.Entity damager, double damage) {
        Shielding old = shields.remove(victim.getUniqueId());
        if (old != null) {
            old.spend().finish(); // an event that never reached its end: nothing is paid
        }
        PlayerDrones s = sessions.get(victim.getUniqueId());
        ActiveDrone a = s == null ? null : s.active();
        // a hit from another player's drone counts too: it is dealt in that player's name, an entity's hit like any
        // other, and the original shield took its share of those as well
        if (a == null || a.dying() || damage <= 0 || damager == null || damager.equals(victim)) {
            return damage;
        }
        ResolvedStats stats = stats(s, a.drone());
        if (!(weapon(stats) instanceof tw.sunlittown.ironroost.drone.weapon.ShieldWeapon shield)
                || a.drone().health(maxHealth(s, a.drone())) <= 0 || clock.now() < a.shieldReady()) {
            return damage;
        }
        DroneSpend spend = DroneSpend.begin(this, s, a, stats, victim, 1);
        if (spend == null) {
            return damage;
        }
        double share = shield.share(stats.values(), random);
        if (share <= 0) {
            spend.finish();
            return damage;
        }
        shields.put(victim.getUniqueId(), new Shielding(s, a, stats, spend, share));
        return damage * (1 - share);
    }

    /**
     * The end of the damage event {@link #shieldHit} took part in: a hit that really happened pays the shield once,
     * starts its rest and tells the owner; a cancelled one gives the rounds back and leaves the shield ready.
     */
    public void shieldDone(Player victim, boolean cancelled) {
        Shielding sh = shields.remove(victim.getUniqueId());
        if (sh == null) {
            return;
        }
        ActiveDrone a = sh.drone();
        boolean counts = !cancelled && sh.owner().active() == a && !a.dying();
        if (counts) {
            sh.spend().act();
            a.setShieldReady(clock.now() + Math.max(0, sh.stats().cooldownTicks()));
            DroneType type = type(a.drone().typeId());
            if (type != null) {
                platform.effects().shoot(type.effects(), type.file(), a.body().eye());
            }
            lang().send(victim, "drone.shield.blocked", "percent", Long.toString(Math.round(sh.share() * 100)));
        }
        sh.spend().finish();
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

    /** Puts every kind of ammo the drone takes from the player's inventory in, as much as fits whole. */
    public Answer load(Player p, String typeId) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null || !d.unlocked()) {
            return Answer.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        AmmoService ammo = turrets.ammo();
        AmmoRules r = ammoRules(d);
        if (!r.required() && r.order().isEmpty() && !r.acceptAll()) {
            return Answer.no("no-ammo-needed");
        }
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
     * Takes every kind that can come out of the drone into the player's inventory (as much as fits; free rounds never
     * come out). The drone is saved without them before they are handed over (the write barrier); if the database
     * refuses that write, nothing is handed over.
     */
    public Answer unload(Player p, String typeId) {
        PlayerDrones s = sessions.get(p.getUniqueId());
        if (s == null || !s.ready()) {
            return Answer.no("syncing");
        }
        Drone d = chosen(s, typeId);
        if (d == null) {
            return Answer.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        StorageService storage = turrets.storage();
        if (storage == null || storage.closed() || storage.queue().failing()
                || storage.queue().heldBack(DroneStore.DRONE_PREFIX + d.id())) {
            return Answer.no("storage-busy");
        }
        if (d.ammo().busy()) {
            return Answer.no("busy");
        }
        AmmoService ammo = turrets.ammo();
        AmmoService.Room room = ammo.room(p);
        Map<AmmoItem, Long> out = new LinkedHashMap<>();
        boolean full = false;
        for (AmmoItem a : ammo.catalog().items().values()) {
            AmmoService.Exchange e = ammo.withdrawFrom(p, d.ammo(), a, Long.MAX_VALUE, room);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.items() > 0) {
                out.put(a, e.items());
            }
        }
        if (out.isEmpty()) {
            return Answer.no(full ? "inventory-full" : "nothing-to-unload");
        }
        long total = out.values().stream().mapToLong(Long::longValue).sum();
        long refusedBefore = store.refusals(d.id());
        UUID who = p.getUniqueId();
        capture(s);
        DroneStore st = store;
        BlockPos where = pos(p.getLocation());
        HandOver once = new HandOver(() -> {
            Player now = platform.player(who);
            if (st.refusals(d.id()) != refusedBefore) {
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
        });
        handOvers.add(once);
        platform.async(() -> {
            try {
                storage.queue().drain(true);
            } finally {
                platform.sync(once);
            }
        });
        return Answer.ok("unloading", "items", total);
    }

    static BlockPos pos(Location l) {
        return new BlockPos(l.getWorld() == null ? "world" : l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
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
        if (category == TargetCategory.PLAYERS && on && !p.hasPermission(PERM_TARGET_PLAYERS)) {
            return Answer.no("no-permission-players");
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
        if (d == null) {
            d = Drone.fresh(target.getUniqueId(), target.getName(), type.id());
            s.put(d);
        } else if (d.unlocked()) {
            return Answer.no("already-unlocked", "player", target.getName(), "type", typeName(type));
        } else {
            d.setUnlocked(true);
        }
        capture(s);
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

    /** A new controller item for the player. */
    public org.bukkit.inventory.ItemStack controller(Player reader) {
        return platform.droneItems().controller(settings.controllerMaterial(), lang().get("drone.controller-item.name"),
                lang().itemList("drone.controller-item.lore"));
    }

    /** Used by tests and /ir status. */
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
