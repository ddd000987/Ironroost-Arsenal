package tw.sunlittown.turrets;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.config.ConfigUpgrader;
import tw.sunlittown.ironroost.store.StorageSettings;
import tw.sunlittown.ironroost.weapon.DroneTypeLoader;
import tw.sunlittown.ironroost.weapon.StatLayers;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.ironroost.weapon.WeaponLoader;
import tw.sunlittown.ironroost.weapon.WeaponRegistry;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.ammo.AmmoConfig;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TurretFiles;
import tw.sunlittown.turrets.type.TypeLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and checks all of the plugin's files for a start or a reload, without changing anything in use. */
final class FilesReader {

    /** Everything read from the files, checked, and not in use yet. */
    record Loaded(YamlConfiguration config, Settings settings, Languages languages, YamlConfiguration menus,
                  Map<String, WeaponDef> weapons, Map<String, TurretType> types, Map<String, UnitTypeDef> drones,
                  ConfigProblems problems, StorageSettings storage, ConfigProblems storageProblems,
                  AmmoConfig ammoConfig, AmmoCatalog ammoCatalog, Map<String, AmmoRules> turretAmmo,
                  Map<String, AmmoRules> droneAmmo, List<Runnable> extras) {
    }

    /** What is in use now, kept for a file that can't be read (null where nothing was read yet). */
    record InUse(Settings settings, Languages languages, AmmoConfig ammoConfig, AmmoCatalog ammoCatalog, long catalogVersion) {
    }

    private final Platform platform;
    private final DataFiles files;
    private final WeaponRegistry weapons;
    private final List<TurretsCore.ExtraFiles> extraFiles;

    FilesReader(Platform platform, DataFiles files, WeaponRegistry weapons, List<TurretsCore.ExtraFiles> extraFiles) {
        this.platform = platform;
        this.files = files;
        this.weapons = weapons;
        this.extraFiles = extraFiles;
    }

    /**
     * Reads and checks every file without changing anything in use. Missing files are written from the bundled
     * ones, files are brought up to the current layout (see {@link ConfigUpgrader}) and new settings added to
     * them; that is the only thing written.
     */
    Loaded read(InUse now) {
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
            config = files.loadMerged("config.yml", found);
            if (found.hasErrors()) {
                // the bundled settings stand in for it, but not for where the data is: that would be another database
                ConfigProblems.error(storageFound, String.join(" / ", found.errors()));
            }
            readSettings = Settings.read(config, found);
            readStorage = StorageSettings.read(config.getConfigurationSection("storage"), storageFound);
            readLanguages = files.loadLanguages(config, found);
            menuYaml = files.loadMerged("menus.yml", found);

            files.offerBundled("weapons", TurretsCore.BUNDLED_WEAPONS, "bundled-weapons.txt", found);
            files.offerBundled("turrets", TurretsCore.BUNDLED_TURRETS, "bundled-turrets.txt", found);
            files.offerBundled("drones", TurretsCore.BUNDLED_DRONES, "bundled-drones.txt", found);
            ConfigurationSection globals = config.getConfigurationSection("unit-defaults");
            if (globals != null) {
                StatLayers.base(List.of(new StatLayers.Layer(globals, "config.yml unit-defaults")), found);
            }
            readWeapons = new WeaponLoader(weapons).load(files.folder("weapons", found), found);
            Map<String, WeaponDef> w = readWeapons;
            Map<String, YamlConfiguration> turretFiles = files.folder("turrets", found);
            for (Map.Entry<String, YamlConfiguration> e : turretFiles.entrySet()) {
                YamlConfiguration jar = TurretsCore.BUNDLED_TURRETS.contains(e.getKey()) ? files.bundled("turrets/" + e.getKey()) : null;
                if (TurretFiles.upgrade(e.getKey(), e.getValue(), jar, found)) {
                    TurretFiles.save(dir, e.getKey(), e.getValue(), found);
                }
            }
            readTypes = new TypeLoader(platform::isPlaceableBlock, w::get, weapons::behavior, globals)
                    .load(turretFiles, readSettings.targeting(), found);
            if (readTypes.isEmpty()) {
                found.add("turrets/ has no usable turret type");
            }
            readDrones = new DroneTypeLoader(w::get, weapons::behavior).load(files.folder("drones", found), globals, found);

            // ammo: the kinds of ammo.yml, then every unit type's rules checked against them (an unknown kind is an
            // error that refuses the reload, never a reason to take every kind)
            readAmmoConfig = AmmoConfig.read(config, found);
            readCatalog = AmmoCatalog.read(files.loadMerged(AmmoCatalog.FILE, found), platform.inventories()::isItem, found);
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
            UnitCatalog pendingCatalog = new UnitCatalog(now.catalogVersion() + 1, readWeapons, pendingUnits);
            TurretsCore.FileAccess loadAccess = new TurretsCore.FileAccess() {
                public Path dataFolder() { return files.dataFolder(); }
                public Map<String, YamlConfiguration> folder(String folder, List<String> f) throws IOException { return files.folder(folder, f); }
                public void offerBundled(String folder, List<String> fs, String marker, List<String> f) throws IOException { files.offerBundled(folder, fs, marker, f); }
                public YamlConfiguration bundled(String path) { return files.bundled(path); }
                public UnitCatalog unitCatalog() { return pendingCatalog; }
            };
            for (TurretsCore.ExtraFiles extra : extraFiles) {
                readExtras.add(extra.read(loadAccess, config, readCatalog, found));
            }
        } catch (IOException e) {
            ConfigProblems.error(found, "Reading the settings failed: " + e.getMessage());
            if (readSettings == null) {
                ConfigProblems.error(storageFound, "config.yml could not be read: " + e.getMessage());
            }
        }
        if (readSettings == null) {
            readSettings = now.settings() != null ? now.settings() : Settings.read(new YamlConfiguration(), found);
        }
        if (readLanguages == null) {
            readLanguages = now.languages() != null ? now.languages() : files.bundledLanguagesOnly(found);
        }
        if (readAmmoConfig == null) {
            readAmmoConfig = now.ammoConfig() != null ? now.ammoConfig() : AmmoConfig.read(new YamlConfiguration(), found);
        }
        if (readCatalog == null) {
            readCatalog = now.ammoCatalog();
        }
        return new Loaded(config, readSettings, readLanguages, menuYaml, readWeapons, readTypes, readDrones, found, readStorage,
                storageFound, readAmmoConfig, readCatalog, readTurretAmmo, readDroneAmmo, readExtras);
    }

    /**
     * A reload may not change what an ammo kind already in use is: its rounds per item, its item or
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
}
