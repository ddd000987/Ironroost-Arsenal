package tw.sunlittown.ironroost.store;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.List;

/**
 * The tables, and how each version of them is made from the one before. {@code schema_history} records every
 * version applied. A server only upgrades the database to versions it knows; when the database is newer than
 * this plugin (another server already runs a newer Ironroost-Arsenal), it refuses to start rather than write data it
 * doesn't understand.
 *
 * <p>Never change a step once released: add a new one. The checksum of each step is stored, so a changed step
 * is noticed.
 */
public final class Schema {

    /** The newest version this plugin knows. */
    public static final int CURRENT = 4;

    private Schema() {
    }

    /** The statements of one version. {@code {p}} is the table prefix. */
    static List<String> step(int version, Dialect d) {
        String b = d.bool();
        String t = d.text();
        String o = d.tableOptions();
        if (version == 1) {
            return List.of(
                    "CREATE TABLE {p}servers (server_id VARCHAR(64) NOT NULL PRIMARY KEY, instance_id VARCHAR(36) NOT NULL,"
                            + " last_seen BIGINT NOT NULL, plugin_version VARCHAR(32) NOT NULL, config_fingerprint VARCHAR(64) NOT NULL,"
                            + " config_files " + t + " NOT NULL, enabled_features VARCHAR(255) NOT NULL)" + o,
                    "CREATE TABLE {p}profiles (owner_uuid VARCHAR(36) NOT NULL PRIMARY KEY, group_id VARCHAR(64),"
                            + " last_drone_type VARCHAR(64), resume_requested " + b + " NOT NULL, revision BIGINT NOT NULL)" + o,
                    "CREATE TABLE {p}player_leases (owner_uuid VARCHAR(36) NOT NULL PRIMARY KEY, server_id VARCHAR(64) NOT NULL,"
                            + " session_id VARCHAR(36) NOT NULL, expires_at BIGINT NOT NULL, revision BIGINT NOT NULL)" + o,
                    "CREATE TABLE {p}units (unit_uuid VARCHAR(36) NOT NULL PRIMARY KEY, kind VARCHAR(16) NOT NULL,"
                            + " type_id VARCHAR(64) NOT NULL, owner_uuid VARCHAR(36) NOT NULL, owner_name VARCHAR(64) NOT NULL,"
                            + " level INT NOT NULL, enabled " + b + " NOT NULL, damage_taken DOUBLE NOT NULL, wear_progress BIGINT NOT NULL,"
                            + " deleted " + b + " NOT NULL, revision BIGINT NOT NULL, updated_at BIGINT NOT NULL,"
                            + " updated_by VARCHAR(64) NOT NULL)" + o,
                    "CREATE INDEX {p}units_owner ON {p}units (owner_uuid)",
                    "CREATE TABLE {p}turret_locations (unit_uuid VARCHAR(36) NOT NULL PRIMARY KEY, server_id VARCHAR(64) NOT NULL,"
                            + " world_uuid VARCHAR(36), world_name VARCHAR(128) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL,"
                            + " placed_at BIGINT NOT NULL, CONSTRAINT {p}turret_block UNIQUE (server_id, world_name, x, y, z))" + o,
                    "CREATE TABLE {p}drone_ownership (unit_uuid VARCHAR(36) NOT NULL PRIMARY KEY, owner_uuid VARCHAR(36) NOT NULL,"
                            + " type_id VARCHAR(64) NOT NULL, unlocked " + b + " NOT NULL,"
                            + " CONSTRAINT {p}drone_owner_type UNIQUE (owner_uuid, type_id))" + o,
                    "CREATE TABLE {p}target_settings (unit_uuid VARCHAR(36) NOT NULL, setting_key VARCHAR(64) NOT NULL,"
                            + " setting_value VARCHAR(255) NOT NULL, PRIMARY KEY (unit_uuid, setting_key))" + o,
                    "CREATE TABLE {p}trust (unit_uuid VARCHAR(36) NOT NULL, member_uuid VARCHAR(36) NOT NULL,"
                            + " member_name VARCHAR(64) NOT NULL, position INT NOT NULL, permissions VARCHAR(255) NOT NULL,"
                            + " PRIMARY KEY (unit_uuid, member_uuid))" + o,
                    "CREATE TABLE {p}player_trust (owner_uuid VARCHAR(36) NOT NULL, member_uuid VARCHAR(36) NOT NULL,"
                            + " member_name VARCHAR(64) NOT NULL, permissions VARCHAR(255) NOT NULL, PRIMARY KEY (owner_uuid, member_uuid))" + o,
                    "CREATE TABLE {p}ammo_balances (unit_uuid VARCHAR(36) NOT NULL, source_id VARCHAR(64) NOT NULL,"
                            + " position INT NOT NULL, rounds BIGINT NOT NULL, withdrawable " + b + " NOT NULL,"
                            + " PRIMARY KEY (unit_uuid, source_id))" + o,
                    "CREATE TABLE {p}unit_extras (unit_uuid VARCHAR(36) NOT NULL, extra_key VARCHAR(64) NOT NULL,"
                            + " extra_value " + t + " NOT NULL, PRIMARY KEY (unit_uuid, extra_key))" + o);
        }
        if (version == 2) {
            // what one item of each ammo kind was worth at the last start (AmmoRates)
            return List.of("CREATE TABLE {p}ammo_rates (source_id VARCHAR(64) NOT NULL PRIMARY KEY, rounds BIGINT NOT NULL,"
                    + " material VARCHAR(64) NOT NULL, updated_at BIGINT NOT NULL)" + o);
        }
        if (version == 3) {
            // whether a player installed the resource pack themselves (PackChoice)
            return List.of("ALTER TABLE {p}profiles ADD COLUMN pack_choice VARCHAR(16)");
        }
        if (version == 4) {
            // turrets have no trusted list of their own any more: a player's one list (player_trust) counts for all of them
            return List.of("DROP TABLE IF EXISTS {p}trust");
        }
        throw new IllegalArgumentException("no schema step " + version);
    }

