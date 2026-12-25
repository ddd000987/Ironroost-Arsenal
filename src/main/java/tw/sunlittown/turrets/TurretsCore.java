package tw.sunlittown.turrets;

import org.bukkit.entity.Player;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.config.ConfigUpgrader;
import tw.sunlittown.turrets.ammo.HeldHandOvers;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.store.StorageException;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.StorageSettings;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.turret.TurretRecords;
import tw.sunlittown.ironroost.turret.TurretStore;
import tw.sunlittown.ironroost.weapon.DroneTypeLoader;
import tw.sunlittown.ironroost.weapon.StatLayers;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.ironroost.weapon.WeaponLoader;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.turrets.combat.BurstAttack;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.core.GameClock;
import tw.sunlittown.ironroost.combat.RuntimeTable;
import tw.sunlittown.turrets.combat.HealBeams;
import tw.sunlittown.turrets.combat.HealingAttack;
import tw.sunlittown.ironroost.target.AirThreats;
import tw.sunlittown.ironroost.target.Airborne;
import tw.sunlittown.turrets.combat.AntiAirAttack;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.combat.FreezeAttack;
import tw.sunlittown.turrets.display.DamageNumbers;
import tw.sunlittown.turrets.display.TurretHeads;
import tw.sunlittown.turrets.fight.ArmorRules;
import tw.sunlittown.turrets.fight.CriticalHits;
import tw.sunlittown.turrets.fight.HitEffects;
import tw.sunlittown.turrets.fight.KillDrops;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.combat.TurretTicker;
import tw.sunlittown.ironroost.target.BuiltinFilters;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.ammo.AmmoConfig;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.display.TurretDisplays;
import tw.sunlittown.turrets.menu.AmmoButtons;
import tw.sunlittown.turrets.menu.UpgradeButtons;
import tw.sunlittown.turrets.upgrade.ItemCost;
import tw.sunlittown.turrets.upgrade.MoneyCost;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.menu.RepairButtons;
import tw.sunlittown.turrets.upgrade.UpgradeService;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.menu.DefaultButtons;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.PlacementRule;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.menu.RuleButtons;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.store.TurretStorage;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TurretFiles;
import tw.sunlittown.turrets.type.TypeLoader;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * The whole plugin without the server: files, turrets, combat, menus. {@link tw.sunlittown.ironroost.IronroostPlugin} makes one with
 * the real server; tests make one with a stand-in.
 */
public final class TurretsCore {

    public static final List<String> BUNDLED_TURRETS = List.of("rapid.yml", "machine_gun.yml", "rivet.yml", "anti_air.yml", "siege.yml", "freeze.yml",
            "healing.yml", "example-custom.yml");
    public static final List<String> BUNDLED_WEAPONS = List.of("rapid.yml", "siege.yml", "freeze.yml", "healing.yml",
            "machine_gun.yml", "laser.yml", "mortar.yml", "faf_missile.yml", "shield_generator.yml", "anti_air.yml",
            "rivet.yml");
    /** The bundled drone types. */
    public static final List<String> BUNDLED_DRONES = List.of("machine_gun.yml", "laser.yml", "healing.yml",
            "mortar.yml", "faf_missile.yml", "shield_generator.yml", "rivet.yml");
    public static final List<String> BUNDLED_LANGS = List.of("en_us", "zh_tw");

    private final Platform platform;
    private final RandomGenerator random;
    private final TurretRegistry turrets = new TurretRegistry();
    private final TypeRegistry types = new TypeRegistry();
    private final WeaponRegistry weapons = new WeaponRegistry();
    private final Friends friends;
    private volatile UnitCatalog catalog = UnitCatalog.EMPTY;
    private final FilterChain filters = new FilterChain();
    private final GameClock clock;
    private final boolean ownsClock;
    /** Every turret's timers and lock, kept across reloads (plan 3.2 UnitRuntime). */
    private final RuntimeTable runtimes = new RuntimeTable();
    /** The installed protection plugins with the settings in use (made again on every reload). */
    private volatile tw.sunlittown.ironroost.hooks.ProtectionHooks protection;
    private final CombatHooks hooks = new CombatHooks();
    /** The old data/turrets.yml (Ironroost-Arsenal 0.1 to 0.3): read once and moved into the database. */
    private final TurretStorage oldFile;
    private StorageService storage;
    private TurretStore store;
    private StorageSettings storageSettings;
    private final TurretService service;
    private final Menus menus;
    private final RuleBook rules;
    private final AmmoService ammo;
    private Map<String, AmmoRules> droneAmmo = Map.of();
    private final UpgradeService upgrades;
    private final TurretDisplays displays;
    private final TargetSelector selector;
    private final SiegeAttack siege;
    private final FreezeAttack freeze;
    private final AntiAirAttack antiAir;
    private final AirThreats threats = new AirThreats();
    private final Airborne airborne;
    private final HealingAttack healing;
    private final HealBeams healBeams;
    private final CriticalHits critical;
    private final ArmorRules armor;
    private final HitEffects hitEffects;
    private final KillDrops killDrops;
    private final TurretHealth health;
    private final DamageNumbers numbers;
    private final TurretHeads heads;
    private final RepairService repair;
    private MoneyConfig money = MoneyConfig.DEFAULT;

