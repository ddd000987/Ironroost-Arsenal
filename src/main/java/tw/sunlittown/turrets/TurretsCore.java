package tw.sunlittown.turrets;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.combat.AttackRegistry;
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

    public static final List<String> BUNDLED_TYPES = List.of("burst.yml", "siege.yml", "slowness.yml", "healing.yml", "example-custom.yml");
    public static final List<String> BUNDLED_LANGS = List.of("en_us", "zh_tw");

    private final Platform platform;
    private final RandomGenerator random;
    private final TurretRegistry turrets = new TurretRegistry();
    private final TypeRegistry types = new TypeRegistry();
    private final AttackRegistry attacks = new AttackRegistry();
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

    public TurretsCore(Platform platform, RandomGenerator random) {
        this.platform = platform;
        this.random = random;
        this.storage = new TurretStorage(platform.dataFolder().resolve("data").resolve("turrets.yml"), platform.logger());
        this.service = new TurretService(platform, turrets, types, this::requestSave);
        this.menus = new Menus(platform, types);
        BuiltinFilters.registerAll(filters, platform.worlds());
        this.selector = new TargetSelector(platform.worlds(), filters);
        Friends friends = new Friends(platform);
        attacks.register(new BurstAttack());
        this.siege = new SiegeAttack(platform.worlds(), platform.visuals(), selector, friends);
        attacks.register(siege);
        this.slowness = new SlownessAttack(platform.actions());
        attacks.register(slowness);
        this.healing = new HealingAttack(platform.worlds(), platform.actions(), friends);
        attacks.register(healing);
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
    public AttackRegistry attacks() { return attacks; }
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
        loadFiles();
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

    /** Reads config, language, menus and types again. Placed turrets stay. */
    public List<String> reload() {
        stopTasks();
        loadFiles();
        for (Turret t : turrets.all()) {
            if (types.get(t.typeId()) == null) {
                List<String> p = new ArrayList<>(problems);
                p.add("Turret " + t.shortId() + ": type '" + t.typeId() + "' doesn't exist; the turret is switched off (its data is kept)");
                problems = List.copyOf(p);
            }
        }
        reportProblems();
        startTasks();
        return problems;
    }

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
        ticker = new TurretTicker(platform, turrets, types, attacks, selector,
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

    private void loadFiles() {
        List<String> found = new ArrayList<>();
        Path dir = platform.dataFolder();
        try {
            Files.createDirectories(dir);
            YamlConfiguration config = loadMerged("config.yml", found);
            settings = Settings.read(config, found);
            service.setSettings(settings);
            selector.setMaxExpensiveChecks(settings.maxSightChecksPerScan());

            languages = loadLanguages(config, found);

            YamlConfiguration menuYaml = loadMerged("menus.yml", found);
            menus.configure(menuYaml, languages, found);

            Path typesDir = dir.resolve("types");
            offerBundledTypes(typesDir, found);
            Map<String, YamlConfiguration> typeFiles = new LinkedHashMap<>();
            if (Files.isDirectory(typesDir)) {
                try (Stream<Path> files = Files.list(typesDir)) {
                    for (Path f : files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                        typeFiles.put(f.getFileName().toString(), read(f, found));
                    }
                }
            }
            TypeLoader loader = new TypeLoader(platform::isPlaceableBlock, attacks::has);
            types.replaceAll(loader.load(typeFiles, settings.targeting(), found));
            if (types.all().isEmpty()) {
                found.add("types/ has no usable turret type");
            }
            rules.load(config, types.all(), found);
            loadFeatures(config, found);
        } catch (IOException e) {
            found.add("Reading the settings failed: " + e.getMessage());
            if (settings == null) {
                settings = Settings.read(new YamlConfiguration(), found);
                service.setSettings(settings);
            }
            if (rules.config() == null) {
                rules.load(new YamlConfiguration(), types.all(), found);
            }
            if (languages == null) {
                languages = bundledLanguagesOnly(found);
            }
            if (ammo.config() == null || displays.config() == null) {
                loadFeatures(new YamlConfiguration(), found);
            }
        }
        problems = List.copyOf(found);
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
            found.add("No economy plugin found (needs Vault plus an economy plugin such as SunlitEconomy): money for " + what
                    + " can't be paid for now, and the menu shows it as unavailable");
        }
    }

    /**
     * Puts each bundled type file into types/ once. A server that already had types/ before this list existed
     * only gets the files added later, and a file the owner deleted afterwards is not put back
     * (data/bundled-types.txt remembers what was offered).
     */
    private void offerBundledTypes(Path typesDir, List<String> found) throws IOException {
        Path marker = platform.dataFolder().resolve("data").resolve("bundled-types.txt");
        java.util.Set<String> offered = new java.util.LinkedHashSet<>();
        if (Files.exists(marker)) {
            for (String line : Files.readAllLines(marker, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    offered.add(line.trim());
                }
            }
        } else if (Files.exists(typesDir)) {
            offered.add("burst.yml"); // offered by older versions, which had no list
        }
        boolean changed = !Files.exists(marker);
        for (String t : BUNDLED_TYPES) {
            if (offered.add(t)) {
                copyIfMissing("types/" + t);
                changed = true;
            }
        }
        if (changed) {
            try {
                Files.createDirectories(marker.getParent());
                Files.write(marker, offered, StandardCharsets.UTF_8);
            } catch (IOException e) {
                found.add("data/bundled-types.txt could not be saved: " + e.getMessage());
            }
        }
    }

    /** Reads a file from the data folder, writing the bundled one first if missing, and adds new keys. */
    private YamlConfiguration loadMerged(String name, List<String> found) throws IOException {
        copyIfMissing(name);
        Path file = platform.dataFolder().resolve(name);
        YamlConfiguration y = read(file, found);
        YamlConfiguration defaults = bundled(name);
        if (name.equals("config.yml") && migrateLanguage(y, found)) {
            if (defaults != null) {
                y.setComments("language", defaults.getComments("language"));
            }
            try {
                y.save(file.toFile());
            } catch (IOException e) {
                found.add("config.yml could not be saved after changing 'language': " + e.getMessage());
            }
        }
        addMissing(y, defaults, file, found);
        return y;
    }

    /**
     * From 1.1.0 to 1.2.0, config.yml had a {@code language:} section that let each player read their own game
     * language. Now the whole server uses one language again, set as {@code language: <code>}. The section's
     * {@code default} becomes that language.
     */
    static boolean migrateLanguage(YamlConfiguration y, List<String> found) {
        if (!y.isConfigurationSection("language")) {
            return false;
        }
        String code = Languages.normalize(y.getString("language.default", Languages.FALLBACK));
        if (code.isEmpty()) {
            code = Languages.FALLBACK;
        }
        y.set("language", null);
        y.set("language", code);
        found.add("config.yml: the 'language:' section was replaced by 'language: " + code + "'. The whole server"
                + " now uses one language; to show players their own language, use a translation plugin such as"
                + " Triton.");
        return true;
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

    /** Entries of {@link #OWN_LISTS} that versions before data/bundled-list-entries.txt existed already offered. */
    static final List<String> OLD_LIST_ENTRIES = List.of("ammo.items.arrow", "ammo.items.spectral", "ammo.items.shell",
            "limits.tiers.vip", "limits.tiers.mvp", "limits.tiers.unlimited");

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
            } else {
                offered.addAll(OLD_LIST_ENTRIES);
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
            found.add(platform.dataFolder().relativize(file) + " has a format error; using the defaults for this file: " + firstLine(e.getMessage()));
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
