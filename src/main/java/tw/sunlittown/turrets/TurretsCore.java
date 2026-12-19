package tw.sunlittown.turrets;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.config.ConfigUpgrader;
import tw.sunlittown.ironroost.weapon.DroneTypeLoader;
import tw.sunlittown.ironroost.weapon.StatLayers;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.ironroost.weapon.WeaponLoader;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.turrets.combat.BurstAttack;
import tw.sunlittown.turrets.combat.Friends;
import tw.sunlittown.turrets.combat.HealingAttack;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.combat.SlownessAttack;
import tw.sunlittown.turrets.display.DamageNumbers;
import tw.sunlittown.turrets.display.TurretHeads;
import tw.sunlittown.turrets.fight.ArmorRules;
import tw.sunlittown.turrets.fight.CriticalHits;
import tw.sunlittown.turrets.fight.HitEffects;
import tw.sunlittown.turrets.fight.KillDrops;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FilterChain;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.combat.TurretTicker;
import tw.sunlittown.turrets.combat.filter.BuiltinFilters;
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
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.menu.RuleButtons;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.store.TurretStorage;
import tw.sunlittown.turrets.type.TurretType;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * The whole plugin without the server: files, turrets, combat, menus. {@link tw.sunlittown.ironroost.IronroostPlugin} makes one with
 * the real server; tests make one with a stand-in.
 */
public final class TurretsCore {

    public static final List<String> BUNDLED_TURRETS = List.of("burst.yml", "siege.yml", "slowness.yml", "healing.yml", "example-custom.yml");
    public static final List<String> BUNDLED_WEAPONS = List.of("burst.yml", "siege.yml", "slowness.yml", "healing.yml");
    public static final List<String> BUNDLED_LANGS = List.of("en_us", "zh_tw");

    private final Platform platform;
    private final RandomGenerator random;
    private final TurretRegistry turrets = new TurretRegistry();
    private final TypeRegistry types = new TypeRegistry();
    private final WeaponRegistry weapons = new WeaponRegistry();
    private volatile UnitCatalog catalog = UnitCatalog.EMPTY;
    private final FilterChain filters = new FilterChain();
    private final CombatHooks hooks = new CombatHooks();
    private final TurretStorage storage;
    private final TurretService service;
    private final Menus menus;
    private final RuleBook rules;
    private final AmmoService ammo;
    private final UpgradeService upgrades;
    private final TurretDisplays displays;
    private final TargetSelector selector;
    private final SiegeAttack siege;
    private final SlownessAttack slowness;
    private final HealingAttack healing;
    private final CriticalHits critical;
    private final ArmorRules armor;
    private final HitEffects hitEffects;
    private final KillDrops killDrops;
    private final TurretHealth health;
    private final DamageNumbers numbers;
    private final TurretHeads heads;
    private final RepairService repair;
    private MoneyConfig money = MoneyConfig.DEFAULT;
    private final AtomicReference<String> pendingSave = new AtomicReference<>();
    private final Object writeLock = new Object();

    private Settings settings;
    private Languages languages;
    private TurretTicker ticker;
    private Runnable stopTicker = () -> { };
    private Runnable stopAutosave = () -> { };
    private Runnable stopDisplays = () -> { };
    private Runnable stopUpkeep = () -> { };
    /** True if turrets.yml could not be read: then nothing is saved, so the file isn't overwritten. */
    private boolean storageBroken;
    private List<String> problems = List.of();
    private volatile List<String> reloadErrors = List.of();

    public TurretsCore(Platform platform, RandomGenerator random) {
        this.platform = platform;
        this.random = random;
        this.storage = new TurretStorage(platform.dataFolder().resolve("data").resolve("turrets.yml"), platform.logger());
        this.service = new TurretService(platform, turrets, types, this::requestSave);
        this.menus = new Menus(platform, types);
        BuiltinFilters.registerAll(filters, platform.worlds());
        this.selector = new TargetSelector(platform.worlds(), filters);
        Friends friends = new Friends(platform);
        weapons.registerBehavior(new BurstAttack());
        this.siege = new SiegeAttack(platform.worlds(), platform.visuals(), selector, friends);
        weapons.registerBehavior(siege);
        this.slowness = new SlownessAttack(platform.actions());
        weapons.registerBehavior(slowness);
        this.healing = new HealingAttack(platform.worlds(), platform.actions(), friends);
        weapons.registerBehavior(healing);
        DefaultButtons.registerAll(menus, service);
        this.rules = new RuleBook(platform, turrets, types, service);
        rules.register(filters, hooks);
        RuleButtons.registerAll(menus, service, rules, platform);
        this.ammo = new AmmoService(platform, types, service, this::lang);
        ammo.register(hooks);
        AmmoButtons.registerAll(menus, service, ammo, platform);
        this.upgrades = new UpgradeService(platform, types, service, this::lang);
        upgrades.registerCostKind(ItemCost.kind(platform, service, ammo));
        upgrades.registerCostKind(MoneyCost.kind(platform, this::money, this::lang));
        UpgradeButtons.registerAll(menus, service, upgrades, ammo);
        this.health = new TurretHealth(platform, turrets, types, service, rules, this::lang, random);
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
        heads.register(hooks);
    }

