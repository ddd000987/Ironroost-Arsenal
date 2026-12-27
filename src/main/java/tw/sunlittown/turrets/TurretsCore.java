package tw.sunlittown.turrets;

import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.shop.ShopAccess;
import tw.sunlittown.ironroost.shop.TradeLog;
import tw.sunlittown.turrets.ammo.HeldHandOvers;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.store.StorageException;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.StorageSettings;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.turret.TurretRecords;
import tw.sunlittown.ironroost.turret.TurretStore;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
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
import tw.sunlittown.turrets.fight.DamageScaleRules;
import tw.sunlittown.turrets.fight.HitEffects;
import tw.sunlittown.turrets.fight.KillDrops;
import tw.sunlittown.turrets.health.Towers;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.combat.TurretTicker;
import tw.sunlittown.ironroost.target.BuiltinFilters;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.display.TurretDisplays;
import tw.sunlittown.turrets.menu.AmmoButtons;
import tw.sunlittown.turrets.menu.UpgradeButtons;
import tw.sunlittown.turrets.upgrade.ItemCost;
import tw.sunlittown.turrets.upgrade.MoneyCost;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.Purse;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.money.VoucherConfig;
import tw.sunlittown.turrets.menu.RepairButtons;
import tw.sunlittown.turrets.upgrade.UpgradeService;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.menu.DefaultButtons;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.PlacementRule;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.menu.TrustButtons;
import tw.sunlittown.turrets.rule.TrustBook;
import tw.sunlittown.turrets.rule.TrustEdits;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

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

    /** How often the lists of owners who are away are read again in a shared database. */
    private static final int TRUST_REFRESH_TICKS = 30 * 20;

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
    /** Every turret's timers and lock, kept across reloads. */
    private final RuntimeTable runtimes = new RuntimeTable();
    private final tw.sunlittown.turrets.combat.Outages outages;
    /** The installed protection plugins with the settings in use (made again on every reload). */
    private volatile tw.sunlittown.ironroost.hooks.ProtectionHooks protection;
    private final CombatHooks hooks = new CombatHooks();
    private StorageService storage;
    private TurretStore store;
    private StorageSettings storageSettings;
    private final TurretService service;
    private final Menus menus;
    private final ShopAccess shopAccess;
    private final TradeLog tradeLog;
    private final RuleBook rules;
    private final TrustEdits trustEdits;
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
    private final DamageScaleRules damageScales;
    private final HitEffects hitEffects;
    private final KillDrops killDrops;
    private final TurretHealth health;
    private final DamageNumbers numbers;
    private final TurretHeads heads;
    private final Towers towers;
    private final RepairService repair;
    private MoneyConfig money = MoneyConfig.DEFAULT;
    private final Purse purse;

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

    /** Protection providers other plugins added through the API; kept over reloads. */
    private final List<tw.sunlittown.ironroost.hooks.AddonHook> addonProtection = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final tw.sunlittown.ironroost.hooks.AddonTargetRules targetRules;

    /** Parts with files of their own, in the order they were added. */
    public final List<ExtraFiles> extraFiles = new java.util.concurrent.CopyOnWriteArrayList<>();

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
        this.shopAccess = new ShopAccess(platform, this::lang);
        this.tradeLog = new TradeLog(platform);
        this.random = random;
        this.protection = tw.sunlittown.ironroost.hooks.ProtectionHooks.none(platform.logger());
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
        Friends friends = new Friends((owner, other) -> trust().trusts(owner, other), (owner, other) -> protection.relation(owner, other), platform.actions()::isTamedBy);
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
        rules.register(filters, hooks, () -> protection);
        this.targetRules = new tw.sunlittown.ironroost.hooks.AddonTargetRules(platform::nowMillis);
        filters.register(targetRules);
        this.trustEdits = new TrustEdits(rules.trust(), platform, this::lang, () -> rules.config().trusted());
        TrustButtons.registerAll(menus, trustEdits, platform, Menus.HOME);
        this.ammo = new AmmoService(platform, types, service, this::lang);
        ammo.register(hooks);
        antiAir.ammo((t, type) -> ammo.usesAmmo(t, type)
                ? tw.sunlittown.ironroost.ammo.AmmoLedger.affordableShots(t.ammoAccount(), ammo.rules(type), ammo.catalog())
                : Long.MAX_VALUE);
        this.purse = new Purse(platform, ammo, this::money, this::lang);
        AmmoButtons.registerAll(menus, service, ammo, platform);
        this.upgrades = new UpgradeService(platform, types, service, this::lang, tradeLog);
        upgrades.registerCostKind(ItemCost.kind(platform, service, ammo));
        upgrades.registerCostKind(MoneyCost.kind(purse, this::money));
        UpgradeButtons.registerAll(menus, service, upgrades, ammo);
        this.health = new TurretHealth(platform, turrets, types, service, rules, this::lang, random);
        // a turret with no health left doesn't fire; one at 0 that wasn't destroyed only happens
        // when an admin sets it there, and it fires again once repaired
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "health"; }
            public boolean canFire(Turret t, TurretType type) {
                return !health.enabled(type) || health.current(t, type) > 0;
            }
        });
        health.addonFriends = (owner, player) -> protection.addonFriends(owner, player);
        this.repair = new RepairService(platform, types, service, health, purse, this::money, this::lang, tradeLog);
        RepairButtons.registerAll(menus, service, repair, health, platform);
        this.displays = new TurretDisplays(platform, turrets, types, service, ammo, health, this::lang);
        // the order matters: a critical hit is worked out before armour takes its share
        this.critical = new CriticalHits(platform.visuals());
        critical.register(hooks);
        this.damageScales = new DamageScaleRules(platform);
        damageScales.register(hooks); // before armour: it works on the scaled hit, as on a weapon of that damage
        hooks.damageModifiers.add(new CombatHooks.DamageModifier() { // other plugins see the scaled hit
            public String id() { return "api"; }
            public double modify(tw.sunlittown.turrets.combat.FireContext ctx, org.bukkit.entity.LivingEntity target, double damage) {
                return tw.sunlittown.ironroost.UnitDamage.ask(TurretsCore.this.platform,
                        () -> tw.sunlittown.ironroost.IronroostApiImpl.view(TurretsCore.this, ctx.turret()), target, damage);
            }
        });
        this.armor = new ArmorRules(platform.actions());
        armor.register(hooks);
        this.killDrops = new KillDrops(platform, types);
        killDrops.register(hooks);
        this.hitEffects = new HitEffects(platform);
        hitEffects.register(hooks);
        this.numbers = new DamageNumbers(platform, this::lang);
        numbers.register(hooks, health);
        this.outages = new tw.sunlittown.turrets.combat.Outages(platform, turrets, runtimes, clock);
        service.secondsWithoutPower = outages::secondsLeft;
        this.heads = new TurretHeads(platform, turrets, types, service);
        this.towers = new Towers(turrets, types, heads, platform.worlds());
        this.handOvers = new HeldHandOvers(platform);
        heads.register(hooks);
        heads.follow((t, preferred) -> {
            var rt = t.running() ? runtimes.find(t.id()) : null;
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

    /**
     * Adds another plugin's protection provider. False if it has no name or the name is taken (by a built-in one or
     * another whose plugin is still enabled).
     */
    public boolean addProtection(org.bukkit.plugin.Plugin plugin, tw.sunlittown.ironroost.api.ProtectionProvider provider) {
        String name = provider.name() == null ? "" : provider.name().trim();
        addonProtection.removeIf(h -> !h.installed());
        if (name.isEmpty() || !plugin.isEnabled()
                || tw.sunlittown.turrets.rule.RulesConfig.KNOWN_PROTECTION.contains(name.toLowerCase(java.util.Locale.ROOT))
                || addonProtection.stream().anyMatch(h -> h.name().equalsIgnoreCase(name))) {
            return false;
        }
        addonProtection.add(new tw.sunlittown.ironroost.hooks.AddonHook(plugin, provider, name, platform::nowMillis));
        makeProtection();
        return true;
    }

    /** The rules other plugins added about whom units attack. */
    public tw.sunlittown.ironroost.hooks.AddonTargetRules targetRules() { return targetRules; }

    /** A plugin was disabled: its protection providers and target rules go. */
    public void removeAddon(org.bukkit.plugin.Plugin plugin) {
        targetRules.remove(plugin);
        if (addonProtection.removeIf(h -> h.plugin() == plugin)) {
            makeProtection();
        }
    }

    /** The names of the protection providers other plugins added, those of enabled plugins only. */
    public List<String> protectionAddons() {
        return addonProtection.stream().filter(tw.sunlittown.ironroost.hooks.AddonHook::installed)
                .map(tw.sunlittown.ironroost.hooks.AddonHook::name).toList();
    }

    private void makeProtection() {
        List<tw.sunlittown.ironroost.hooks.ProtectionHook> all = new ArrayList<>(tw.sunlittown.turrets.platform.BridgeHooks.of(platform));
        all.addAll(addonProtection);
        protection = new tw.sunlittown.ironroost.hooks.ProtectionHooks(all, rules.config().protection(), platform::worldPvp,
                platform.logger(), platform::nowMillis);
    }
    /** Finds targets for turrets (the shared target rules). */
    public TargetSelector selector() { return selector; }
    public CombatHooks hooks() { return hooks; }
    public TurretService service() { return service; }
    public Menus menus() { return menus; }
    /** Who may use which part of the shop. */
    public ShopAccess shopAccess() { return shopAccess; }
    /** What players pay for and what admins hand out, written to logs/ when config.yml {@code log:} says so. */
    public TradeLog tradeLog() { return tradeLog; }
    public RuleBook rules() { return rules; }
    /** Whom each player trusts: their one list, for turrets, drones and guns. */
    public TrustBook trust() { return rules.trust(); }
    /** Players changing their own trusted list. */
    public TrustEdits trustEdits() { return trustEdits; }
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
    public Towers towers() { return towers; }
    public RepairService repair() { return repair; }
    public MoneyConfig money() { return money; }

    /** What players pay prices in money with: vouchers and money. */
    public Purse purse() { return purse; }
    public SiegeAttack siege() { return siege; }
    public FreezeAttack freeze() { return freeze; }
    public AntiAirAttack antiAir() { return antiAir; }
    /** What anti-air guns can shoot down; other parts of the plugin add theirs. */
    public AirThreats threats() { return threats; }
    public HealingAttack healing() { return healing; }
    /** Turrets that have no power. */
    public tw.sunlittown.turrets.combat.Outages outages() { return outages; }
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
     * message for the server owner) when config.yml can't be read, the storage settings are wrong or the database can't be used: the plugin then
     * stays off rather than run without its data.
     */
    public void start() {
        FilesReader.Loaded files = readFiles();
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

    private void startWithStorage(FilesReader.Loaded files) {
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
            loaded = store.load(loadProblems);
            // before the first shot: turrets go by their owner's list while the owner is away too
            storage.units().loadTrusted(storage.serverId()).forEach(trust()::loaded);
        } catch (StorageException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Reading the trusted lists from " + storage.database().description() + " failed: "
                    + e.getMessage(), e);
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
        Runnable stopTick = platform.repeat(storage::tick, 5);
        Runnable stopTrust = storage.shared() ? platform.repeat(this::refreshTrust, TRUST_REFRESH_TICKS) : () -> { };
        stopStorage = () -> {
            stopTick.run();
            stopTrust.run();
        };
        platform.logger().info("Ironroost-Arsenal started: " + types.ids().size() + " turret types, " + turrets.size()
                + " turrets placed; data in " + storage.database().description()
                + (storage.shared() ? " shared as server '" + storage.serverId() + "'" : "") + ".");
    }

    /**
     * In a shared database, players who aren't on this server may change their trusted list on another one: reads the lists
     * of the turret owners who are away again.
     */
    void refreshTrust() {
        StorageService from = storage;
        if (from == null) {
            return;
        }
        java.util.Set<java.util.UUID> away = new java.util.HashSet<>();
        for (Turret t : turrets.all()) {
            if (!trust().keeper().holds(t.owner())) {
                away.add(t.owner());
            }
        }
        if (away.isEmpty()) {
            return;
        }
        platform.async(() -> {
            Map<java.util.UUID, Map<java.util.UUID, String>> read;
            try {
                read = from.units().loadTrusted(from.serverId());
            } catch (java.sql.SQLException | RuntimeException e) {
                platform.logger().warning("Reading the trusted lists of players who are away failed (" + e.getMessage()
                        + "); the lists read before stay in use.");
                return;
            }
            platform.sync(() -> {
                if (storage != from) {
                    return;
                }
                for (java.util.UUID owner : away) {
                    if (!trust().keeper().holds(owner)) { // they may have come here meanwhile
                        trust().loaded(owner, read.getOrDefault(owner, Map.of()));
                    }
                }
            });
        });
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
        FilesReader.Loaded next = readFiles();
        FilesReader.kindsKeepTheirWorth(ammo.catalog(), next.ammoCatalog(), next.problems());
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
        outages.clear();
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
        outages.clear();
        if (storage != null) {
            store.capture(turrets.all());
            turrets.clearDirty();
            storage.close();
            storage = null;
        }
        // after the last writes went to the database (or to data/pending-writes.dat): hand over what still waits
        handOvers.finish(platform.logger());
        tradeLog.close();
    }

    private void startTasks() {
        // the loop runs every tick on the plugin's one clock; each turret's timers and lock live in the runtime table,
        // which a new loop (after /ars reload) keeps, so cooldowns carry on and nobody gets an extra shot
        ticker = new TurretTicker(platform, turrets, types, weapons, selector, hooks, random,
                settings.scanIntervalTicks(), settings.idleScanIntervalTicks(), settings.removeWhenBlockMissing(),
                this::blockMissing, clock, ownsClock, runtimes);
        stopHeads = platform.repeat(() -> {
            outages.tick();
            heads.tick();
        }, 1); // before the ticker: a shot's kick counts from the next tick
        stopTicker = platform.repeat(ticker, 1);
        stopBeams = platform.repeat(healBeams::tick, 1);
        stopAir = platform.repeat(() -> {
            airborne.tick(clock.now());
            antiAir.tick(turrets::byId, types::get);
        }, 1);
        stopAutosave = platform.repeat(() -> {
            rules.tidy();
            trust().retain(id -> trust().keeper().holds(id) || !turrets.ownedBy(id).isEmpty());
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
        if (turrets.byId(t.id()) == null) {
            return; // a plugin told of another one's removal took it away meanwhile
        }
        if (TurretService.blockWasGone(t) && !settings.removeWhenBlockMissing()) {
            platform.logger().warning("The block of turret " + t.shortId() + " (" + t.pos() + ") is gone. The turret is kept"
                    + " (remove-when-block-missing: false) but never fires again, even if the block is put back, and gives"
                    + " nothing back when it is taken down. An admin can remove it with /ars turret remove " + t.shortId() + ".");
            requestSave();
            return;
        }
        platform.logger().info("The block of turret " + t.shortId() + " (" + t.pos() + ") is gone; the turret was removed.");
        service.forget(t);
        service.removed(t, TurretService.Removal.BLOCK_GONE, null);
    }

    /**
     * The write barrier: queues every change now, writes the queue on another thread, then runs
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

    private FilesReader.Loaded readFiles() {
        return new FilesReader(platform, new DataFiles(platform), weapons, extraFiles).read(new FilesReader.InUse(
                settings, languages, ammo.config(), ammo.catalog(), catalog.version()));
    }

    /** Puts what {@link FilesReader} read in use. */
    private void apply(FilesReader.Loaded l) {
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
        makeProtection();
        warnUnknownRequired(found);
        warnNoRegions(found);
        ammo.load(l.ammoConfig(), l.ammoCatalog(), l.turretAmmo());
        droneAmmo = l.droneAmmo();
        loadFeatures(l.config(), found);
        for (Runnable extra : l.extras()) {
            extra.run();
        }
        problems = List.copyOf(found);
    }

    /** A required name that no built-in hook has and no plugin added is probably a typing mistake. */
    private void warnUnknownRequired(List<String> found) {
        for (String name : rules.config().noPvp().requiredPlugins()) {
            if (!tw.sunlittown.turrets.rule.RulesConfig.KNOWN_PROTECTION.contains(name.toLowerCase(java.util.Locale.ROOT))
                    && !protection.has(name)) {
                found.add("config.yml no-pvp-areas.required-plugins: '" + name + "' is not one of WorldGuard, Towny, "
                        + "Lands, GriefPrevention, nor added by a plugin; it is still required, so units won't hurt players "
                        + "until a plugin of that name is found");
            }
        }
    }

    /** The no-use regions come from WorldGuard or a plugin: without one they do nothing, which the owner should know. */
    private void warnNoRegions(List<String> found) {
        if (protection.hasRegions()) {
            return;
        }
        rules.config().noUse().listed().forEach((key, regions) -> {
            if (!regions.isEmpty()) {
                found.add(ConfigProblems.format("config.yml", "no-use-regions." + key, null,
                        "does nothing: regions need WorldGuard or a plugin that adds them"));
            }
        });
    }

    /** Ammo, upgrades and the floating text (read after the types, which they look at). */
    private void loadFeatures(YamlConfiguration config, List<String> found) {
        shopAccess.load(config, found);
        tradeLog.load(config);
        money = MoneyConfig.read(config, found);
        purse.load(VoucherConfig.read(config, found));
        upgrades.load(config, types.all(), found);
        displays.load(config, found);
        siege.load(types.all(), found);
        freeze.load(types.all(), found);
        antiAir.load(types.all(), found);
        healing.load(types.all(), found);
        health.load(config, types.all(), found);
        critical.load(config, types.all(), found);
        damageScales.load(config, types.all(), found);
        armor.load(config, types.all(), found);
        hitEffects.load(config, types.all(), found);
        killDrops.load(config, types.all(), found);
        numbers.load(config, found);
        heads.load(config, types.all(), found);
        repair.load(config, types.all(), found);
        checkMoney(found);
        service.setLanguages(languages);
        service.itemLore = this::turretDescription;
        menus.sounds().load(config.getConfigurationSection("sounds"), found);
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
        String problem = purse.problem();
        if (problem != null) {
            found.add(problem + ": money for " + what + " can't be paid for now, and the menu shows it as unavailable");
        }
    }

    // ------------------------------------------------------------------ hits from other features

    /**
     * An explosion went off at {@code x, y, z} in {@code world}: turrets with health nearby lose health, more the closer
     * they are ({@link TurretHealth#exploded}). {@code cause} is the player it is counted against (who-can-damage, the
     * destroyed notice), or null when nobody is known.
     */
    public void blast(String world, double x, double y, double z, org.bukkit.entity.Player cause) {
        blast(world, x, y, z, cause, -1);
    }

    /** The same for an explosion with its own {@code damage} at the centre (negative = {@code from-explosions.damage}). */
    public void blast(String world, double x, double y, double z, org.bukkit.entity.Player cause, double damage) {
        if (world == null) {
            return;
        }
        double radius = health.global().explosionRadius();
        for (TurretType type : types.all()) {
            radius = Math.max(radius, health.rules(type).explosionRadius());
        }
        tw.sunlittown.turrets.model.BlockPos at = new tw.sunlittown.turrets.model.BlockPos(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        for (Turret t : turrets.near(at, radius + 2)) {
            TurretType type = types.get(t.typeId());
            if (health.enabled(type) && platform.worlds().isLoaded(t.pos())) { // breaking one would load its chunk
                health.exploded(t, towers.distance(t, x, y, z), cause, damage);
            }
        }
    }

    /**
     * A bullet hit this block (a gun's, or a drone's flown by hand): a turret there takes it from {@code shooter} by
     * {@code health.from-guns}. Returns the damage dealt.
     */
    public double shotAt(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player shooter, double damage) {
        Turret t = attacked(block, shooter);
        return t == null ? 0 : health.bullet(shooter, t, damage);
    }

    /** The same for an explosive that hit the turret itself, or a drone's blast that reached it ({@code health.from-explosions}). */
    public double blownAt(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player shooter, double damage) {
        Turret t = attacked(block, shooter);
        return t == null ? 0 : health.blown(shooter, t, damage);
    }

    private Turret attacked(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player shooter) {
        return block == null || shooter == null ? null : turrets.at(block);
    }

    /**
     * Another feature's melee blow (a gun's knife) hit this block: if a turret stands there it counts as the player
     * hitting it ({@link TurretHealth#punched}, with its cooldown).
     */
    public double struckAt(tw.sunlittown.turrets.model.BlockPos block, org.bukkit.entity.Player p) {
        Turret t = block == null ? null : turrets.at(block);
        if (t == null || p == null) {
            return 0;
        }
        return health.punched(p, t);
    }
}