    /** The tables of the current version, in an order that can be copied (used by /ars migrate-storage). */
    public static final List<String> TABLES = List.of("profiles", "player_trust", "units", "turret_locations",
            "drone_ownership", "target_settings", "ammo_balances", "unit_extras", "ammo_rates");

    /** The version of the database, or 0 when it has no tables yet. */
    public static int version(Database db) throws SQLException {
        return db.read(c -> historyExists(c, db) ? version(c, db) : 0);
    }

    private static int version(Connection c, Database db) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT MAX(version) FROM " + db.table("schema_history"))) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /**
     * Brings the tables up to {@link #CURRENT}. Each step runs on its own and is recorded. In MySQL/MariaDB, where
     * {@code CREATE TABLE} can't be rolled back, servers starting at the same moment take turns (a named lock), and a
     * step skips the tables, indexes and columns an interrupted earlier try already made, so a half-done step is finished on
     * the next start instead of failing forever.
     */
    public static int upgrade(Database db, String pluginVersion) throws StorageException {
        try {
            return db.read(c -> {
                boolean locked = lock(c, db);
                try {
                    return upgrade(c, db, pluginVersion);
                } finally {
                    if (locked) {
                        unlock(c, db);
                    }
                }
            });
        } catch (SQLException e) {
            throw new StorageException("Setting up the tables in " + db.description() + " failed: " + e.getMessage(), e);
        } catch (UncheckedStorageException e) {
            throw e.getCause();
        }
    }

    /** Carries a StorageException out of a {@link Database.Work}. */
    private static final class UncheckedStorageException extends RuntimeException {
        UncheckedStorageException(StorageException e) {
            super(e);
        }

        @Override
        public synchronized StorageException getCause() {
            return (StorageException) super.getCause();
        }
    }

    static final int LOCK_SECONDS = 60;

    /** The name of the MySQL lock servers take turns with (at most 64 characters). */
    static String lockName(Database db) {
        return ("ironroost." + db.prefix() + "schema");
    }

    private static boolean lock(Connection c, Database db) throws SQLException {
        if (db.dialect() != Dialect.MYSQL) {
            return false; // a SQLite file has one server
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            ps.setString(1, lockName(db));
            ps.setInt(2, LOCK_SECONDS);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 1) {
                    throw new SQLException("another server has been setting up the tables for over " + LOCK_SECONDS
                            + " seconds; try again when it has started");
                }
            }
        }
        return true;
    }

    private static void unlock(Connection c, Database db) {
        try (PreparedStatement ps = c.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, lockName(db));
            ps.executeQuery().close();
        } catch (SQLException ignored) {
            // the lock goes with the connection anyway
        }
    }

    private static int upgrade(Connection c, Database db, String pluginVersion) throws SQLException {
        if (!historyExists(c, db)) {
            try (Statement st = c.createStatement()) {
                st.execute("CREATE TABLE " + db.table("schema_history") + " (version INT NOT NULL PRIMARY KEY,"
                        + " applied_at BIGINT NOT NULL, checksum VARCHAR(64) NOT NULL, plugin_version VARCHAR(32) NOT NULL)"
                        + db.dialect().tableOptions());
            }
        }
        int have = version(c, db);
        if (have > CURRENT) {
            throw new UncheckedStorageException(new StorageException("The database (" + db.description()
                    + ") was set up by a newer Ironroost-Arsenal (data version " + have + "; this one knows up to " + CURRENT
                    + "). Update Ironroost-Arsenal on this server to the same version as the others before starting it, so it"
                    + " doesn't write data it doesn't understand."));
        }
        for (int v = have + 1; v <= CURRENT; v++) {
            List<String> statements = step(v, db.dialect());
            c.setAutoCommit(false);
            try {
                try (Statement st = c.createStatement()) {
                    for (String sql : statements) {
                        String real = sql.replace("{p}", db.prefix());
                        if (!alreadyMade(c, db, real)) {
                            st.execute(real);
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("schema_history")
                        + " (version, applied_at, checksum, plugin_version) VALUES (?, " + db.dialect().nowMillis() + ", ?, ?)")) {
                    ps.setInt(1, v);
                    ps.setString(2, checksum(statements));
                    ps.setString(3, pluginVersion == null ? "?" : pluginVersion);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                try {
                    c.rollback();
                } catch (SQLException rollback) {
                    e.addSuppressed(rollback);
                }
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        return have;
    }

    private static final java.util.regex.Pattern CREATE_TABLE = java.util.regex.Pattern.compile("^CREATE TABLE (\\w+) ");
    private static final java.util.regex.Pattern CREATE_INDEX = java.util.regex.Pattern.compile("^CREATE INDEX (\\w+) ON (\\w+) ");

    private static final java.util.regex.Pattern ADD_COLUMN = java.util.regex.Pattern.compile("^ALTER TABLE (\\w+) ADD COLUMN (\\w+) ");

    /** True for a statement whose table, index or column is already there (from an interrupted try). */
    static boolean alreadyMade(Connection c, Database db, String sql) throws SQLException {
        java.util.regex.Matcher t = CREATE_TABLE.matcher(sql);
        if (t.find()) {
            return tableExists(c, t.group(1));
        }
        java.util.regex.Matcher a = ADD_COLUMN.matcher(sql);
        if (a.find()) {
            try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, a.group(1), null)) {
                while (rs.next()) {
                    if (rs.getString("TABLE_NAME").equalsIgnoreCase(a.group(1))
                            && rs.getString("COLUMN_NAME").equalsIgnoreCase(a.group(2))) {
                        return true;
                    }
                }
            }
            return false;
        }
        java.util.regex.Matcher i = CREATE_INDEX.matcher(sql);
        if (i.find()) {
            if (!tableExists(c, i.group(2))) {
                return false;
            }
            try (ResultSet rs = c.getMetaData().getIndexInfo(c.getCatalog(), null, i.group(2), false, false)) {
                while (rs.next()) {
                    if (i.group(1).equalsIgnoreCase(rs.getString("INDEX_NAME"))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean historyExists(Connection c, Database db) throws SQLException {
        return tableExists(c, db.table("schema_history"));
    }

    private static boolean tableExists(Connection c, String name) throws SQLException {
        try (ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, name, new String[] {"TABLE"})) {
            while (rs.next()) {
                if (rs.getString("TABLE_NAME").equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    static String checksum(List<String> statements) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String s : statements) {
                md.update(s.getBytes(StandardCharsets.UTF_8));
                md.update((byte) '\n');
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
