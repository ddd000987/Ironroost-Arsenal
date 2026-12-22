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
        // Each statement is atomic on its own: the row is taken over only if it is this instance's or has gone quiet,
        // and a new row only if there is none. Two servers starting at the same moment with one server-id can't both
        // get through (a read followed by a write could let both in).
        boolean ours = db.read(c -> {
            String n = now();
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("servers") + " SET instance_id = ?, last_seen = " + n
                    + ", plugin_version = ?, config_fingerprint = ?, config_files = ?, enabled_features = ?"
                    + " WHERE server_id = ? AND (instance_id = ? OR " + n + " - last_seen >= ?)")) {
                int i = 1;
                ps.setString(i++, instanceId);
                i = bindNow(ps, i);
                ps.setString(i++, UnitRepository.cut(pluginVersion, 32));
                ps.setString(i++, fp.hash());
                ps.setString(i++, ConfigFingerprint.encode(fp.files()));
                ps.setString(i++, UnitRepository.cut(features, 255));
                ps.setString(i++, serverId);
                ps.setString(i++, instanceId);
                i = bindNow(ps, i);
                ps.setLong(i, aliveMillis);
                if (ps.executeUpdate() == 1) {
                    return true;
                }
            }
            try (PreparedStatement ps = c.prepareStatement(db.dialect().insertIgnore() + " INTO " + db.table("servers")
                    + " (server_id, instance_id, last_seen, plugin_version, config_fingerprint, config_files, enabled_features)"
                    + " VALUES (?, ?, " + n + ", ?, ?, ?, ?)")) {
                int i = 1;
                ps.setString(i++, serverId);
                ps.setString(i++, instanceId);
                i = bindNow(ps, i);
                ps.setString(i++, UnitRepository.cut(pluginVersion, 32));
                ps.setString(i++, fp.hash());
                ps.setString(i++, ConfigFingerprint.encode(fp.files()));
                ps.setString(i, UnitRepository.cut(features, 255));
                return ps.executeUpdate() == 1;
            }
        });
        if (ours) {
            return;
        }
        long age = db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT " + now() + " - last_seen FROM " + db.table("servers")
                    + " WHERE server_id = ?")) {
                int i = bindNow(ps, 1);
                ps.setString(i, serverId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            }
        });
        throw new DuplicateServerException(age);
    }

    /** Waits between looks at another instance's row (Thread::sleep on a server; tests move a clock instead). */
    @FunctionalInterface
    public interface Waiter {
        void sleep(long millis) throws InterruptedException;
    }

    /**
     * Like {@link #register}, but when the row belongs to another instance that wrote it less than
     * {@code aliveMillis} ago, watches it instead of refusing right away: a running server renews its row at least
     * twice in that time, so if the row stays as it was until it is {@code aliveMillis} old, its server has
     * stopped (crashed, or was killed without shutting down) and this one takes over. Hosting panels often restart
     * a crashed server within seconds, which used to leave the plugin disabled until someone restarted it by hand.
     * Refused as soon as the row changes (the other server is alive, or a third one took it).
     *
     * @param onWait told once, with the longest it will wait, when this start has to wait
     */
    public void registerWaiting(String serverId, String instanceId, String pluginVersion, ConfigFingerprint fp, String features,
                                long aliveMillis, Waiter waiter, java.util.function.LongConsumer onWait)
            throws SQLException, DuplicateServerException, InterruptedException {
        try {
            register(serverId, instanceId, pluginVersion, fp, features, aliveMillis);
            return;
        } catch (DuplicateServerException first) {
            Row seen = row(serverId);
            if (seen == null) {
                throw first;
            }
            boolean told = false;
            long waited = 0;
            // The row must age to aliveMillis; a little extra for clocks that tick unevenly. Never longer than that.
            long limit = aliveMillis + 2_000;
            while (true) {
                long left = aliveMillis - seen.ageMillis;
                if (left > 0) {
                    if (waited >= limit) {
                        throw new DuplicateServerException(seen.ageMillis);
                    }
                    if (!told) {
                        onWait.accept(left);
                        told = true;
                    }
                    long step = Math.min(Math.min(left + 250, 1_000), limit - waited);
                    waiter.sleep(step);
                    waited += step;
                    Row now = row(serverId);
                    if (now == null || !now.instanceId.equals(seen.instanceId) || now.lastSeen != seen.lastSeen) {
                        // renewed (alive), handed to someone else, or removed: not a crashed copy of this server
                        if (now != null && now.lastSeen == 0) {
                            register(serverId, instanceId, pluginVersion, fp, features, aliveMillis); // it shut down
                            return;
                        }
                        throw new DuplicateServerException(now == null ? 0 : now.ageMillis);
                    }
                    seen = now;
                    continue;
                }
                register(serverId, instanceId, pluginVersion, fp, features, aliveMillis);
                return;
            }
        }
    }

    private record Row(String instanceId, long lastSeen, long ageMillis) {
    }

    private Row row(String serverId) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT instance_id, last_seen, " + now() + " - last_seen FROM "
                    + db.table("servers") + " WHERE server_id = ?")) {
                int i = bindNow(ps, 1);
                ps.setString(i, serverId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new Row(rs.getString(1), rs.getLong(2), rs.getLong(3)) : null;
                }
            }
        });
    }

    /**
     * Refreshes this server's row (and fingerprint). False when the row now belongs to another instance (another
     * server started with the same server-id), or after {@link #goodbye}: a heartbeat still on its way while the
     * server stops must not make it look running again, or its next start would have to wait.
     */
    public boolean heartbeat(String serverId, String instanceId, ConfigFingerprint fp) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("servers") + " SET last_seen = " + now()
                    + ", config_fingerprint = ?, config_files = ? WHERE server_id = ? AND instance_id = ? AND last_seen > 0")) {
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
