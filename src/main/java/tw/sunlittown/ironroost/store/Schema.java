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
 * this plugin (another server already runs a newer Ironroost), it refuses to start rather than write data it
 * doesn't understand.
 *
 * <p>Never change a step once released: add a new one. The checksum of each step is stored, so a changed step
 * is noticed.
 */
public final class Schema {

    /** The newest version this plugin knows. */
    public static final int CURRENT = 1;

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
        throw new IllegalArgumentException("no schema step " + version);
    }

    /** The tables of the current version, in an order that can be copied (used by /ir migrate-storage). */
    public static final List<String> TABLES = List.of("profiles", "player_trust", "units", "turret_locations",
            "drone_ownership", "target_settings", "trust", "ammo_balances", "unit_extras");

    /** The version of the database, or 0 when it has no tables yet. */
    public static int version(Database db) throws SQLException {
        return db.read(c -> {
            if (!historyExists(c, db)) {
                return 0;
            }
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT MAX(version) FROM " + db.table("schema_history"))) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        });
    }

    /**
     * Brings the tables up to {@link #CURRENT}. Each step runs on its own and is recorded; a step that fails leaves
     * the earlier ones in place, so the next start goes on from there.
     */
    public static int upgrade(Database db, String pluginVersion) throws StorageException {
        try {
            db.read(c -> {
                if (!historyExists(c, db)) {
                    try (Statement st = c.createStatement()) {
                        st.execute("CREATE TABLE " + db.table("schema_history") + " (version INT NOT NULL PRIMARY KEY,"
                                + " applied_at BIGINT NOT NULL, checksum VARCHAR(64) NOT NULL, plugin_version VARCHAR(32) NOT NULL)"
                                + db.dialect().tableOptions());
                    }
                }
                return null;
            });
            int have = version(db);
            if (have > CURRENT) {
                throw new StorageException("The database (" + db.description() + ") was set up by a newer Ironroost (data version "
                        + have + "; this one knows up to " + CURRENT + "). Update Ironroost on this server to the same version"
                        + " as the others before starting it, so it doesn't write data it doesn't understand.");
            }
            for (int v = have + 1; v <= CURRENT; v++) {
                int version = v;
                List<String> statements = step(v, db.dialect());
                db.transaction(c -> {
                    try (Statement st = c.createStatement()) {
                        for (String sql : statements) {
                            st.execute(sql.replace("{p}", db.prefix()));
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("schema_history")
                            + " (version, applied_at, checksum, plugin_version) VALUES (?, " + db.dialect().nowMillis() + ", ?, ?)")) {
                        ps.setInt(1, version);
                        ps.setString(2, checksum(statements));
                        ps.setString(3, pluginVersion == null ? "?" : pluginVersion);
                        ps.executeUpdate();
                    }
                    return null;
                });
            }
            return have;
        } catch (SQLException e) {
            throw new StorageException("Setting up the tables in " + db.description() + " failed: " + e.getMessage(), e);
        }
    }

    private static boolean historyExists(Connection c, Database db) throws SQLException {
        String name = db.table("schema_history");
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
