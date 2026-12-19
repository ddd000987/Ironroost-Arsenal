package tw.sunlittown.turrets.store;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Priority;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Saves turrets to {@code data/turrets.yml}. The text is made on the main thread and may be written on
 * another thread; the file is written to a temporary file first and then moved over the old one, and
 * the previous version is kept as {@code turrets.yml.bak}.
 */
public final class TurretStorage {

    public static final int DATA_VERSION = 1;

    private final Path file;
    private final Logger logger;
    /** Entries that couldn't be read; written back unchanged so nothing is lost. */
    private final Map<String, Map<String, Object>> unreadable = new java.util.LinkedHashMap<>();

    public TurretStorage(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public Path file() {
        return file;
    }

    /** Builds the file text for the given turrets. Main thread. */
    public String snapshot(Iterable<Turret> turrets) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("SunlitTurrets turret data. Don't edit this file by hand while the server is running."));
        y.set("data-version", DATA_VERSION);
        ConfigurationSection root = y.createSection("turrets");
        for (Map.Entry<String, Map<String, Object>> e : unreadable.entrySet()) {
            root.createSection(e.getKey(), e.getValue());
        }
        for (Turret t : turrets) {
            ConfigurationSection s = root.createSection(t.id().toString());
            s.set("type", t.typeId());
            s.set("owner", t.owner().toString());
            s.set("owner-name", t.ownerName());
            s.set("world", t.pos().world());
            s.set("x", t.pos().x());
            s.set("y", t.pos().y());
            s.set("z", t.pos().z());
            s.set("placed-at", t.placedAt());
            s.set("level", t.level());
            s.set("ammo", t.ammo());
            TargetSettings ts = t.settings();
            s.set("enabled", ts.enabled());
            for (TargetCategory c : TargetCategory.values()) {
                s.set("targets." + c.key(), ts.targets(c));
            }
            s.set("priority", ts.priority().name());
            if (!t.data().isEmpty()) {
                ConfigurationSection d = s.createSection("data");
                for (Map.Entry<String, String> e : t.data().entrySet()) {
                    d.set(e.getKey(), e.getValue());
                }
            }
        }
        return y.saveToString();
    }

    /** Writes a snapshot. Safe to call off the main thread. */
    public synchronized void write(String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        if (Files.exists(file)) {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Reads all turrets. If the file can't be read, tries the backup; if neither can, returns null so the
     * caller can refuse to overwrite the data.
     */
    public List<Turret> load(List<String> problems) {
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        try {
            return parse(Files.readString(file, StandardCharsets.UTF_8), problems);
        } catch (IOException | InvalidConfigurationException e) {
            logger.log(Level.SEVERE, "turrets.yml could not be read: " + e.getMessage());
            Path bak = file.resolveSibling(file.getFileName() + ".bak");
            if (Files.exists(bak)) {
                try {
                    List<Turret> fromBackup = parse(Files.readString(bak, StandardCharsets.UTF_8), problems);
                    problems.add("turrets.yml is broken; using the backup turrets.yml.bak (" + fromBackup.size() + " turrets)");
                    Files.copy(file, file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis()));
                    return fromBackup;
                } catch (IOException | InvalidConfigurationException e2) {
                    logger.log(Level.SEVERE, "turrets.yml.bak could not be read either: " + e2.getMessage());
                }
            }
            return null;
        }
    }

    List<Turret> parse(String text, List<String> problems) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        List<Turret> out = new ArrayList<>();
        unreadable.clear();
        ConfigurationSection root = y.getConfigurationSection("turrets");
        if (root == null) {
            return out;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) {
                problems.add("turrets.yml entry " + key + " has the wrong format, skipped");
                continue;
            }
            try {
                Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
                for (TargetCategory c : TargetCategory.values()) {
                    targets.put(c, s.getBoolean("targets." + c.key(), c == TargetCategory.MONSTERS));
                }
                TargetSettings ts = new TargetSettings(s.getBoolean("enabled", true), targets,
                        Priority.parse(s.getString("priority"), Priority.CLOSEST));
                String world = s.getString("world");
                if (world == null) {
                    throw new IllegalArgumentException("no world");
                }
                Turret t = new Turret(UUID.fromString(key), s.getString("type", "burst"),
                        UUID.fromString(s.getString("owner", "")), s.getString("owner-name", "?"),
                        new BlockPos(world, s.getInt("x"), s.getInt("y"), s.getInt("z")),
                        s.getLong("placed-at"), s.getInt("level", 1), s.getLong("ammo", 0), ts);
                ConfigurationSection d = s.getConfigurationSection("data");
                if (d != null) {
                    for (String k : d.getKeys(false)) {
                        t.data().put(k, d.getString(k));
                    }
                }
                out.add(t);
            } catch (RuntimeException e) {
                problems.add("turrets.yml entry " + key + " could not be read (" + e.getMessage() + "); skipped, but the data is not deleted");
                unreadable.put(key, s.getValues(false));
            }
        }
        return out;
    }
}
