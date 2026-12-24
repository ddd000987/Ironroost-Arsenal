package tw.sunlittown.ironroost.store;

import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.UnitRecord.AmmoBalance;
import tw.sunlittown.ironroost.store.UnitRecord.TrustEntry;
import tw.sunlittown.ironroost.store.UnitRecord.TurretLocation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads and writes units, the same way for SQLite and MySQL/MariaDB. Writes only ever happen when the stored
 * revision is the one the writer expects (optimistic locking): a write that finds another revision changes nothing
 * and reports {@link WriteResult#STALE}, so a slow or late write never overwrites a newer one. A removed unit
 * stays as a marked row (a tombstone) with a higher revision, so no late write can bring it back.
 *
 * <p>Every method talks to the database: call them off the main thread (except at start and stop). A failure
 * is an {@link SQLException}, never an empty answer, so a broken read is never taken for "no data".
 */
public final class UnitRepository {

    private final Database db;

    public UnitRepository(Database db) {
        this.db = db;
    }

    public Database database() {
        return db;
    }

    /** What is stored for an id. */
    public record State(boolean exists, boolean deleted, long revision) {
        static final State ABSENT = new State(false, false, 0);
    }

    /** One turret of the whole network, for listing (from any server). */
    public record TurretSummary(UUID unitId, String typeId, UUID owner, String ownerName, int level, String serverId,
                                String world, int x, int y, int z) {
    }

    // ------------------------------------------------------------------ reading

    private volatile Runnable betweenReads;

    /** For tests: runs once a read has made its first query, as another server's write might land there. */
    void betweenReadsForTests(Runnable hook) {
        this.betweenReads = hook;
    }

    private void afterFirstQuery() {
        Runnable hook = betweenReads;
        if (hook != null) {
            betweenReads = null;
            hook.run();
        }
    }

    /** Every turret that belongs to the server (not removed). */
    public List<UnitRecord> loadTurrets(String serverId) throws SQLException {
        return db.snapshot(c -> loadWhere(c, " u.unit_uuid IN (SELECT unit_uuid FROM " + db.table("turret_locations")
                + " WHERE server_id = ?)", List.of(serverId)));
    }

    /** A player's units of one kind (not removed). */
    public List<UnitRecord> loadOwned(UUID owner, UnitKind kind) throws SQLException {
        return db.snapshot(c -> loadWhere(c, " u.unit_uuid IN (SELECT unit_uuid FROM " + db.table("units")
                + " WHERE owner_uuid = ? AND kind = ?)", List.of(owner.toString(), kind.name())));
    }

    /** Every loose drone that stands on the ground of the server. */
    public List<UnitRecord> loadStanding(String serverId, String serverKey) throws SQLException {
        return db.snapshot(c -> loadWhere(c, " u.kind = ? AND u.unit_uuid IN (SELECT unit_uuid FROM " + db.table("unit_extras")
                + " WHERE extra_key = ? AND extra_value = ?)", List.of(UnitKind.LOOSE_DRONE.name(), serverKey, serverId)));
    }

    /** One unit, or empty if it isn't stored or was removed. */
    public Optional<UnitRecord> load(UUID id) throws SQLException {
        List<UnitRecord> found = db.snapshot(c -> loadWhere(c, " u.unit_uuid = ?", List.of(id.toString())));
        return found.isEmpty() ? Optional.empty() : Optional.of(found.getFirst());
    }

    public State state(UUID id) throws SQLException {
        return db.read(c -> state(c, id));
    }

    /** Every turret of every server, sorted by server then id. */
    public List<TurretSummary> listTurrets() throws SQLException {
        return db.read(c -> {
            List<TurretSummary> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT u.unit_uuid, u.type_id, u.owner_uuid, u.owner_name, u.level,"
                    + " l.server_id, l.world_name, l.x, l.y, l.z FROM " + db.table("units") + " u JOIN " + db.table("turret_locations")
                    + " l ON l.unit_uuid = u.unit_uuid WHERE u.deleted = 0 ORDER BY l.server_id, u.unit_uuid")) {
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new TurretSummary(UUID.fromString(rs.getString(1)), rs.getString(2), UUID.fromString(rs.getString(3)),
                                rs.getString(4), rs.getInt(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getInt(9), rs.getInt(10)));
                    }
                }
            }
            return out;
        });
    }

    /** How many units of a kind one player has (not removed), on every server sharing the database. */
    public int countOwned(UUID owner, UnitKind kind) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("units")
                    + " WHERE owner_uuid = ? AND kind = ? AND deleted = 0")) {
                ps.setString(1, owner.toString());
                ps.setString(2, kind.name());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    /** How many units of a kind are stored (not removed). */
    public int count(UnitKind kind) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("units") + " WHERE kind = ? AND deleted = 0")) {
                ps.setString(1, kind.name());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    private State state(Connection c, UUID id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT deleted, revision FROM " + db.table("units") + " WHERE unit_uuid = ?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return State.ABSENT;
                }
                return new State(true, rs.getInt(1) != 0, rs.getLong(2));
            }
        }
    }

    private static final class Builder {
        final UUID id;
        final UnitKind kind;
        final String type;
        final UUID owner;
        final String ownerName;
        final int level;
        final boolean enabled;
        final double damage;
        final long wear;
        final long revision;
        TurretLocation location;
        final Map<String, String> settings = new LinkedHashMap<>();
        final List<TrustEntry> trust = new ArrayList<>();
        final List<AmmoBalance> ammo = new ArrayList<>();
        final Map<String, String> extras = new LinkedHashMap<>();

        Builder(ResultSet rs) throws SQLException {
            id = UUID.fromString(rs.getString("unit_uuid"));
            kind = UnitKind.valueOf(rs.getString("kind"));
            type = rs.getString("type_id");
            owner = UUID.fromString(rs.getString("owner_uuid"));
            ownerName = rs.getString("owner_name");
            level = rs.getInt("level");
            enabled = rs.getInt("enabled") != 0;
            damage = rs.getDouble("damage_taken");
            wear = rs.getLong("wear_progress");
            revision = rs.getLong("revision");
        }

        UnitRecord build() {
            return new UnitRecord(id, kind, type, owner, ownerName, level, enabled, damage, wear, settings, trust, ammo,
                    extras, location, revision);
        }
    }

    /** Units matching {@code where} (on table alias u) that aren't removed, with everything that belongs to them. */
    private List<UnitRecord> loadWhere(Connection c, String where, List<String> params) throws SQLException {
        Map<String, Builder> units = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + db.table("units") + " u WHERE u.deleted = 0 AND" + where
                + " ORDER BY u.unit_uuid")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = new Builder(rs);
                    units.put(b.id.toString(), b);
                }
            }
        }
        afterFirstQuery();
        if (units.isEmpty()) {
            return List.of();
        }
        String sub = " WHERE unit_uuid IN (SELECT u.unit_uuid FROM " + db.table("units") + " u WHERE u.deleted = 0 AND" + where + ")";
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, server_id, world_name, x, y, z, placed_at FROM "
                + db.table("turret_locations") + sub)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = units.get(rs.getString(1));
                    if (b != null) {
                        b.location = new TurretLocation(rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getLong(7));
                    }
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, setting_key, setting_value FROM "
                + db.table("target_settings") + sub + " ORDER BY unit_uuid, setting_key")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = units.get(rs.getString(1));
                    if (b != null) {
                        b.settings.put(rs.getString(2), rs.getString(3));
                    }
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, member_uuid, member_name, permissions FROM "
                + db.table("trust") + sub + " ORDER BY unit_uuid, position")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = units.get(rs.getString(1));
                    if (b != null) {
                        b.trust.add(new TrustEntry(UUID.fromString(rs.getString(2)), rs.getString(3), rs.getString(4)));
                    }
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, source_id, rounds, withdrawable FROM "
                + db.table("ammo_balances") + sub + " ORDER BY unit_uuid, position")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = units.get(rs.getString(1));
                    if (b != null) {
                        b.ammo.add(new AmmoBalance(rs.getString(2), Math.max(0, rs.getLong(3)), rs.getInt(4) != 0));
                    }
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, extra_key, extra_value FROM "
                + db.table("unit_extras") + sub + " ORDER BY unit_uuid, extra_key")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Builder b = units.get(rs.getString(1));
                    if (b != null) {
                        b.extras.put(rs.getString(2), rs.getString(3));
                    }
                }
            }
        }
        List<UnitRecord> out = new ArrayList<>(units.size());
        for (Builder b : units.values()) {
            if (b.kind == UnitKind.TURRET && b.location == null) {
                continue; // a turret row without its block can't be placed anywhere; it stays stored as it is
            }
            out.add(b.build());
        }
        return out;
    }

    private static void bind(PreparedStatement ps, List<String> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            ps.setString(i + 1, params.get(i));
        }
    }

    // ------------------------------------------------------------------ writing

    /**
     * Stores the record if the stored revision is {@code expected} (0: the unit must not be stored yet). The record's
     * own revision becomes the stored one, so it must be higher than {@code expected}.
     */
    public WriteResult save(UnitRecord r, long expected, String byServer) throws SQLException {
        if (r.revision() <= expected) {
            throw new IllegalArgumentException("the new revision " + r.revision() + " must be above " + expected);
        }
        return db.transaction(c -> save(c, r, expected, byServer));
    }

    /**
     * {@link #save(UnitRecord, long, String)} for a write that is tried again after failures. A version whose commit
     * got no answer is kept in {@code unanswered}; when the database turns out to hold it, that was this server's own
     * write and not someone else's change, so it counts as saved (and anything newer is written on top of it).
     * Otherwise ammo waiting for the write would be refused although it left the unit.
     */
    public WriteResult save(UnitRecord r, long expected, String byServer, List<UnitRecord> unanswered) throws SQLException {
        try {
            WriteResult result = save(r, expected, byServer);
            if (result != WriteResult.STALE) {
                return result;
            }
            long own = ownRevision(r.unitId(), unanswered);
            if (own == 0) {
                return result;
            }
            return own == r.revision() ? WriteResult.DONE : save(r, own, byServer);
        } catch (SQLException e) {
            if (Database.maybeCommitted(e)) {
                unanswered.add(r);
            }
            throw e;
        }
    }

    /** The stored revision when the stored unit is exactly one of {@code versions}, else 0. */
    public long ownRevision(UUID unit, List<UnitRecord> versions) throws SQLException {
        if (versions.isEmpty()) {
            return 0;
        }
        UnitRecord now = load(unit).orElse(null);
        if (now != null) {
            for (UnitRecord v : versions) {
                if (now.revision() == v.revision() && now.sameContent(v)) {
                    return v.revision();
                }
            }
        }
        return 0;
    }

    WriteResult save(Connection c, UnitRecord r, long expected, String byServer) throws SQLException {
        String id = r.unitId().toString();
        if (expected == 0) {
            State s = state(c, r.unitId());
            if (s.exists()) {
                return s.deleted() ? WriteResult.GONE : WriteResult.STALE;
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("units") + " (unit_uuid, kind, type_id,"
                    + " owner_uuid, owner_name, level, enabled, damage_taken, wear_progress, deleted, revision, updated_at, updated_by)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, " + db.dialect().nowMillis() + ", ?)")) {
                ps.setString(1, id);
                ps.setString(2, r.kind().name());
                fillMain(ps, r, 3);
                ps.setLong(10, r.revision());
                ps.setString(11, byServer);
                ps.executeUpdate();
            }
            if (r.kind() == UnitKind.DRONE) {
                own(c, r);
            }
            if (r.location() != null) {
                TurretLocation l = r.location();
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("turret_locations")
                        + " (unit_uuid, server_id, world_uuid, world_name, x, y, z, placed_at) VALUES (?, ?, NULL, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, id);
                    ps.setString(2, l.serverId());
                    ps.setString(3, l.world());
                    ps.setInt(4, l.x());
                    ps.setInt(5, l.y());
                    ps.setInt(6, l.z());
                    ps.setLong(7, l.placedAt());
                    ps.executeUpdate();
                }
            }
        } else {
            int changed;
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("units") + " SET kind = ?, type_id = ?, owner_uuid = ?,"
                    + " owner_name = ?, level = ?, enabled = ?, damage_taken = ?, wear_progress = ?, revision = ?, updated_at = "
                    + db.dialect().nowMillis() + ", updated_by = ? WHERE unit_uuid = ? AND revision = ? AND deleted = 0")) {
                ps.setString(1, r.kind().name());
                fillMain(ps, r, 2);
                ps.setLong(9, r.revision());
                ps.setString(10, byServer);
                ps.setString(11, id);
                ps.setLong(12, expected);
                changed = ps.executeUpdate();
            }
            if (changed == 0) {
                State s = state(c, r.unitId());
                return !s.exists() || s.deleted() ? WriteResult.GONE : WriteResult.STALE;
            }
            for (String t : List.of("target_settings", "trust", "ammo_balances", "unit_extras")) {
                deleteRows(c, t, id);
            }
            if (r.kind() == UnitKind.DRONE) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("drone_ownership")
                        + " SET owner_uuid = ?, type_id = ?, unlocked = ? WHERE unit_uuid = ?")) {
                    ps.setString(1, r.owner().toString());
                    ps.setString(2, r.typeId());
                    ps.setInt(3, r.enabled() ? 1 : 0);
                    ps.setString(4, id);
                    changed = ps.executeUpdate();
                }
                if (changed == 0) { // it was loose until now
                    dropLocked(c, r, byServer);
                    own(c, r);
                }
            } else if (r.kind() == UnitKind.LOOSE_DRONE) {
                deleteRows(c, "drone_ownership", id);
            }
        }
        writeChildren(c, r);
        return WriteResult.DONE;
    }

    /** One drone of each type per player: a second server (or a late write) can't make a twin. */
    private void own(Connection c, UnitRecord r) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("drone_ownership")
                + " (unit_uuid, owner_uuid, type_id, unlocked) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, r.unitId().toString());
            ps.setString(2, r.owner().toString());
            ps.setString(3, r.typeId());
            ps.setInt(4, r.enabled() ? 1 : 0);
            ps.executeUpdate();
        }
    }

    /** A drone of the same type that its owner may not use makes room for one they put in their bay. */
    private void dropLocked(Connection c, UnitRecord r, String byServer) throws SQLException {
        String old = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid FROM " + db.table("drone_ownership")
                + " WHERE owner_uuid = ? AND type_id = ? AND unlocked = 0")) {
            ps.setString(1, r.owner().toString());
            ps.setString(2, r.typeId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    old = rs.getString(1);
                }
            }
        }
        if (old != null) {
            UUID id = UUID.fromString(old);
            long revision = state(c, id).revision();
            delete(c, id, revision, revision + 1, byServer);
        }
    }

    private static void fillMain(PreparedStatement ps, UnitRecord r, int from) throws SQLException {
        ps.setString(from, r.typeId());
        ps.setString(from + 1, r.owner().toString());
        ps.setString(from + 2, cut(r.ownerName(), 64));
        ps.setInt(from + 3, r.level());
        ps.setInt(from + 4, r.enabled() ? 1 : 0);
        ps.setDouble(from + 5, Double.isFinite(r.damageTaken()) ? r.damageTaken() : 0);
        ps.setLong(from + 6, r.wear());
    }

    private void writeChildren(Connection c, UnitRecord r) throws SQLException {
        String id = r.unitId().toString();
        if (!r.targetSettings().isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("target_settings")
                    + " (unit_uuid, setting_key, setting_value) VALUES (?, ?, ?)")) {
                for (Map.Entry<String, String> e : r.targetSettings().entrySet()) {
                    ps.setString(1, id);
                    ps.setString(2, e.getKey());
                    ps.setString(3, cut(e.getValue(), 255));
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
        if (!r.trust().isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("trust")
                    + " (unit_uuid, member_uuid, member_name, position, permissions) VALUES (?, ?, ?, ?, ?)")) {
                int pos = 0;
                java.util.Set<UUID> seen = new java.util.HashSet<>();
                for (TrustEntry t : r.trust()) {
                    if (!seen.add(t.member())) {
                        continue;
                    }
                    ps.setString(1, id);
                    ps.setString(2, t.member().toString());
                    ps.setString(3, cut(t.name(), 64));
                    ps.setInt(4, pos++);
                    ps.setString(5, cut(t.permissions(), 255));
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
        if (!r.ammo().isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("ammo_balances")
                    + " (unit_uuid, source_id, position, rounds, withdrawable) VALUES (?, ?, ?, ?, ?)")) {
                int pos = 0;
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (AmmoBalance a : r.ammo()) {
                    if (!seen.add(a.sourceId())) {
                        throw new SQLException("ammo source " + a.sourceId() + " is listed twice for unit " + id);
                    }
                    ps.setString(1, id);
                    ps.setString(2, a.sourceId());
                    ps.setInt(3, pos++);
                    ps.setLong(4, a.rounds());
                    ps.setInt(5, a.withdrawable() ? 1 : 0);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
        if (!r.extras().isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("unit_extras")
                    + " (unit_uuid, extra_key, extra_value) VALUES (?, ?, ?)")) {
                for (Map.Entry<String, String> e : r.extras().entrySet()) {
                    ps.setString(1, id);
                    ps.setString(2, e.getKey());
                    ps.setString(3, e.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }

    private void deleteRows(Connection c, String table, String id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + db.table(table) + " WHERE unit_uuid = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        }
    }

    /**
     * Removes a unit if the stored revision is {@code expected}: the row stays as a tombstone at {@code newRevision}
     * (so a late write for it is refused) and everything that belonged to it goes, the turret's block included.
     */
    public WriteResult delete(UUID id, long expected, long newRevision, String byServer) throws SQLException {
        if (newRevision <= expected) {
            throw new IllegalArgumentException("the new revision " + newRevision + " must be above " + expected);
        }
        return db.transaction(c -> delete(c, id, expected, newRevision, byServer));
    }

    WriteResult delete(Connection c, UUID id, long expected, long newRevision, String byServer) throws SQLException {
        int changed;
        try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("units") + " SET deleted = 1, revision = ?, updated_at = "
                + db.dialect().nowMillis() + ", updated_by = ? WHERE unit_uuid = ? AND revision = ? AND deleted = 0")) {
            ps.setLong(1, newRevision);
            ps.setString(2, byServer);
            ps.setString(3, id.toString());
            ps.setLong(4, expected);
            changed = ps.executeUpdate();
        }
        if (changed == 0) {
            State s = state(c, id);
            return !s.exists() || s.deleted() ? WriteResult.GONE : WriteResult.STALE;
        }
        for (String t : List.of("turret_locations", "drone_ownership", "target_settings", "trust", "ammo_balances", "unit_extras")) {
            deleteRows(c, t, id.toString());
        }
        return WriteResult.DONE;
    }

    // ------------------------------------------------------------------ profiles

    public Optional<ProfileRecord> loadProfile(UUID owner) throws SQLException {
        return db.snapshot(c -> {
            String group;
            String last;
            boolean resume;
            PackChoice pack;
            long revision;
            try (PreparedStatement ps = c.prepareStatement("SELECT group_id, last_drone_type, resume_requested, pack_choice, revision FROM "
                    + db.table("profiles") + " WHERE owner_uuid = ?")) {
                ps.setString(1, owner.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    group = rs.getString(1);
                    last = rs.getString(2);
                    resume = rs.getInt(3) != 0;
                    pack = PackChoice.of(rs.getString(4));
                    revision = rs.getLong(5);
                }
            }
            afterFirstQuery();
            List<TrustEntry> friends = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT member_uuid, member_name, permissions FROM "
                    + db.table("player_trust") + " WHERE owner_uuid = ?")) {
                ps.setString(1, owner.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        friends.add(new TrustEntry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3)));
                    }
                }
            }
            friends.sort(ProfileRecord.FRIEND_ORDER); // the same order on every database
            return Optional.of(new ProfileRecord(owner, group, last, resume, friends, pack, revision));
        });
    }

    /**
     * Stores a player's profile and friends list if the stored revision is {@code expected} (0: not stored yet), in
     * one transaction: the friends list is replaced only together with the profile row it belongs to.
     */
    public WriteResult saveProfile(ProfileRecord p, long expected) throws SQLException {
        if (p.revision() <= expected) {
            throw new IllegalArgumentException("the new revision " + p.revision() + " must be above " + expected);
        }
        return db.transaction(c -> {
            int changed;
            if (expected == 0) {
                try (PreparedStatement ps = c.prepareStatement(db.dialect().insertIgnore() + " INTO " + db.table("profiles")
                        + " (owner_uuid, group_id, last_drone_type, resume_requested, pack_choice, revision) VALUES (?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, p.owner().toString());
                    ps.setString(2, p.groupId());
                    ps.setString(3, p.lastDroneType());
                    ps.setInt(4, p.resumeRequested() ? 1 : 0);
                    ps.setString(5, p.packChoice().name());
                    ps.setLong(6, p.revision());
                    changed = ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("profiles") + " SET group_id = ?, last_drone_type = ?,"
                        + " resume_requested = ?, pack_choice = ?, revision = ? WHERE owner_uuid = ? AND revision = ?")) {
                    ps.setString(1, p.groupId());
                    ps.setString(2, p.lastDroneType());
                    ps.setInt(3, p.resumeRequested() ? 1 : 0);
                    ps.setString(4, p.packChoice().name());
                    ps.setLong(5, p.revision());
                    ps.setString(6, p.owner().toString());
                    ps.setLong(7, expected);
                    changed = ps.executeUpdate();
                }
            }
            if (changed != 1) {
                return WriteResult.STALE;
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + db.table("player_trust") + " WHERE owner_uuid = ?")) {
                ps.setString(1, p.owner().toString());
                ps.executeUpdate();
            }
            if (!p.friends().isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("player_trust")
                        + " (owner_uuid, member_uuid, member_name, permissions) VALUES (?, ?, ?, ?)")) {
                    java.util.Set<UUID> seen = new java.util.HashSet<>();
                    for (TrustEntry t : p.friends()) {
                        if (!seen.add(t.member())) {
                            continue;
                        }
                        ps.setString(1, p.owner().toString());
                        ps.setString(2, t.member().toString());
                        ps.setString(3, cut(t.name(), 64));
                        ps.setString(4, cut(t.permissions(), 255));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            return WriteResult.DONE;
        });
    }

    /**
     * Whether a drone row has been marked unlocked in {@code drone_ownership} (for checks and tests); empty if the unit
     * has no ownership row.
     */
    public Optional<Boolean> droneUnlocked(UUID unitId) throws SQLException {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT unlocked FROM " + db.table("drone_ownership")
                    + " WHERE unit_uuid = ?")) {
                ps.setString(1, unitId.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getInt(1) != 0) : Optional.empty();
                }
            }
        });
    }

    static String cut(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max);
    }
}