    // ------------------------------------------------------------------ getters for features and tests

    public Platform platform() { return platform; }
    public TurretRegistry turrets() { return turrets; }
    public TypeRegistry types() { return types; }
    /** The weapon behaviors and the weapons read from weapons/. */
    public WeaponRegistry weapons() { return weapons; }
    /** The weapons and unit types (turrets and drones) in use, with every level's numbers worked out. */
    public UnitCatalog catalog() { return catalog; }
    public FilterChain filters() { return filters; }
    public CombatHooks hooks() { return hooks; }
    public TurretService service() { return service; }
    public Menus menus() { return menus; }
    public RuleBook rules() { return rules; }
    public AmmoService ammo() { return ammo; }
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
    public SlownessAttack slowness() { return slowness; }
    public HealingAttack healing() { return healing; }
    public Settings settings() { return settings; }
    /** The default language (for texts that have no particular reader); {@link Lang#send} picks each reader's own. */
    public Lang lang() { return languages.lang(); }
    public TurretTicker ticker() { return ticker; }
    public TurretStorage storage() { return storage; }
    /** The problems found in the files at the last start or reload. */
    public List<String> problems() { return problems; }
    public boolean storageBroken() { return storageBroken; }

    // ------------------------------------------------------------------ life cycle

    public void start() {
        apply(readFiles());
        List<String> loadProblems = new ArrayList<>();
        List<Turret> loaded = storage.load(loadProblems);
        if (loaded == null) {
            storageBroken = true;
            platform.logger().severe("Turret data could not be read, so nothing will be saved until the next start, to keep the old data. Check data/turrets.yml.");
            loaded = List.of();
        }
        for (Turret t : loaded) {
            turrets.add(t);
            if (types.get(t.typeId()) == null) {
                loadProblems.add("Turret " + t.shortId() + ": type '" + t.typeId() + "' doesn't exist; the turret is switched off (its data is kept)");
            }
        }
        turrets.clearDirty();
        List<String> all = new ArrayList<>(problems);
        all.addAll(loadProblems);
        problems = List.copyOf(all);
        reportProblems();
        startTasks();
        platform.logger().info("Ironroost started: " + types.ids().size() + " turret types, " + turrets.size() + " turrets placed.");
    }

    /**
     * Reads every file again. Placed turrets stay. The new files are read and checked in full first; only when
     * nothing in them is an error (a file that can't be read or is skipped, a weapon that isn't there …) are
     * they put in use, all in one step. Otherwise the settings in use stay as they were, turrets keep firing,
     * and the returned problems say what to fix.
     */
    public List<String> reload() {
        Loaded next = readFiles();
        if (next.problems().hasErrors()) {
            reloadErrors = next.problems().errors();
            List<String> p = new ArrayList<>(next.problems());
            p.add("Reload refused: " + reloadErrors.size() + " problem(s) above must be fixed first. Nothing was"
                    + " changed: the settings in use before stay and turrets keep working. Fix them and run /ir reload again.");
            problems = List.copyOf(p);
            reportProblems();
            return problems;
        }
        reloadErrors = List.of();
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
        reportProblems();
        return problems;
    }

    /**
     * The errors that made the last {@code reload()} refuse the new files, or none when it put them in use (or
     * there was no reload yet).
     */
    public List<String> reloadErrors() { return reloadErrors; }

    public void stop() {
        stopTasks();
        displays.clear();
        heads.clear();
        if (!storageBroken) {
            String text = storage.snapshot(turrets.all());
            pendingSave.set(null);
            synchronized (writeLock) {
                try {
                    storage.write(text);
                } catch (IOException e) {
                    platform.logger().severe("Saving turret data on shutdown failed: " + e.getMessage());
                }
            }
        }
    }

