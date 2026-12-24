package tw.sunlittown.ironroost.store;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The {@code storage:} section of config.yml. Read at start only: a change needs a restart, and moving data
 * from one kind of storage to another is done with {@code /ars migrate-storage}.
 *
 * @param sqliteFile      the SQLite file, relative to the plugin folder unless absolute
 * @param tablePrefix     put in front of every table name (both kinds of storage)
 * @param leaseSeconds    how long a server holds a player's data without renewing (shared database only)
 * @param renewSeconds    how often a server renews the players it holds
 * @param waitSeconds     how long a joining player waits for the server they came from to finish saving before
 *                        being told their data is still being synced (it keeps trying after that)
 * @param queueLimit      writes waiting for the database above which new placements are refused
 */
public record StorageSettings(
        StorageType type,
        String serverId,
        String sqliteFile,
        String host,
        int port,
        String database,
        String username,
        String password,
        Map<String, String> properties,
        String tablePrefix,
        int poolSize,
        int connectTimeoutSeconds,
        int leaseSeconds,
        int renewSeconds,
        int waitSeconds,
        int queueLimit) {

    /** The server-id every SQLite server has (a SQLite file belongs to one server). */
    public static final String STANDALONE = "standalone";

    private static final Pattern SERVER_ID = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_]{0,16}");

    public static final StorageSettings DEFAULTS = new StorageSettings(StorageType.SQLITE, STANDALONE,
            "data/ironroost.db", "localhost", 3306, "ironroost", "ironroost", "", Map.of(), "ir_", 4, 10, 30, 10, 10, 10_000);

    public StorageSettings {
        properties = Map.copyOf(properties);
    }

    /** True when several servers may share this database (MySQL/MariaDB): leases and hand-over are on. */
    public boolean shared() {
        return type == StorageType.MYSQL;
    }

    public Dialect dialect() {
        return Dialect.of(type);
    }

    public Path sqlitePath(Path dataFolder) {
        Path p = Path.of(sqliteFile);
        return p.isAbsolute() ? p : dataFolder.resolve(p).normalize();
    }

    /** A copy for the other kind of storage (the same settings otherwise); used by /ars migrate-storage. */
    public StorageSettings withType(StorageType other) {
        return new StorageSettings(other, serverId, sqliteFile, host, port, database, username, password, properties,
                tablePrefix, poolSize, connectTimeoutSeconds, leaseSeconds, renewSeconds, waitSeconds, queueLimit);
    }

    /** A copy with another server-id. */
    public StorageSettings withServerId(String id) {
        return new StorageSettings(type, id, sqliteFile, host, port, database, username, password, properties,
                tablePrefix, poolSize, connectTimeoutSeconds, leaseSeconds, renewSeconds, waitSeconds, queueLimit);
    }

    /** Where the data is, for messages (never the password). */
    public String describe() {
        return type == StorageType.SQLITE ? "SQLite " + sqliteFile
                : "MySQL/MariaDB " + host + ":" + port + "/" + database + " (tables " + tablePrefix + "*)";
    }

    /**
     * Reads config.yml's {@code storage:} section. A value that would put the data somewhere else than the server
     * owner meant (an unknown storage type, a bad server-id, SQLite with a server-id) is an error: the plugin then
     * doesn't start, rather than starting on an empty database.
     */
    public static StorageSettings read(ConfigurationSection s, List<String> problems) {
        StorageSettings d = DEFAULTS;
        if (s == null) {
            return d;
        }
        String rawType = s.getString("type", "sqlite");
        StorageType type = StorageType.parse(rawType);
        if (type == null) {
            ConfigProblems.error(problems, "config.yml storage.type: '" + rawType + "' is not sqlite or mysql");
            type = StorageType.SQLITE;
        }
        String serverId = s.getString("server-id", STANDALONE);
        serverId = serverId == null ? "" : serverId.trim();
        if (!SERVER_ID.matcher(serverId).matches()) {
            ConfigProblems.error(problems, "config.yml storage.server-id: '" + serverId
                    + "' must be 1 to 64 letters, digits, dots, dashes or underscores");
            serverId = STANDALONE;
        }
        if (type == StorageType.SQLITE && !serverId.equals(STANDALONE)) {
            ConfigProblems.error(problems, "config.yml storage.server-id is '" + serverId + "', but storage.type is sqlite."
                    + " A SQLite file can't be shared between servers, so its server-id must stay '" + STANDALONE + "'."
                    + " To share data between servers, set storage.type to mysql (see the comments in config.yml).");
        }
        if (type == StorageType.MYSQL && serverId.equalsIgnoreCase(STANDALONE)) {
            ConfigProblems.error(problems, "config.yml storage.server-id: every server sharing a MySQL/MariaDB database needs"
                    + " its own name (for example lobby or survival-1), not '" + STANDALONE + "'");
        }
        String prefix = s.getString("table-prefix", d.tablePrefix());
        if (prefix == null || !PREFIX.matcher(prefix).matches()) {
            ConfigProblems.error(problems, "config.yml storage.table-prefix: '" + prefix + "' may only have letters, digits and _ (at most 16)");
            prefix = d.tablePrefix();
        }
        ConfigurationSection sq = s.getConfigurationSection("sqlite");
        String file = sq == null ? d.sqliteFile() : sq.getString("file", d.sqliteFile());
        if (file == null || file.isBlank()) {
            file = d.sqliteFile();
        }
        ConfigurationSection my = s.getConfigurationSection("mysql");
        String host = d.host();
        int port = d.port();
        String database = d.database();
        String user = d.username();
        String password = d.password();
        int pool = d.poolSize();
        int timeout = d.connectTimeoutSeconds();
        Map<String, String> props = new LinkedHashMap<>();
        if (my != null) {
            host = my.getString("host", host);
            port = clamp(my.getInt("port", port), 1, 65535, "storage.mysql.port", problems);
            database = my.getString("database", database);
            user = my.getString("username", user);
            password = my.getString("password", password);
            pool = clamp(my.getInt("pool-size", pool), 1, 32, "storage.mysql.pool-size", problems);
            timeout = clamp(my.getInt("connect-timeout-seconds", timeout), 1, 120, "storage.mysql.connect-timeout-seconds", problems);
            ConfigurationSection p = my.getConfigurationSection("properties");
            if (p != null) {
                for (String k : p.getKeys(false)) {
                    props.put(k, String.valueOf(p.get(k)));
                }
            }
            if (database == null || !database.matches("[A-Za-z0-9_$-]{1,64}")) {
                if (type == StorageType.MYSQL) {
                    ConfigProblems.error(problems, "config.yml storage.mysql.database: '" + database + "' is not a database name");
                }
                database = d.database();
            }
        }
        ConfigurationSection l = s.getConfigurationSection("lease");
        int lease = d.leaseSeconds();
        int renew = d.renewSeconds();
        int wait = d.waitSeconds();
        if (l != null) {
            lease = clamp(l.getInt("seconds", lease), 10, 600, "storage.lease.seconds", problems);
            renew = clamp(l.getInt("renew-seconds", renew), 1, 300, "storage.lease.renew-seconds", problems);
            wait = clamp(l.getInt("wait-seconds", wait), 1, 300, "storage.lease.wait-seconds", problems);
        }
        if (renew * 2 > lease) {
            int fixed = Math.max(1, lease / 3);
            problems.add("config.yml storage.lease.renew-seconds: " + renew + " must be at most half of storage.lease.seconds ("
                    + lease + "), using " + fixed);
            renew = fixed;
        }
        int queue = clamp(s.getInt("write-queue-limit", d.queueLimit()), 100, 10_000_000, "storage.write-queue-limit", problems);
        return new StorageSettings(type, serverId, file, host == null ? d.host() : host, port, database,
                user == null ? "" : user, password == null ? "" : password, props, prefix, pool, timeout, lease, renew, wait, queue);
    }

    private static int clamp(int v, int min, int max, String key, List<String> problems) {
        if (v < min || v > max) {
            int fixed = Math.max(min, Math.min(max, v));
            problems.add("config.yml " + key + ": " + v + " is outside " + min + " to " + max + ", using " + fixed);
            return fixed;
        }
        return v;
    }
}
