package tw.sunlittown.turrets;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.config.ConfigUpgrader;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.platform.Platform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The files in the plugin's data folder: writes the bundled ones when they are missing, adds settings a newer version
 * brought to the ones the owner has, and reads them.
 */
final class DataFiles implements TurretsCore.FileAccess {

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

    private final Platform platform;

    DataFiles(Platform platform) {
        this.platform = platform;
    }

    @Override
    public Path dataFolder() {
        return platform.dataFolder();
    }

    /** The .yml files of a folder in the data folder, by file name, in name order (none if there's no folder). */
    @Override
    public Map<String, YamlConfiguration> folder(String folder, List<String> found) throws IOException {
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
    Languages loadLanguages(YamlConfiguration config, List<String> found) throws IOException {
        Path langDir = platform.dataFolder().resolve("lang");
        for (String code : TurretsCore.BUNDLED_LANGS) {
            copyIfMissing("lang/" + code + ".yml");
        }
        Map<String, YamlConfiguration> bundled = new LinkedHashMap<>();
        for (String code : TurretsCore.BUNDLED_LANGS) {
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

    Languages bundledLanguagesOnly(List<String> found) {
        Map<String, YamlConfiguration> bundled = new LinkedHashMap<>();
        for (String code : TurretsCore.BUNDLED_LANGS) {
            YamlConfiguration b = bundled("lang/" + code + ".yml");
            bundled.put(code, b == null ? new YamlConfiguration() : b);
        }
        return new Languages(Map.of(), bundled, Languages.FALLBACK, found);
    }

    /**
     * Puts each bundled file of a folder (weapons/, turrets/) there once. A file the owner deleted afterwards is
     * not put back: data/&lt;marker&gt; remembers what was offered.
     */
    @Override
    public void offerBundled(String folder, List<String> bundledFiles, String markerName, List<String> found) throws IOException {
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
    YamlConfiguration loadMerged(String name, List<String> found) throws IOException {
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

    @Override
    public YamlConfiguration bundled(String path) {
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
