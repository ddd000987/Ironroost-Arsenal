package tw.sunlittown.turrets.store;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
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
import java.util.LinkedHashMap;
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
        y.options().setHeader(List.of("Ironroost-Arsenal turret data. Don't edit this file by hand while the server is running."));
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
            StringBuilder stock = new StringBuilder();
            for (AmmoAccount.Entry e : t.ammoAccount().entries()) {
                stock.append(stock.isEmpty() ? "" : ";").append(e.source()).append(':').append(e.rounds());
            }
            TargetSettings ts = t.settings();
            s.set("enabled", ts.enabled());
            for (TargetCategory c : TargetCategory.values()) {
                s.set("targets." + c.key(), ts.targets(c));
            }
            s.set("priority", ts.priority().name());
            if (!t.data().isEmpty() || !stock.isEmpty()) {
                ConfigurationSection d = s.createSection("data");
                for (Map.Entry<String, String> e : t.data().entrySet()) {
                    d.set(e.getKey(), e.getValue());
                }
                if (!stock.isEmpty()) {
                    d.set(AMMO_STOCK_KEY, stock.toString());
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
                ConfigurationSection d = s.getConfigurationSection("data");
                String stock = d == null ? null : d.getString(AMMO_STOCK_KEY);
                Turret t = new Turret(UUID.fromString(key), s.getString("type", "burst"),
                        UUID.fromString(s.getString("owner", "")), s.getString("owner-name", "?"),
                        new BlockPos(world, s.getInt("x"), s.getInt("y"), s.getInt("z")),
                        s.getLong("placed-at"), s.getInt("level", 1),
                        AmmoAccount.of(ammo(stock, Math.max(0, s.getLong("ammo", 0)))), ts);
                if (d != null) {
                    for (String k : d.getKeys(false)) {
                        if (!k.equals(AMMO_STOCK_KEY)) {
                            t.data().put(k, d.getString(k));
                        }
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

    /** Where the old file kept a turret's rounds by kind ({@code "arrow:32;shell:160"}). */
    public static final String AMMO_STOCK_KEY = "ammo-stock";

    /**
     * The rounds by kind from the old file. When the kinds don't add up to the turret's total, the difference is free
     * rounds (more) or is taken from free rounds first (less), as the old plugin did.
     */
    static List<AmmoAccount.Entry> ammo(String stock, long total) {
        Map<String, Long> rounds = new LinkedHashMap<>();
        if (stock != null) {
            for (String part : stock.split(";")) {
                int c = part.lastIndexOf(':');
                if (c <= 0) {
                    continue;
                }
                try {
                    long n = Long.parseLong(part.substring(c + 1).trim());
                    if (n > 0) {
                        rounds.merge(part.substring(0, c).trim(), n, Math::addExact);
                    }
                } catch (NumberFormatException ignored) {
                    // a broken part is dropped
                }
            }
        }
        long known = rounds.values().stream().mapToLong(Long::longValue).sum();
        if (total > known) {
            rounds.merge(AmmoCatalog.FREE, total - known, Long::sum);
        } else if (total < known) {
            long left = known - total;
            List<String> order = new ArrayList<>();
            order.add(AmmoCatalog.FREE);
            order.addAll(rounds.keySet());
            for (String k : order) {
                long have = rounds.getOrDefault(k, 0L);
                long n = Math.min(have, left);
                if (n > 0) {
                    left -= n;
                    if (have - n > 0) {
                        rounds.put(k, have - n);
                    } else {
                        rounds.remove(k);
                    }
                }
            }
        }
        List<AmmoAccount.Entry> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : rounds.entrySet()) {
            out.add(new AmmoAccount.Entry(e.getKey(), e.getValue(), !AmmoCatalog.FREE.equals(e.getKey())));
        }
        return out;
    }
}
