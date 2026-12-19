package tw.sunlittown.ironroost.store;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * The servers sharing a database: each server writes its row at start and then regularly (a heartbeat), with its
 * settings fingerprint. Used to refuse a second server with the same server-id and to warn when servers use
 * different weapon or unit files. Times are the database's clock.
 */
public final class ServerRegistry {

    /** One server's row; {@code ageMillis} is how long ago it last wrote it. */
    public record ServerRow(String serverId, String instanceId, long lastSeen, long ageMillis, String pluginVersion,
                            String fingerprint, Map<String, String> files, String features) {
    }

    /** Another running server already uses this server-id. */
    public static final class DuplicateServerException extends Exception {
        private final long ageMillis;

        DuplicateServerException(long ageMillis) {
            super("duplicate server-id");
            this.ageMillis = ageMillis;
        }

        /** How long ago the other server last wrote its row. */
        public long ageMillis() {
            return ageMillis;
        }
    }

    private final Database db;
    private final LongSupplier fixedNow;

    public ServerRegistry(Database db) {
        this(db, null);
    }

    /** {@code fixedNow} replaces the database clock (tests only). */
    public ServerRegistry(Database db, LongSupplier fixedNow) {
        this.db = db;
        this.fixedNow = fixedNow;
    }

    private String now() {
        return fixedNow == null ? db.dialect().nowMillis() : "?";
    }

    private int bindNow(PreparedStatement ps, int i) throws SQLException {
        if (fixedNow != null) {
            ps.setLong(i, fixedNow.getAsLong());
            return i + 1;
        }
        return i;
    }

    /**
     * Writes this server's row. Refused when another instance wrote the same server-id less than
     * {@code aliveMillis} ago (two servers with one server-id would change each other's turrets).
     */
    public void register(String serverId, String instanceId, String pluginVersion, ConfigFingerprint fp, String features,
                         long aliveMillis) throws SQLException, DuplicateServerException {
        Long dup = db.transaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT instance_id, " + now() + " - last_seen FROM "
                    + db.table("servers") + " WHERE server_id = ?")) {
                int i = bindNow(ps, 1);
                ps.setString(i, serverId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        long age = rs.getLong(2);
                        if (!rs.getString(1).equals(instanceId) && age < aliveMillis) {
                            return age;
                        }
                    }
                }
            }
            int changed;
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("servers") + " SET instance_id = ?, last_seen = " + now()
                    + ", plugin_version = ?, config_fingerprint = ?, config_files = ?, enabled_features = ? WHERE server_id = ?")) {
                int i = 1;
                ps.setString(i++, instanceId);
                i = bindNow(ps, i);
                ps.setString(i++, pluginVersion);
                ps.setString(i++, fp.hash());
                ps.setString(i++, ConfigFingerprint.encode(fp.files()));
                ps.setString(i++, UnitRepository.cut(features, 255));
                ps.setString(i, serverId);
                changed = ps.executeUpdate();
            }
            if (changed == 0) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("servers") + " (server_id, instance_id, last_seen,"
                        + " plugin_version, config_fingerprint, config_files, enabled_features) VALUES (?, ?, " + now() + ", ?, ?, ?, ?)")) {
                    int i = 1;
                    ps.setString(i++, serverId);
                    ps.setString(i++, instanceId);
                    i = bindNow(ps, i);
                    ps.setString(i++, pluginVersion);
                    ps.setString(i++, fp.hash());
                    ps.setString(i++, ConfigFingerprint.encode(fp.files()));
                    ps.setString(i, UnitRepository.cut(features, 255));
                    ps.executeUpdate();
                }
            }
            return null;
        });
        if (dup != null) {
            throw new DuplicateServerException(dup);
        }
    }

    /**
     * Refreshes this server's row (and fingerprint). False when the row now belongs to another instance: another
     * server started with the same server-id.
     */
    public boolean heartbeat(String serverId, String instanceId, ConfigFingerprint fp) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("servers") + " SET last_seen = " + now()
                    + ", config_fingerprint = ?, config_files = ? WHERE server_id = ? AND instance_id = ?")) {
                int i = bindNow(ps, 1);
                ps.setString(i++, fp.hash());
                ps.setString(i++, ConfigFingerprint.encode(fp.files()));
                ps.setString(i++, serverId);
                ps.setString(i, instanceId);
                return ps.executeUpdate() == 1;
            }
        });
    }

    /** Marks this server as stopped, so starting it again right away isn't taken for a duplicate. */
    public void goodbye(String serverId, String instanceId) throws SQLException {
        db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("servers") + " SET last_seen = 0"
                    + " WHERE server_id = ? AND instance_id = ?")) {
                ps.setString(1, serverId);
                ps.setString(2, instanceId);
                return ps.executeUpdate();
            }
        });
    }

    /** Every other server that wrote its row less than {@code withinMillis} ago. */
    public List<ServerRow> others(String serverId, long withinMillis) throws SQLException {
        return db.read(c -> {
            List<ServerRow> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT server_id, instance_id, last_seen, " + now() + " - last_seen,"
                    + " plugin_version, config_fingerprint, config_files, enabled_features FROM " + db.table("servers")
                    + " WHERE server_id <> ? ORDER BY server_id")) {
                int i = bindNow(ps, 1);
                ps.setString(i, serverId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        long age = rs.getLong(4);
                        if (age < withinMillis) {
                            out.add(new ServerRow(rs.getString(1), rs.getString(2), rs.getLong(3), age, rs.getString(5),
                                    rs.getString(6), ConfigFingerprint.decode(rs.getString(7)), rs.getString(8)));
                        }
                    }
                }
            }
            return out;
        });
    }
}