    private void startTasks() {
        // each turret's next shot is a tick of this loop's clock, so a new loop (after /ir reload) keeps counting
        // from the old one; starting again at 0 would leave every turret that had fired waiting a long time
        long clock = ticker == null ? 0 : ticker.tick();
        ticker = new TurretTicker(platform, turrets, types, weapons, selector,
                hooks, random, settings.scanIntervalTicks(), settings.removeWhenBlockMissing(), this::blockMissing);
        ticker.continueFrom(clock);
        stopTicker = platform.repeat(ticker, settings.scanIntervalTicks());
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
            killDrops.tidy();
        } catch (RuntimeException e) {
            platform.logger().warning("Error in the per-second turret upkeep: " + e);
        }
    }

    private void stopTasks() {
        stopTicker.run();
        stopAutosave.run();
        stopDisplays.run();
        stopUpkeep.run();
    }

    private void blockMissing(Turret t) {
        platform.logger().info("The block of turret " + t.shortId() + " (" + t.pos() + ") is gone; the turret was removed.");
        service.forget(t);
    }

    /** Saves soon, off the main thread. Only the newest snapshot is written. */
    public void requestSave() {
        if (storageBroken) {
            return;
        }
        pendingSave.set(storage.snapshot(turrets.all()));
        turrets.clearDirty();
        platform.async(() -> {
            synchronized (writeLock) {
                String text = pendingSave.getAndSet(null);
                if (text != null) {
                    try {
                        storage.write(text);
                    } catch (IOException e) {
                        platform.logger().severe("Saving turret data failed: " + e.getMessage());
                        turrets.markDirty();
                    }
                }
            }
        });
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
                          ConfigProblems problems) {
    }

    /**
     * Reads and checks every file without changing anything in use. Missing files are written from the bundled
     * ones, files are brought up to the current layout (see {@link ConfigUpgrader}) and new settings added to
     * them; that is the only thing written.
     */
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
        try {
            Files.createDirectories(dir);
            config = loadMerged("config.yml", found);
            readSettings = Settings.read(config, found);
            readLanguages = loadLanguages(config, found);
            menuYaml = loadMerged("menus.yml", found);

            offerBundled("weapons", BUNDLED_WEAPONS, "bundled-weapons.txt", found);
            offerBundled("turrets", BUNDLED_TURRETS, "bundled-turrets.txt", found);
            ConfigurationSection globals = config.getConfigurationSection("unit-defaults");
            if (globals != null) {
                StatLayers.base(List.of(new StatLayers.Layer(globals, "config.yml unit-defaults")), found);
            }
            readWeapons = new WeaponLoader(weapons).load(readFolder("weapons", found), found);
            Map<String, WeaponDef> w = readWeapons;
            readTypes = new TypeLoader(platform::isPlaceableBlock, w::get, weapons::behavior, globals)
                    .load(readFolder("turrets", found), readSettings.targeting(), found);
            if (readTypes.isEmpty()) {
                found.add("turrets/ has no usable turret type");
            }
            readDrones = new DroneTypeLoader(w::get, weapons::behavior).load(readFolder("drones", found), globals, found);
        } catch (IOException e) {
            ConfigProblems.error(found, "Reading the settings failed: " + e.getMessage());
        }
        if (readSettings == null) {
            readSettings = settings != null ? settings : Settings.read(new YamlConfiguration(), found);
        }
        if (readLanguages == null) {
            readLanguages = languages != null ? languages : bundledLanguagesOnly(found);
        }
        return new Loaded(config, readSettings, readLanguages, menuYaml, readWeapons, readTypes, readDrones, found);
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
        loadFeatures(l.config(), found);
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
        ammo.load(config, types.all(), found);
        upgrades.load(config, types.all(), found);
        displays.load(config, found);
        siege.load(types.all(), found);
        slowness.load(types.all(), found);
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
        boolean changed = offerNewListEntries(y, defaults);
        List<String> ownLists = OWN_LISTS.stream().filter(y::isConfigurationSection).toList();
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
    static final List<String> OWN_LISTS = List.of("ammo.items", "limits.tiers");

    /**
     * Adds entries that a newer version put into one of {@link #OWN_LISTS} (e.g. a new ammo kind) once, so a
     * server updating the plugin gets them, while an entry the owner deleted stays deleted.
     */
    private boolean offerNewListEntries(YamlConfiguration y, YamlConfiguration defaults) {
        if (OWN_LISTS.stream().noneMatch(defaults::isConfigurationSection)) {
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
        for (String list : OWN_LISTS) {
            var d = defaults.getConfigurationSection(list);
            if (d == null) {
                continue;
            }
            for (String entry : d.getKeys(false)) {
                String key = list + "." + entry;
                if (!offered.add(key)) {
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
}