    private Settings settings;
    private Languages languages;
    private TurretTicker ticker;
    private Runnable stopTicker = () -> { };
    private Runnable stopAir = () -> { };
    private Runnable stopAutosave = () -> { };
    private Runnable stopDisplays = () -> { };
    private Runnable stopUpkeep = () -> { };
    private Runnable stopHeads = () -> { };
    private Runnable stopBeams = () -> { };
    private Runnable stopStorage = () -> { };
    private List<String> problems = List.of();
    private volatile List<String> reloadErrors = List.of();
    /**
     * Told after every start or reload put the files in use (config.yml and the problems list to add to). The drone part
     * reads its settings and types here.
     */
    public final List<java.util.function.BiConsumer<YamlConfiguration, List<String>>> loadListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * A part of the plugin with files of its own (the guns' {@code guns/} folder). It reads and checks them together
     * with every other file; what it read is put in use only when the whole start or reload is accepted, so a broken
     * file leaves the part's settings in use as they were, like any other file.
     */
    public interface ExtraFiles {
        /**
         * Reads and checks the part's files (problems and errors go to {@code found}) without changing anything in use.
         * Returns what puts the result in use; it runs only if the reload is accepted.
         */
        Runnable read(FileAccess files, YamlConfiguration config, AmmoCatalog ammo, ConfigProblems found) throws IOException;
    }

    /** What an {@link ExtraFiles} may use to read its files. */
    public interface FileAccess {
        /** The data folder. */
        Path dataFolder();

        /** The .yml files of a folder of the data folder, by file name, in name order. */
        Map<String, YamlConfiguration> folder(String folder, List<String> found) throws IOException;

        /** Writes each bundled file of a folder once (one the owner deleted is not written again; data/&lt;marker&gt; remembers). */
        void offerBundled(String folder, List<String> bundledFiles, String markerName, List<String> found) throws IOException;

        /** A file packed in the jar, or null. */
        YamlConfiguration bundled(String path);

        /** The pending unit catalog read during this load, or {@link UnitCatalog#EMPTY}. */
        default UnitCatalog unitCatalog() { return UnitCatalog.EMPTY; }
    }

    /** Parts with files of their own, in the order they were added. */
    public final List<ExtraFiles> extraFiles = new java.util.concurrent.CopyOnWriteArrayList<>();

    private final FileAccess fileAccess = new FileAccess() {
        public Path dataFolder() { return platform.dataFolder(); }
        public Map<String, YamlConfiguration> folder(String folder, List<String> found) throws IOException { return readFolder(folder, found); }
        public void offerBundled(String folder, List<String> files, String marker, List<String> found) throws IOException {
            TurretsCore.this.offerBundled(folder, files, marker, found);
        }
        public YamlConfiguration bundled(String path) { return TurretsCore.this.bundled(path); }
    };

    public TurretsCore(Platform platform, RandomGenerator random) {
        this(platform, random, new GameClock(), true);
    }

    /**
     * @param clock     the plugin's one clock
     * @param ownsClock true if the turret loop moves the clock on itself (the turret part running alone, as in tests);
     *                  false when the plugin core moves it once per tick
     */
    public TurretsCore(Platform platform, RandomGenerator random, GameClock clock, boolean ownsClock) {
        this.clock = clock;
        this.ownsClock = ownsClock;
        this.platform = platform;
        this.random = random;
        this.protection = tw.sunlittown.ironroost.hooks.ProtectionHooks.none(platform.logger());
        this.oldFile = new TurretStorage(platform.dataFolder().resolve("data").resolve("turrets.yml"), platform.logger());
        this.service = new TurretService(platform, turrets, types, this::requestSave);
        service.placementRules.add(new PlacementRule() {
            public String id() { return "storage"; }
            public Denial check(org.bukkit.entity.Player p, TurretType type, tw.sunlittown.turrets.model.BlockPos pos) {
                return storage != null && storage.backedUp() ? new Denial("place.storage-busy") : null;
            }
        });
        this.menus = new Menus(platform, types);
        // a turret that leaves the list (removed, broken, destroyed…) loses its lock and timers, and its shells in the
        // air land without effect
        service.forgetListeners.add(t -> {
            if (ticker != null) {
                ticker.forget(t);
            } else {
                runtimes.forget(t.id());
            }
        });
        tw.sunlittown.ironroost.target.WorldView view = TargetSelector.view(platform.worlds());
        BuiltinFilters.registerAll(filters, view);
        this.airborne = new Airborne(platform.worlds()::clearBelow);
        filters.register(BuiltinFilters.simple("airborne", 15, c -> !c.shooter().targeting().airborneOnly()
                || airborne.is(c.candidate(), clock.now())));
        filters.register(BuiltinFilters.simple("aim-angle", 16, c -> c.phase() == tw.sunlittown.ironroost.target.Phase.IMPACT
                || !(c.shooter() instanceof tw.sunlittown.turrets.combat.TurretShooter s) || s.reaches(c.origin(), c.candidate())));
        tw.sunlittown.ironroost.hooks.ProtectionFilters.register(filters, () -> protection);
        this.selector = new TargetSelector(view, new tw.sunlittown.ironroost.target.TargetPolicy(filters));
        Friends friends = new Friends((owner, other) -> protection.relation(owner, other), platform.actions()::isTamedBy);
        this.friends = friends;
        weapons.registerBehavior(new BurstAttack());
        this.siege = new SiegeAttack(platform.worlds(), platform.visuals(), selector, friends, clock::now);
        weapons.registerBehavior(siege);
        this.freeze = new FreezeAttack(platform.worlds(), platform.visuals(), selector, platform.actions());
        weapons.registerBehavior(freeze);
        threats.add(siege::each);
        threats.add(platform.worlds()::airThreats);
        this.antiAir = new AntiAirAttack(platform.worlds(), platform.visuals(), selector, friends, threats, clock::now);
        weapons.registerBehavior(antiAir);
        service.forgetListeners.add(t -> antiAir.forget(t.id()));
        this.healBeams = new HealBeams(platform.visuals(), platform.actions());
        this.healing = new HealingAttack(platform.worlds(), platform.actions(), friends, healBeams);
        service.forgetListeners.add(t -> healBeams.forget(t.id()));
        weapons.registerBehavior(healing);
        tw.sunlittown.ironroost.drone.weapon.DroneWeapons.registerAll(weapons, healBeams);
        DefaultButtons.registerAll(menus, service, healing, () -> protection.hasTowns());
        this.rules = new RuleBook(platform, turrets, types, service);
        rules.register(filters, hooks);
        RuleButtons.registerAll(menus, service, rules, platform);
        this.ammo = new AmmoService(platform, types, service, this::lang);
        ammo.register(hooks);
        antiAir.ammo((t, type) -> ammo.usesAmmo(t, type)
                ? tw.sunlittown.ironroost.ammo.AmmoLedger.affordableShots(t.ammoAccount(), ammo.rules(type), ammo.catalog())
                : Long.MAX_VALUE);
        AmmoButtons.registerAll(menus, service, ammo, platform);
        this.upgrades = new UpgradeService(platform, types, service, this::lang);
        upgrades.registerCostKind(ItemCost.kind(platform, service, ammo));
        upgrades.registerCostKind(MoneyCost.kind(platform, this::money, this::lang));
        UpgradeButtons.registerAll(menus, service, upgrades, ammo);
        this.health = new TurretHealth(platform, turrets, types, service, rules, this::lang, random);
        // a turret with no health left doesn't fire (plan 5.2 step 1); one at 0 that wasn't destroyed only happens
        // when an admin sets it there, and it fires again once repaired
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "health"; }
            public boolean canFire(Turret t, TurretType type) {
                return !health.enabled(type) || health.current(t, type) > 0;
            }
        });
        this.repair = new RepairService(platform, types, service, health, this::money, this::lang);
        RepairButtons.registerAll(menus, service, repair, health, platform);
        this.displays = new TurretDisplays(platform, turrets, types, service, ammo, health, this::lang);
        // the order matters: a critical hit is worked out before armour takes its share
        this.critical = new CriticalHits(platform.visuals());
        critical.register(hooks);
        this.armor = new ArmorRules(platform.actions());
        armor.register(hooks);
        this.killDrops = new KillDrops(platform, types);
        killDrops.register(hooks);
        this.hitEffects = new HitEffects(platform);
        hitEffects.register(hooks);
        this.numbers = new DamageNumbers(platform, this::lang);
        numbers.register(hooks, health);
        this.heads = new TurretHeads(platform, turrets, types, service);
        this.handOvers = new HeldHandOvers(platform);
        heads.register(hooks);
        heads.follow((t, preferred) -> {
            var rt = t.settings().enabled() ? runtimes.find(t.id()) : null;
            return rt == null ? null : preferred != null && rt.lock().holds(preferred) ? preferred : rt.lock().first();
        });
        heads.tubes(antiAir::loaded);
        displays.large(heads::isLarge);
        numbers.turretHeight(t -> heads.isLarge(types.get(t.typeId())) ? 1.1 + TurretDisplays.raise(types.get(t.typeId())) : 1.3);
        service.placementRules.add(new PlacementRule() {
            public String id() { return "room-above"; }
            public Denial check(org.bukkit.entity.Player p, TurretType type, tw.sunlittown.turrets.model.BlockPos pos) {
                return heads.isLarge(type) && !platform.worlds().isOpen(new tw.sunlittown.turrets.model.BlockPos(
                        pos.world(), pos.x(), pos.y() + 1, pos.z())) ? new Denial("place.no-room") : null;
            }
        });
    }

    // ------------------------------------------------------------------ getters for features and tests

    public Platform platform() { return platform; }
    public TurretRegistry turrets() { return turrets; }
    public TypeRegistry types() { return types; }
    /** Who counts as a unit's friend (owner, trusted, town, allies, pets): shared by turrets and drones. */
    public Friends friends() { return friends; }
    /** The weapon behaviors and the weapons read from weapons/. */
    public WeaponRegistry weapons() { return weapons; }
    /** The weapons and unit types (turrets and drones) in use, with every level's numbers worked out. */
    public UnitCatalog catalog() { return catalog; }
    public FilterChain filters() { return filters; }
    /** The plugin's one clock. */
    public GameClock clock() { return clock; }
    /** Every turret's timers and lock. */
    public RuntimeTable runtimes() { return runtimes; }
    /** The installed protection plugins (WorldGuard, Towny, Lands, GriefPrevention) and their settings in use. */
    public tw.sunlittown.ironroost.hooks.ProtectionHooks protection() { return protection; }
    /** Finds targets for turrets (the shared target rules). */
    public TargetSelector selector() { return selector; }
    public CombatHooks hooks() { return hooks; }
    public TurretService service() { return service; }
    public Menus menus() { return menus; }
    public RuleBook rules() { return rules; }
    public AmmoService ammo() { return ammo; }

    /** Each drone type's ammo rules (read from drones/ against ammo.yml). */
    public Map<String, AmmoRules> droneAmmo() { return droneAmmo; }
    public UpgradeService upgrades() { return upgrades; }
    public TurretDisplays displays() { return displays; }
    public TurretHealth health() { return health; }
    public CriticalHits critical() { return critical; }
    public ArmorRules armor() { return armor; }
    public HitEffects hitEffects() { return hitEffects; }
    public KillDrops killDrops() { return killDrops; }
    public DamageNumbers numbers() { return numbers; }
    public TurretHeads heads() { return heads; }
    public RepairService repair() { return repair; }
    public MoneyConfig money() { return money; }
    public SiegeAttack siege() { return siege; }
    public FreezeAttack freeze() { return freeze; }
    public AntiAirAttack antiAir() { return antiAir; }
    /** What anti-air guns can shoot down; other parts of the plugin add theirs. */
    public AirThreats threats() { return threats; }
    public HealingAttack healing() { return healing; }
    public HealBeams healBeams() { return healBeams; }
    public Settings settings() { return settings; }
    /** The default language (for texts that have no particular reader); {@link Lang#send} picks each reader's own. */
    public Lang lang() { return languages.lang(); }
    public TurretTicker ticker() { return ticker; }
    /** The database (null before start and after stop). */
    public StorageService storage() { return storage; }
    /** Saves this server's turrets to the database (null before start and after stop). */
    public TurretStore store() { return store; }
    /** The storage settings in use (read at start; a reload doesn't change them). */
    public StorageSettings storageSettings() { return storageSettings; }
    /** The problems found in the files at the last start or reload. */
    public List<String> problems() { return problems; }

    // ------------------------------------------------------------------ life cycle

    /**
     * Reads the files, opens the database and places the stored turrets. Throws {@link IllegalStateException} (with a
     * message for the server owner) when the storage settings are wrong or the database can't be used: the plugin then
     * stays off rather than run without its data.
     */
    public void start() {
        Loaded files = readFiles();
        apply(files);
        if (files.storageProblems().hasErrors()) {
            throw new IllegalStateException("Ironroost-Arsenal did not start because of the storage settings in config.yml: "
                    + String.join(" / ", files.storageProblems().errors()));
        }
        storageSettings = files.storage();
        try {
            storage = StorageService.open(storageSettings, platform.dataFolder(), platform.pluginVersion(), platform::async,
                    platform::sync, platform::nowMillis, platform.logger());
        } catch (StorageException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        try {
            startWithStorage(files);
        } catch (RuntimeException | Error e) {
            abortStart();
            throw e;
        }
    }

    private void startWithStorage(Loaded files) {
        store = new TurretStore(storage, platform::sync, platform.logger());
        store.onReloaded(this::reloadedFromDatabase);
        service.waitingForDatabase = id -> store != null && store.rereading(id);
        ammo.setBarrier(new AmmoService.SaveBarrier() {
            public boolean failing(java.util.UUID unitId) {
                StorageService s = storage;
                return s != null && !s.closed() && (s.queue().failing() || s.queue().heldBack(TurretStore.KEY_PREFIX + unitId));
            }

            public boolean rereading(java.util.UUID unitId) {
                TurretStore st = store;
                return st != null && st.rereading(unitId);
            }

            public boolean refusedSinceRemoval(java.util.UUID unitId) {
                TurretStore st = store;
                return st != null && st.refusedSinceRemoval(unitId);
            }

            public java.util.Map<String, Long> roundsSeen(java.util.UUID unitId) {
                TurretStore st = store;
                return st == null ? null : st.roundsSeen(unitId);
            }

            public void saveThen(java.util.UUID unitId, java.util.UUID receiver, Runnable then, Runnable refused) {
                saveUnitThen(unitId, receiver, then, refused);
            }
        });
        List<String> loadProblems = new ArrayList<>();
        List<Turret> loaded;
        try {
            reconcileAmmoRates();
            importOldFile(loadProblems);
            loaded = store.load(loadProblems);
        } catch (StorageException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        for (Turret t : loaded) {
            turrets.add(t);
            TurretType type = types.get(t.typeId());
            if (type != null && t.level() > type.maxLevel()) {
                t.setLevel(type.maxLevel()); // the type has fewer levels than when it was saved
            }
            if (type == null) {
                loadProblems.add("Turret " + t.shortId() + ": type '" + t.typeId() + "' doesn't exist; the turret is switched off (its data is kept)");
            }
        }
        turrets.clearDirty();
        List<String> all = new ArrayList<>(problems);
        all.addAll(files.storageProblems());
        all.addAll(loadProblems);
        problems = List.copyOf(all);
        reportProblems();
        startTasks();
        ticker.staggerFirstScans();
        stopStorage = platform.repeat(storage::tick, 5);
        platform.logger().info("Ironroost-Arsenal started: " + types.ids().size() + " turret types, " + turrets.size()
                + " turrets placed; data in " + storage.database().description()
                + (storage.shared() ? " shared as server '" + storage.serverId() + "'" : "") + ".");
    }

    /**
     * Ironroost-Arsenal 0.1 to 0.3 kept turrets in data/turrets.yml. If that file is still there, its turrets go into the
     * database once and the file is renamed turrets.yml.imported (kept, not deleted). A file that can't be read is
     * left as it is and reported.
     */
    private void importOldFile(List<String> found) throws StorageException {
        Path file = oldFile.file();
        if (!Files.exists(file)) {
            return;
        }
        List<String> fileProblems = new ArrayList<>();
        List<Turret> old = oldFile.load(fileProblems);
        found.addAll(fileProblems);
        if (old == null) {
            found.add("data/turrets.yml (from an older Ironroost-Arsenal) can't be read, so its turrets were not moved into the database."
                    + " The file is left as it is; fix it and restart to move them.");
            return;
        }
        TurretStore.Imported result = store.importTurrets(old, found);
        if (result.refused() > 0) {
            found.add("data/turrets.yml: " + result.refused() + " turret(s) could not be moved into the database (see above); "
                    + result.added() + " were. The file is left as it is, so the next start tries the rest again (turrets"
                    + " already moved are not added twice).");
            return;
        }
        try {
            Files.move(file, file.resolveSibling("turrets.yml.imported"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            found.add("data/turrets.yml could not be renamed after moving its turrets into the database: " + e.getMessage()
                    + ". Rename or remove it by hand (its turrets are in the database now).");
        }
        platform.logger().info("Moved " + result.added() + " turret(s) from data/turrets.yml into the database ("
                + storage.database().description() + "); the old file is kept as data/turrets.yml.imported.");
    }

    /** A turret was read again after the database refused a save: take the database's version. */
    private void reloadedFromDatabase(java.util.UUID id, UnitRecord record) {
        Turret t = turrets.byId(id);
        if (t == null) {
            return;
        }
        if (record == null || !TurretRecords.apply(record, t)) {
            store.forget(id);
            service.forget(t);
        }
    }

    /**
     * Reads every file again. Placed turrets stay. The new files are read and checked in full first; only when
     * nothing in them is an error (a file that can't be read or is skipped, a weapon that isn't there …) are
     * they put in use, all in one step. Otherwise the settings in use stay as they were, turrets keep firing,
     * and the returned problems say what to fix.
     */
    public List<String> reload() {
        Loaded next = readFiles();
        kindsKeepTheirWorth(ammo.catalog(), next.ammoCatalog(), next.problems());
        if (next.problems().hasErrors()) {
            reloadErrors = next.problems().errors();
            List<String> p = new ArrayList<>(next.problems());
            p.add("Reload refused: " + reloadErrors.size() + " problem(s) above must be fixed first. Nothing was"
                    + " changed: the settings in use before stay and turrets keep working. Fix them and run /ars reload again.");
            problems = List.copyOf(p);
            reportProblems();
            return problems;
        }
        reloadErrors = List.of();
        if (storageSettings != null && !next.storage().equals(storageSettings)) {
            next.problems().add("config.yml storage: changes to the storage settings take effect after a restart (a reload"
                    + " never switches databases; to move the data to another database, use /ars migrate-storage)");
        }
        for (String p : next.storageProblems()) {
            next.problems().add(p + " (storage settings are only used at start)");
        }
        stopTasks();
        try {
            apply(next);
        } finally {
            // whatever happens while putting the new settings in use, turrets must not be left without their loop
            startTasks();
        }
        for (Turret t : turrets.all()) {
            if (types.get(t.typeId()) == null) {
                List<String> p = new ArrayList<>(problems);
                p.add("Turret " + t.shortId() + ": type '" + t.typeId() + "' doesn't exist; the turret is switched off (its data is kept)");
                problems = List.copyOf(p);
            }
        }
        if (storage != null) {
            storage.refreshFingerprint();
        }
        reportProblems();
        return problems;
    }

    /**
     * Plan section 4.2: a reload may not change what an ammo kind already in use is: its rounds per item, its item or
     * whether it is the special item. Units keep rounds by kind, and whole items of the kind come out, so lowering
     * {@code rounds} from 32 to 1 would let 2 shells put in come out as 63 (and raising it would swallow what was
     * put in); changing the item would turn arrows put in into something else. Adding and removing kinds is fine.
     */
    static void kindsKeepTheirWorth(AmmoCatalog now, AmmoCatalog next, List<String> problems) {
        if (now == null || next == null) {
            return;
        }
        for (tw.sunlittown.ironroost.ammo.AmmoItem was : now.items().values()) {
            tw.sunlittown.ironroost.ammo.AmmoItem is = next.get(was.id());
            if (is == null) {
                continue;
            }
            String what = was.rounds() != is.rounds() ? "rounds"
                    : !was.material().equals(is.material()) ? "material"
                    : was.custom() != is.custom() ? "custom" : null;
            if (what != null) {
                Object value = what.equals("rounds") ? is.rounds() : what.equals("material") ? is.material() : is.custom();
                tw.sunlittown.ironroost.config.ConfigProblems.error(problems, tw.sunlittown.ironroost.config.ConfigProblems.format(
                        AmmoCatalog.FILE, "items." + was.id() + "." + what, value,
                        "can't change by a reload: the rounds of '" + was.id() + "' already in turrets and drones would be"
                                + " worth other items when taken out. Add a new kind with its own code instead (and swap it in"
                                + " the units' ammo.items), or put the old value back"));
            }
        }
    }

    /**
     * The errors that made the last {@code reload()} refuse the new files, or none when it put them in use (or
     * there was no reload yet).
     */
    public List<String> reloadErrors() { return reloadErrors; }

    /**
     * Undoes a start that failed, here or in a later part of the plugin: stops the loops and closes the database. The
     * turrets in memory aren't written, since they may be only partly read.
     */
    public void abortStart() {
        stopTasks();
        stopStorage.run();
        stopStorage = () -> { };
        displays.clear();
        heads.clear();
        if (storage != null) {
            storage.close();
            storage = null;
        }
        store = null;
    }

    /** Stops the loops, writes every change still waiting to the database and closes it. */
    public void stop() {
        stopTasks();
        stopStorage.run();
        stopStorage = () -> { };
        displays.clear();
        heads.clear();
        if (storage != null) {
            store.capture(turrets.all());
            turrets.clearDirty();
            storage.close();
            storage = null;
        }
        // after the last writes went to the database (or to data/pending-writes.dat): hand over what still waits
        handOvers.finish(platform.logger());
    }

    private void startTasks() {
        // the loop runs every tick on the plugin's one clock; each turret's timers and lock live in the runtime table,
        // which a new loop (after /ars reload) keeps, so cooldowns carry on and nobody gets an extra shot
        ticker = new TurretTicker(platform, turrets, types, weapons, selector, hooks, random,
                settings.scanIntervalTicks(), settings.idleScanIntervalTicks(), settings.removeWhenBlockMissing(),
                this::blockMissing, clock, ownsClock, runtimes);
        stopHeads = platform.repeat(heads::tick, 1); // before the ticker: a shot's kick counts from the next tick
        stopTicker = platform.repeat(ticker, 1);
        stopBeams = platform.repeat(healBeams::tick, 1);
        stopAir = platform.repeat(() -> {
            airborne.tick(clock.now());
            antiAir.tick(turrets::byId, types::get);
        }, 1);
        stopAutosave = platform.repeat(() -> {
            rules.tidy();
            if (turrets.isDirty()) {
                requestSave();
            }
        }, settings.autosaveSeconds() * 20L);
        stopDisplays = platform.repeat(displays, displays.config().updateIntervalTicks());
        stopUpkeep = platform.repeat(this::upkeep, 20);
    }

    /** Once a second: turrets heal, heads stay in place, old kill notes are dropped. */
    private void upkeep() {
        try {
            health.regenerate();
            heads.upkeep();
            for (Turret t : turrets.all()) {
                if (platform.worlds().isLoaded(t.pos())) {
                    platform.visuals().tidy(t.id(), t.pos());
                }
            }
            handOvers.tick();
            ammo.tellWaitingOwners(turrets.all());
            killDrops.tidy();
            runtimes.retain(turrets.all().stream().map(Turret::id).toList());
        } catch (RuntimeException e) {
            platform.logger().warning("Error in the per-second turret upkeep: " + e);
        }
    }

    private void stopTasks() {
        antiAir.clear();
        stopTicker.run();
        stopAir.run();
        stopAutosave.run();
        stopDisplays.run();
        stopUpkeep.run();
        stopHeads.run();
        stopBeams.run();
    }

    private void blockMissing(Turret t) {
        if (TurretService.blockWasGone(t) && !settings.removeWhenBlockMissing()) {
            platform.logger().warning("The block of turret " + t.shortId() + " (" + t.pos() + ") is gone. The turret is kept"
                    + " (remove-when-block-missing: false) but never fires again, even if the block is put back, and gives"
                    + " nothing back when it is taken down. An admin can remove it with /ars turret remove " + t.shortId() + ".");
            requestSave();
            return;
        }
        platform.logger().info("The block of turret " + t.shortId() + " (" + t.pos() + ") is gone; the turret was removed.");
        service.forget(t);
    }

    /**
     * The write barrier of plan section 4.4: queues every change now, writes the queue on another thread, then runs
     * {@code then} on the main thread once the unit's write has reached the database (see {@link HeldHandOvers}),
     * or {@code refused} when the database refused it. Used before items leave a turret.
     */
    void saveUnitThen(java.util.UUID unitId, java.util.UUID receiver, Runnable then, Runnable refused) {
        StorageService s = storage;
        TurretStore st = store;
        if (s == null || s.closed() || st == null) {
            then.run();
            return;
        }
        // the database refusing the write (a newer version there) is counted when it happens, off the main thread,
        // so it is seen here even when the server is stopping and the reload never runs
        long before = st.refusals(unitId);
        requestSave();
        handOvers.hold(s.queue(), TurretStore.KEY_PREFIX + unitId, receiver, outcome -> {
            boolean saved = outcome == WriteQueue.Outcome.SAVED && st.refusals(unitId) == before;
            (saved ? then : refused).run();
        }, () -> {
            Player waiting = receiver == null ? null : platform.player(receiver);
            if (waiting != null) {
                lang().send(waiting, "ammo.waiting-save");
            }
        });
    }

    /** Items waiting for their write before they are handed over. */
    private final HeldHandOvers handOvers;

    /** Saves every turret that changed (and every removal) soon, off the main thread. */
    public void requestSave() {
        if (storage == null || storage.closed()) {
            return;
        }
        store.capture(turrets.all());
        turrets.clearDirty();
    }

    private void reportProblems() {
        for (String p : problems) {
            platform.logger().warning(p);
        }
    }

    // ------------------------------------------------------------------ files

    /** Everything read from the files, checked, and not in use yet. */
    private record Loaded(YamlConfiguration config, Settings settings, Languages languages, YamlConfiguration menus,
                          Map<String, WeaponDef> weapons, Map<String, TurretType> types, Map<String, UnitTypeDef> drones,
                          ConfigProblems problems, StorageSettings storage, ConfigProblems storageProblems,
                          AmmoConfig ammoConfig, AmmoCatalog ammoCatalog, Map<String, AmmoRules> turretAmmo,
                          Map<String, AmmoRules> droneAmmo, List<Runnable> extras) {
    }

    /**
     * Reads and checks every file without changing anything in use. Missing files are written from the bundled
     * ones, files are brought up to the current layout (see {@link ConfigUpgrader}) and new settings added to
     * them; that is the only thing written.
     */
    /**
     * Before any unit is loaded: if ammo.yml's rounds per item changed since the last start, the rounds already
     * stored are changed to be worth the same number of items (AmmoRates), and the server owner is told once.
     */
    private void reconcileAmmoRates() throws StorageException {
        java.util.Map<String, tw.sunlittown.ironroost.store.AmmoRates.Rate> rates = new java.util.LinkedHashMap<>();
        ammo.catalog().items().forEach((id, item) -> rates.put(id, new tw.sunlittown.ironroost.store.AmmoRates.Rate(item.rounds(), item.material())));
        List<tw.sunlittown.ironroost.store.AmmoRates.Change> changes;
        try {
            changes = storage.reconcileAmmoRates(rates);
        } catch (java.sql.SQLException e) {
            throw new StorageException("Checking ammo.yml against the stored ammo failed: " + e.getMessage(), e);
        }
        for (var ch : changes) {
            if (ch.before().rounds() != ch.now().rounds()) {
                platform.logger().warning("ammo.yml: '" + ch.source() + "' is now " + ch.now().rounds() + " rounds per item (was "
                        + ch.before().rounds() + "). The " + ch.source() + " rounds already loaded in " + ch.balances()
                        + " turrets and drones were changed to be worth the same number of items.");
            }
            if (!ch.before().material().equals(ch.now().material())) {
                platform.logger().warning("ammo.yml: '" + ch.source() + "' is now made of " + ch.now().material() + " (was "
                        + ch.before().material() + "); " + ch.source() + " rounds already loaded come out as " + ch.now().material() + ".");
            }
        }
    }

    private Loaded readFiles() {
        ConfigProblems found = new ConfigProblems();
        Path dir = platform.dataFolder();
        YamlConfiguration config = new YamlConfiguration();
        Settings readSettings = null;
        Languages readLanguages = null;
        YamlConfiguration menuYaml = new YamlConfiguration();
        Map<String, WeaponDef> readWeapons = Map.of();
        Map<String, TurretType> readTypes = Map.of();
        Map<String, UnitTypeDef> readDrones = Map.of();
        ConfigProblems storageFound = new ConfigProblems();
        StorageSettings readStorage = StorageSettings.DEFAULTS;
        AmmoConfig readAmmoConfig = null;
        AmmoCatalog readCatalog = null;
        Map<String, AmmoRules> readTurretAmmo = Map.of();
        Map<String, AmmoRules> readDroneAmmo = Map.of();
        List<Runnable> readExtras = new ArrayList<>();
        try {
            Files.createDirectories(dir);
            config = loadMerged("config.yml", found);
            readSettings = Settings.read(config, found);
            readStorage = StorageSettings.read(config.getConfigurationSection("storage"), storageFound);
            readLanguages = loadLanguages(config, found);
            menuYaml = loadMerged("menus.yml", found);

            offerBundled("weapons", BUNDLED_WEAPONS, "bundled-weapons.txt", found);
            offerBundled("turrets", BUNDLED_TURRETS, "bundled-turrets.txt", found);
            offerBundled("drones", BUNDLED_DRONES, "bundled-drones.txt", found);
            ConfigurationSection globals = config.getConfigurationSection("unit-defaults");
            if (globals != null) {
                StatLayers.base(List.of(new StatLayers.Layer(globals, "config.yml unit-defaults")), found);
            }
            readWeapons = new WeaponLoader(weapons).load(readFolder("weapons", found), found);
            Map<String, WeaponDef> w = readWeapons;
            Map<String, YamlConfiguration> turretFiles = readFolder("turrets", found);
            for (Map.Entry<String, YamlConfiguration> e : turretFiles.entrySet()) {
                YamlConfiguration jar = BUNDLED_TURRETS.contains(e.getKey()) ? bundled("turrets/" + e.getKey()) : null;
                if (TurretFiles.upgrade(e.getKey(), e.getValue(), jar, found)) {
                    TurretFiles.save(dir, e.getKey(), e.getValue(), found);
                }
            }
            readTypes = new TypeLoader(platform::isPlaceableBlock, w::get, weapons::behavior, globals)
                    .load(turretFiles, readSettings.targeting(), found);
            if (readTypes.isEmpty()) {
                found.add("turrets/ has no usable turret type");
            }
            readDrones = new DroneTypeLoader(w::get, weapons::behavior).load(readFolder("drones", found), globals, found);
            noteOldDroneFiles(readDrones, found);

            // ammo: the kinds of ammo.yml, then every unit type's rules checked against them (an unknown kind is an
            // error that refuses the reload, never a reason to take every kind)
            readAmmoConfig = AmmoConfig.read(config, found);
            readCatalog = AmmoCatalog.read(loadMerged(AmmoCatalog.FILE, found), platform.inventories()::isItem, found);
            readTurretAmmo = AmmoService.readRules(readCatalog, readTypes.values(), readAmmoConfig.defaultCapacity(), found);
            Map<String, AmmoRules> droneAmmo = new LinkedHashMap<>();
            for (UnitTypeDef d : readDrones.values()) {
                droneAmmo.put(d.id(), readCatalog.rules(d.settings().getConfigurationSection("ammo"), d.file(), found));
            }
            readDroneAmmo = droneAmmo;
            List<UnitTypeDef> pendingUnits = new ArrayList<>(readDrones.values());
            for (TurretType t : readTypes.values()) {
                pendingUnits.add(t.unitType());
            }
            UnitCatalog pendingCatalog = new UnitCatalog(catalog.version() + 1, readWeapons, pendingUnits);
            FileAccess loadAccess = new FileAccess() {
                public Path dataFolder() { return fileAccess.dataFolder(); }
                public Map<String, YamlConfiguration> folder(String folder, List<String> f) throws IOException { return fileAccess.folder(folder, f); }
                public void offerBundled(String folder, List<String> fs, String marker, List<String> f) throws IOException { fileAccess.offerBundled(folder, fs, marker, f); }
                public YamlConfiguration bundled(String path) { return fileAccess.bundled(path); }
                public UnitCatalog unitCatalog() { return pendingCatalog; }
            };
            for (ExtraFiles extra : extraFiles) {
                readExtras.add(extra.read(loadAccess, config, readCatalog, found));
            }
        } catch (IOException e) {
            ConfigProblems.error(found, "Reading the settings failed: " + e.getMessage());
        }
        if (readSettings == null) {
            readSettings = settings != null ? settings : Settings.read(new YamlConfiguration(), found);
        }
        if (readLanguages == null) {
            readLanguages = languages != null ? languages : bundledLanguagesOnly(found);
        }
        if (readAmmoConfig == null) {
            readAmmoConfig = ammo.config() != null ? ammo.config() : AmmoConfig.read(new YamlConfiguration(), found);
        }
        if (readCatalog == null) {
            readCatalog = ammo.catalog();
        }
        return new Loaded(config, readSettings, readLanguages, menuYaml, readWeapons, readTypes, readDrones, found, readStorage,
                storageFound, readAmmoConfig, readCatalog, readTurretAmmo, readDroneAmmo, readExtras);
    }

    /** Puts what {@link #readFiles} read in use. */
    private void apply(Loaded l) {
        ConfigProblems found = l.problems();
        settings = l.settings();
        service.setSettings(settings);
        selector.setMaxExpensiveChecks(settings.maxSightChecksPerScan());
        languages = l.languages();
        menus.configure(l.menus(), languages, found);
        weapons.replaceWeapons(l.weapons());
        types.replaceAll(l.types());
        List<UnitTypeDef> units = new ArrayList<>(l.drones().values());
        for (TurretType t : l.types().values()) {
            units.add(t.unitType());
        }
        catalog = new UnitCatalog(catalog.version() + 1, l.weapons(), units);
        rules.load(l.config(), types.all(), found);
        protection = new tw.sunlittown.ironroost.hooks.ProtectionHooks(tw.sunlittown.turrets.platform.BridgeHooks.of(platform),
                rules.config().protection(), platform::worldPvp, platform.logger(), platform::nowMillis);
        ammo.load(l.ammoConfig(), l.ammoCatalog(), l.turretAmmo());
        droneAmmo = l.droneAmmo();
        loadFeatures(l.config(), found);
        for (Runnable extra : l.extras()) {
            extra.run();
        }
        problems = List.copyOf(found);
    }

    /** The .yml files of a folder in the data folder, by file name, in name order (none if there's no folder). */
    private Map<String, YamlConfiguration> readFolder(String folder, List<String> found) throws IOException {
        Map<String, YamlConfiguration> out = new LinkedHashMap<>();
        Path d = platform.dataFolder().resolve(folder);
        if (Files.isDirectory(d)) {
            try (Stream<Path> files = Files.list(d)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                    out.put(f.getFileName().toString(), read(f, found));
                }
            }
        }
        return out;
    }

    /**
     * Reads the lang/*.yml files for the language config.yml chooses. The bundled languages are written to
     * lang/ when missing and get new keys added; any other file there is a language the server owner added.
     */
    private Languages loadLanguages(YamlConfiguration config, List<String> found) throws IOException {
        Path langDir = platform.dataFolder().resolve("lang");
        for (String code : BUNDLED_LANGS) {
            copyIfMissing("lang/" + code + ".yml");
        }
        Map<String, YamlConfiguration> bundled = new LinkedHashMap<>();
        for (String code : BUNDLED_LANGS) {
            bundled.put(code, bundled("lang/" + code + ".yml"));
        }
        Map<String, YamlConfiguration> files = new LinkedHashMap<>();
        if (Files.isDirectory(langDir)) {
            try (Stream<Path> list = Files.list(langDir)) {
                for (Path f : list.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                    String code = Languages.normalize(f.getFileName().toString().replaceFirst("\\.yml$", ""));
                    YamlConfiguration y = read(f, found);
                    addMissing(y, bundled.get(code), f, found);
                    files.put(code, y);
                }
            }
        }
        return new Languages(files, bundled, Languages.chosen(config), found);
    }

    private Languages bundledLanguagesOnly(List<String> found) {
        Map<String, YamlConfiguration> bundled = new LinkedHashMap<>();
        for (String code : BUNDLED_LANGS) {
            YamlConfiguration b = bundled("lang/" + code + ".yml");
            bundled.put(code, b == null ? new YamlConfiguration() : b);
        }
        return new Languages(Map.of(), bundled, Languages.FALLBACK, found);
    }

    /** Ammo, upgrades and the floating text (read after the types, which they look at). */
    private void loadFeatures(YamlConfiguration config, List<String> found) {
        money = MoneyConfig.read(config, found);
        upgrades.load(config, types.all(), found);
        displays.load(config, found);
        siege.load(types.all(), found);
        freeze.load(types.all(), found);
        antiAir.load(types.all(), found);
        healing.load(types.all(), found);
        health.load(config, types.all(), found);
        critical.load(config, types.all(), found);
        armor.load(config, types.all(), found);
        hitEffects.load(config, types.all(), found);
        killDrops.load(config, types.all(), found);
        numbers.load(config, found);
        heads.load(config, types.all(), found);
        repair.load(config, types.all(), found);
        checkMoney(found);
        service.setLanguages(languages);
        service.itemLore = this::turretDescription;
        for (var l : loadListeners) {
            l.accept(config, found);
        }
    }

    /** Full description of a turret type at {@code level} (used on items and in the shop). */
    public List<net.kyori.adventure.text.Component> turretDescription(TurretType type, int level) {
        Lang l = lang();
        return tw.sunlittown.ironroost.text.UnitDescriptions.turret(type, level, ammo.rules(type), ammo.catalog(), l,
                id -> {
                    var k = ammo.catalog().get(id);
                    return k == null ? net.kyori.adventure.text.Component.text(id) : ammo.name(k, l);
                });
    }

    /** Warns when something costs money but there's no way to pay it (the menus say so too). */
    private void checkMoney(List<String> found) {
        boolean upgradesNeedMoney = upgrades.uses(MoneyCost.class);
        boolean repairsNeedMoney = repair.anyUsesMoney();
        if (!upgradesNeedMoney && !repairsNeedMoney) {
            return;
        }
        String what = upgradesNeedMoney && repairsNeedMoney ? "upgrade costs and repairs" : upgradesNeedMoney ? "upgrade costs" : "repairs";
        if (!money.enabled()) {
            found.add("config.yml money.enabled is false: money for " + what + " can't be paid (the menu shows it as unavailable)");
        } else if (!platform.wallet().active()) {
            found.add("No economy plugin found (needs Vault plus an economy plugin that works with Vault): money for " + what
                    + " can't be paid for now, and the menu shows it as unavailable");
        }
    }

    /**
     * Puts each bundled file of a folder (weapons/, turrets/) there once. A file the owner deleted afterwards is
     * not put back: data/&lt;marker&gt; remembers what was offered.
     */
    private void offerBundled(String folder, List<String> bundledFiles, String markerName, List<String> found) throws IOException {
        Path marker = platform.dataFolder().resolve("data").resolve(markerName);
        java.util.Set<String> offered = new java.util.LinkedHashSet<>();
        if (Files.exists(marker)) {
            for (String line : Files.readAllLines(marker, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    offered.add(line.trim());
                }
            }
        }
        boolean changed = !Files.exists(marker);
        for (String f : bundledFiles) {
            if (offered.add(f)) {
                copyIfMissing(folder + "/" + f);
                changed = true;
            }
        }
        if (changed) {
            try {
                Files.createDirectories(marker.getParent());
                Files.write(marker, offered, StandardCharsets.UTF_8);
            } catch (IOException e) {
                found.add("data/" + markerName + " could not be saved: " + e.getMessage());
            }
        }
    }

    /** Reads a file from the data folder, writing the bundled one first if missing, and adds new keys. */
    private YamlConfiguration loadMerged(String name, List<String> found) throws IOException {
        copyIfMissing(name);
        Path file = platform.dataFolder().resolve(name);
        YamlConfiguration y = read(file, found);
        YamlConfiguration defaults = bundled(name);
        if (name.equals("menus.yml") && y.isConfigurationSection(Menus.MAIN) && !y.contains(ButtonSpec.ICONS)) {
            // a layout from before the shared icons: its slots and the new buttons would lie on top of each other
            Path aside = file.resolveSibling("menus-old.yml");
            for (int i = 2; Files.exists(aside); i++) {
                aside = file.resolveSibling("menus-old-" + i + ".yml");
            }
            Files.move(file, aside);
            copyIfMissing(name);
            y = read(file, found);
            platform.logger().warning("menus.yml has a new layout. Yours was kept as " + aside.getFileName()
                    + "; make your changes again in the new menus.yml.");
        }
        if (name.equals("config.yml") && ConfigUpgrader.upgrade(platform.dataFolder(), y, found, platform.logger()::info)) {
            if (defaults != null) {
                y.setComments(ConfigUpgrader.KEY, defaults.getComments(ConfigUpgrader.KEY));
            }
            try {
                y.save(file.toFile());
            } catch (IOException e) {
                found.add("config.yml could not be saved after updating its layout: " + e.getMessage());
            }
        }
        addMissing(y, defaults, file, found);
        return y;
    }

    private void addMissing(YamlConfiguration y, YamlConfiguration defaults, Path file, List<String> found) {
        if (defaults == null) {
            return;
        }
        List<String> fileLists = ownLists(file);
        boolean changed = offerNewListEntries(y, defaults, file, fileLists);
        List<String> ownLists = fileLists.stream().filter(y::isConfigurationSection).toList();
        // sections this file doesn't have yet (a new block such as guns:): they get their explanation too, not only
        // the settings under them
        List<String> newSections = new ArrayList<>();
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key) && !y.contains(key, true)
                    && ownLists.stream().noneMatch(list -> key.startsWith(list + "."))) {
                newSections.add(key);
            }
        }
        for (String key : defaults.getKeys(true)) {
            if (ownLists.stream().anyMatch(list -> key.startsWith(list + "."))) {
                continue;
            }
            if (!defaults.isConfigurationSection(key) && !y.contains(key, true)) {
                y.set(key, defaults.get(key));
                y.setComments(key, defaults.getComments(key));
                changed = true;
            }
        }
        for (String key : newSections) {
            if (!y.contains(key, true) && defaults.getConfigurationSection(key).getKeys(false).isEmpty()) {
                y.createSection(key); // an empty one, such as guns.hitboxes: {}, filled in by the owner
                changed = true;
            }
            if (y.isConfigurationSection(key) && !defaults.getComments(key).isEmpty()) {
                y.setComments(key, defaults.getComments(key));
                changed = true;
            }
        }
        if (changed) {
            try {
                y.save(file.toFile());
            } catch (IOException e) {
                found.add(file.getFileName() + " could not be saved after adding new settings: " + e.getMessage());
            }
        }
    }

    /**
     * Lists the server owner fills in themselves (ammo kinds, limit tiers): once the file has the list,
     * entries they deleted are not added back.
     */
    static final Map<String, List<String>> OWN_LISTS = Map.of("config.yml", List.of("limits.tiers"), "ammo.yml", List.of("items"));

    /**
     * Settings a newer version added under the bundled entries of one of {@link #OWN_LISTS} (file, then list, then the
     * setting under each entry). An entry the owner already has gets such a setting once, when it is missing (for
     * example the gun ammo kinds' {@code shop:} prices, added in 1.1 to kinds a 1.1 test build had already written);
     * a setting the owner deleted afterwards stays deleted, and a value the owner wrote is never touched.
     */
    static final Map<String, Map<String, List<String>>> OWN_LIST_SETTINGS = Map.of("ammo.yml", Map.of("items", List.of("shop")));

    private List<String> ownLists(Path file) {
        String name = platform.dataFolder().relativize(file).toString().replace('\\', '/');
        return OWN_LISTS.getOrDefault(name, List.of());
    }

    /**
     * Adds entries that a newer version put into one of {@link #OWN_LISTS} (e.g. a new ammo kind) once, so a
     * server updating the plugin gets them, while an entry the owner deleted stays deleted.
     */
    private boolean offerNewListEntries(YamlConfiguration y, YamlConfiguration defaults, Path file, List<String> lists) {
        // entries of config.yml are remembered as "list.entry", those of other files as "file:list.entry"
        String name = platform.dataFolder().relativize(file).toString().replace('\\', '/');
        String prefix = name.equals("config.yml") ? "" : name + ":";
        if (lists.stream().noneMatch(defaults::isConfigurationSection)) {
            return false;
        }
        Path marker = platform.dataFolder().resolve("data").resolve("bundled-list-entries.txt");
        java.util.Set<String> offered = new java.util.LinkedHashSet<>();
        try {
            if (Files.exists(marker)) {
                for (String line : Files.readAllLines(marker, StandardCharsets.UTF_8)) {
                    if (!line.isBlank()) {
                        offered.add(line.trim());
                    }
                }
            }
        } catch (IOException e) {
            return false;
        }
        boolean changed = false;
        boolean markerChanged = !Files.exists(marker);
        for (String list : lists) {
            var d = defaults.getConfigurationSection(list);
            if (d == null) {
                continue;
            }
            for (String entry : d.getKeys(false)) {
                String key = list + "." + entry;
                if (!offered.add(prefix + key)) {
                    continue;
                }
                markerChanged = true;
                if (y.isConfigurationSection(list) && !y.contains(key, true)) {
                    if (defaults.isConfigurationSection(key)) {
                        for (String leaf : defaults.getConfigurationSection(key).getKeys(true)) {
                            String full = key + "." + leaf;
                            if (!defaults.isConfigurationSection(full)) {
                                y.set(full, defaults.get(full));
                            }
                        }
                    } else {
                        y.set(key, defaults.get(key));
                    }
                    y.setComments(key, defaults.getComments(key));
                    changed = true;
                }
            }
            // settings a newer version added to entries the owner already has (remembered as "list.entry.setting")
            for (String setting : OWN_LIST_SETTINGS.getOrDefault(name, Map.of()).getOrDefault(list, List.of())) {
                for (String entry : d.getKeys(false)) {
                    String key = list + "." + entry + "." + setting;
                    if (!defaults.contains(key, true) || !offered.add(prefix + key)) {
                        continue;
                    }
                    markerChanged = true;
                    if (!y.isConfigurationSection(list + "." + entry) || y.contains(key, true)) {
                        continue; // the owner deleted the entry, or already has the setting: theirs either way
                    }
                    if (defaults.isConfigurationSection(key)) {
                        for (String leaf : defaults.getConfigurationSection(key).getKeys(true)) {
                            String full = key + "." + leaf;
                            if (!defaults.isConfigurationSection(full)) {
                                y.set(full, defaults.get(full));
                            }
                        }
                    } else {
                        y.set(key, defaults.get(key));
                    }
                    y.setComments(key, defaults.getComments(key));
                    changed = true;
                }
            }
        }
        if (markerChanged) {
            try {
                Files.createDirectories(marker.getParent());
                Files.write(marker, offered, StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // tried again next time
            }
        }
        return changed;
    }

    private YamlConfiguration read(Path file, List<String> found) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().parseComments(true);
        try {
            y.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            ConfigProblems.error(found, platform.dataFolder().relativize(file).toString().replace('\\', '/')
                    + " has a format error; using the defaults for this file: " + firstLine(e.getMessage())
                    + ". Check its indentation and quotes, or delete it to get the bundled one back");
            YamlConfiguration b = bundled(platform.dataFolder().relativize(file).toString().replace('\\', '/'));
            return b != null ? b : new YamlConfiguration();
        }
        return y;
    }

    private static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }

    /**
     * drones/ files are written once and never merged, so a server that ran Ironroost-Arsenal 0.8 or older keeps drone files
     * with one level and no shop price. Says so (a warning, nothing changes) for each such file
     * whose bundled version has upgrades, with how to get the new one.
     */
    private void noteOldDroneFiles(Map<String, UnitTypeDef> drones, List<String> found) {
        for (String f : BUNDLED_DRONES) {
            YamlConfiguration b = bundled("drones/" + f);
            if (b == null) {
                continue;
            }
            UnitTypeDef def = drones.get(b.getString("id", ""));
            if (def == null || !b.isConfigurationSection("groups.default.upgrades") || !def.file().equals("drones/" + f)) {
                continue;
            }
            List<?> mine = def.groups().get(tw.sunlittown.ironroost.weapon.ResolvedStats.DEFAULT_GROUP);
            if (mine != null && mine.size() == 1 && !def.settings().contains("shop")) {
                found.add("drones/" + f + " has one level and no shop price: it was written by Ironroost-Arsenal 0.8 or older, before"
                        + " drones could be upgraded. To get the bundled upgrades and prices, rename the file (for example to "
                        + f + ".old) and reload; the current one is written. Keep it as it is for a single level.");
            }
        }
    }

    YamlConfiguration bundled(String path) {
        try (InputStream in = platform.resource(path)) {
            if (in == null) {
                return null;
            }
            YamlConfiguration y = new YamlConfiguration();
            y.options().parseComments(true);
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return y;
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException("bundled " + path + " is broken", e);
        }
    }

    private void copyIfMissing(String path) throws IOException {
        Path target = platform.dataFolder().resolve(path);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream in = platform.resource(path)) {
            if (in != null) {
                Files.createDirectories(target.getParent());
                Files.copy(in, target);
            }
        }
    }

    // ------------------------------------------------------------------ hits from other features (R3)

    /**
     * An explosion went off at {@code x, y, z} in {@code world}: turrets with health nearby lose health, more the closer
     * they are ({@link TurretHealth#exploded}). {@code cause} is the player it is counted against (who-can-damage, the
     * peacekeeping record, the destroyed notice), or null when nobody is known.
     */
    public void blast(String world, double x, double y, double z, org.bukkit.entity.Player cause) {
        if (world == null) {
            return;
        }
        double radius = health.global().explosionRadius();
        for (TurretType type : types.all()) {
            radius = Math.max(radius, health.rules(type).explosionRadius());
        }
        tw.sunlittown.turrets.model.BlockPos at = new tw.sunlittown.turrets.model.BlockPos(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        for (Turret t : turrets.near(at, radius)) {
            TurretType type = types.get(t.typeId());
            if (health.enabled(type)) {
                double dx = t.pos().x() + 0.5 - x;
                double dy = t.pos().y() + 0.5 - y;
                double dz = t.pos().z() + 0.5 - z;
                health.exploded(t, Math.sqrt(dx * dx + dy * dy + dz * dz), cause);
            }
        }
    }

    /**
     * Another feature's shot (a gun's bullet) hit this block: if a turret stands there it counts as a projectile hit by
     * {@code shooter} (its own damage when {@code health.from-projectiles.arrows-use-own-damage} is on), and peacekeeping
     * turrets remember the attack, as for an arrow. Returns the damage dealt.
     */
    public double shotAt(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player shooter, double damage) {
        Turret t = block == null ? null : turrets.at(block);
        if (t == null || shooter == null) {
            return 0;
        }
        rules.recordTurretAttack(shooter, t);
        return health.shot(shooter, false, t, Math.max(0, damage));
    }

    /**
     * Another feature's melee blow (a gun's knife) hit this block: if a turret stands there it counts as the player
     * hitting it ({@link TurretHealth#punched}, with its cooldown), and peacekeeping turrets remember the attack.
     */
    public double struckAt(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player p) {
        Turret t = block == null ? null : turrets.at(block);
        if (t == null || p == null) {
            return 0;
        }
        rules.recordTurretAttack(p, t);
        return health.punched(p, t);
    }
}
