package tw.sunlittown.ironroost.store;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Player leases in a shared database: at most one server at a time may change a player's own data (their drones,
 * profile and friends). A lease runs out by itself when the server holding it stops renewing (a crash), so the
 * player can carry on elsewhere. Every time here is the database's own clock, never a server's.
 *
 * <p>All methods talk to the database: never on the main thread.
 */
public final class LeaseRepository {

    /** Who holds a player's lease. {@code live} is false when it has run out (anyone may take it). */
    public record Lease(UUID owner, String serverId, String sessionId, long expiresAt, long revision, boolean live) {
    }

    private final Database db;
    /** For tests: a stand-in for the database clock. Null = the database's clock. */
    private final LongSupplier fixedNow;

    public LeaseRepository(Database db) {
        this(db, null);
    }

    /** {@code fixedNow} replaces the database clock (tests only). */
    public LeaseRepository(Database db, LongSupplier fixedNow) {
        this.db = db;
        this.fixedNow = fixedNow;
    }

    /** The SQL for "now", and whether it needs a parameter. */
    private String now() {
        return fixedNow == null ? db.dialect().nowMillis() : "?";
    }

    /** Binds the "now" parameter if there is one; returns the next parameter index. */
    private int bindNow(PreparedStatement ps, int index) throws SQLException {
        if (fixedNow != null) {
            ps.setLong(index, fixedNow.getAsLong());
            return index + 1;
        }
        return index;
    }

    /** The database's current time (milliseconds since 1970, UTC). */
    public long databaseNow() throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT " + now())) {
                bindNow(ps, 1);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    /**
     * Takes the player's lease for {@code serverId}, if nobody else holds a live one (this server may take it
     * over from an earlier session of its own). True when this server now holds it.
     */
    public boolean acquire(UUID owner, String serverId, String sessionId, long leaseMillis) throws SQLException {
        // Two statements, each on its own (not one transaction): the conditional UPDATE and INSERT IGNORE are each
        // atomic, which is all this needs; wrapping them in one transaction lets InnoDB's gap locks deadlock when
        // several servers ask for the same new player at once.
        return db.read(c -> {
            String n = now();
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("player_leases") + " SET server_id = ?, session_id = ?,"
                    + " expires_at = " + n + " + ?, revision = revision + 1 WHERE owner_uuid = ? AND (server_id = ? OR expires_at < " + n + ")")) {
                int i = 1;
                ps.setString(i++, serverId);
                ps.setString(i++, sessionId);
                i = bindNow(ps, i);
                ps.setLong(i++, leaseMillis);
                ps.setString(i++, owner.toString());
                ps.setString(i++, serverId);
                bindNow(ps, i);
                if (ps.executeUpdate() == 1) {
                    return true;
                }
            }
            return insert(c, owner, serverId, sessionId, leaseMillis);
        });
    }

    private boolean insert(Connection c, UUID owner, String serverId, String sessionId, long leaseMillis) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(db.dialect().insertIgnore() + " INTO " + db.table("player_leases")
                + " (owner_uuid, server_id, session_id, expires_at, revision) VALUES (?, ?, ?, " + now() + " + ?, 1)")) {
            int i = 1;
            ps.setString(i++, owner.toString());
            ps.setString(i++, serverId);
            ps.setString(i++, sessionId);
            i = bindNow(ps, i);
            ps.setLong(i, leaseMillis);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Extends a lease this session holds. False when it doesn't hold it any more (it ran out, or another server
     * took it): this server must then stop writing that player's data.
     */
    public boolean renew(UUID owner, String serverId, String sessionId, long leaseMillis) throws SQLException {
        return db.read(c -> {
            String n = now();
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("player_leases") + " SET expires_at = " + n
                    + " + ?, revision = revision + 1 WHERE owner_uuid = ? AND server_id = ? AND session_id = ? AND expires_at >= " + n)) {
                int i = bindNow(ps, 1);
                ps.setLong(i++, leaseMillis);
                ps.setString(i++, owner.toString());
                ps.setString(i++, serverId);
                ps.setString(i++, sessionId);
                bindNow(ps, i);
                return ps.executeUpdate() == 1;
            }
        });
    }

    /** Gives up a lease this session holds (it runs out at once). False if it wasn't held by this session. */
    public boolean release(UUID owner, String serverId, String sessionId) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("player_leases") + " SET expires_at = 0,"
                    + " revision = revision + 1 WHERE owner_uuid = ? AND server_id = ? AND session_id = ?")) {
                ps.setString(1, owner.toString());
                ps.setString(2, serverId);
                ps.setString(3, sessionId);
                return ps.executeUpdate() == 1;
            }
        });
    }

    /** Gives up every lease the server holds (at shutdown). Returns how many. */
    public int releaseAll(String serverId) throws SQLException {
        return db.read(c -> {
            String n = now();
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("player_leases") + " SET expires_at = 0,"
                    + " revision = revision + 1 WHERE server_id = ? AND expires_at >= " + n)) {
                ps.setString(1, serverId);
                bindNow(ps, 2);
                return ps.executeUpdate();
            }
        });
    }

    /** Who holds the player's lease, if anyone ever did. */
    public Optional<Lease> holder(UUID owner) throws SQLException {
        return db.read(c -> {
            String n = now();
            try (PreparedStatement ps = c.prepareStatement("SELECT server_id, session_id, expires_at, revision, " + n
                    + " FROM " + db.table("player_leases") + " WHERE owner_uuid = ?")) {
                int i = bindNow(ps, 1);
                ps.setString(i, owner.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    long expires = rs.getLong(3);
                    return Optional.of(new Lease(owner, rs.getString(1), rs.getString(2), expires, rs.getLong(4), expires >= rs.getLong(5)));
                }
            }
        });
    }

    /** The players whose live lease the server holds. */
    public List<UUID> heldBy(String serverId) throws SQLException {
        return db.read(c -> {
            String n = now();
            List<UUID> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT owner_uuid FROM " + db.table("player_leases")
                    + " WHERE server_id = ? AND expires_at >= " + n + " ORDER BY owner_uuid")) {
                ps.setString(1, serverId);
                bindNow(ps, 2);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(UUID.fromString(rs.getString(1)));
                    }
                }
            }
            return out;
        });
    }
}
