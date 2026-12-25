package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.core.UnitKind;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The same storage cases for every database: SQLite here and MySQL/MariaDB in {@link MysqlRepositoryContractTest}.
 * Covers the table versions, a full round trip of every stored value, optimistic locking (an old revision never
 * overwrites a newer one, plan S01), tombstones (a late write never brings a removed unit back), one transaction per
 * write, and read errors that are never taken for "no data" (S02).
 */
abstract class RepositoryContractTest {

    @TempDir
    Path dir;
    StorageSettings settings;
    Database db;
    UnitRepository units;

    abstract StorageSettings settings(Path dir);

    void cleanUp(StorageSettings s) {
    }

    @BeforeEach
    void open() throws Exception {
        settings = settings(dir);
        db = Database.open(settings, dir);
        Schema.upgrade(db, "test");
        units = new UnitRepository(db);
    }

    @AfterEach
    void close() {
        db.close();
        cleanUp(settings);
    }

    @Test
    void theTablesAreMadeOnceAndTheirVersionIsRecorded() throws Exception {
        assertEquals(Schema.CURRENT, Schema.version(db));
        assertEquals(Schema.CURRENT, Schema.upgrade(db, "test"), "a second start finds everything in place and changes nothing");
        assertEquals(Schema.CURRENT, Schema.version(db));
    }

    @Test
    void aSetUpCutOffHalfwayIsFinishedOnTheNextStart() throws Exception {
        // MySQL can't roll back CREATE TABLE: a start that loses the connection halfway leaves some tables and no
        // recorded version. The next start must finish the job instead of failing on "table exists" forever.
        dropTables();
        db.read(c -> {
            try (java.sql.Statement st = c.createStatement()) {
                st.execute("CREATE TABLE " + db.table("schema_history") + " (version INT NOT NULL PRIMARY KEY,"
                        + " applied_at BIGINT NOT NULL, checksum VARCHAR(64) NOT NULL, plugin_version VARCHAR(32) NOT NULL)");
                List<String> first = Schema.step(1, db.dialect());
                for (String sql : first.subList(0, 5)) { // servers, profiles, leases, units and its index
                    st.execute(sql.replace("{p}", db.prefix()));
                }
            }
            return null;
        });
        assertEquals(0, Schema.version(db));
        assertEquals(0, Schema.upgrade(db, "test"));
        assertEquals(Schema.CURRENT, Schema.version(db));
        units = new UnitRepository(db);
        UnitRecord r = Fixtures.turret("survival", 1, 1);
        assertEquals(WriteResult.DONE, units.save(r, 0, "survival"), "every table is there and works");
    }

    @Test
    void aProfileFromBeforeThePackChoiceIsKeptAndTheColumnIsAddedOnce() throws Exception {
        UUID p = UUID.randomUUID();
        assertEquals(WriteResult.DONE, units.saveProfile(new ProfileRecord(p, "pvp", null, false, 1), 0));
        // the column was added, but the start was cut off before the version was recorded
        db.read(c -> {
            try (java.sql.Statement st = c.createStatement()) {
                st.execute("UPDATE " + db.table("profiles") + " SET pack_choice = NULL");
                return st.executeUpdate("DELETE FROM " + db.table("schema_history") + " WHERE version >= 3");
            }
        });
        assertEquals(2, Schema.upgrade(db, "test"));
        assertEquals(Schema.CURRENT, Schema.version(db));
        assertEquals(new ProfileRecord(p, "pvp", null, false, List.of(), PackChoice.UNASKED, 1), units.loadProfile(p).orElseThrow());
    }

    @Test
    void aProfileKeepsThePackChoice() throws Exception {
        UUID p = UUID.randomUUID();
        ProfileRecord on = new ProfileRecord(p, "default", null, false, List.of(), PackChoice.ON, 1);
        ProfileRecord off = new ProfileRecord(p, "default", null, false, List.of(), PackChoice.OFF, 2);
        assertEquals(WriteResult.DONE, units.saveProfile(on, 0));
        assertEquals(on, units.loadProfile(p).orElseThrow());
        assertEquals(WriteResult.DONE, units.saveProfile(off, 1));
        assertEquals(off, units.loadProfile(p).orElseThrow());
    }

    @Test
    void serversStartingTogetherSetUpTheTablesOnce() throws Exception {
        dropTables();
        int n = db.dialect() == Dialect.SQLITE ? 1 : 4; // one SQLite file belongs to one server
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        try {
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Integer>> starts = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                starts.add(pool.submit(() -> {
                    go.await();
                    try (Database other = Database.open(settings, dir)) {
                        Schema.upgrade(other, "test");
                        return Schema.version(other);
                    }
                }));
            }
            go.countDown();
            for (java.util.concurrent.Future<Integer> f : starts) {
                assertEquals(Schema.CURRENT, f.get(60, java.util.concurrent.TimeUnit.SECONDS), "no start fails");
            }
        } finally {
            pool.shutdownNow();
        }
        int rows = db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("schema_history"));
                 java.sql.ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        });
        assertEquals(Schema.CURRENT, rows, "each version is recorded once");
    }

    private void dropTables() throws SQLException {
        db.read(c -> {
            try (java.sql.Statement st = c.createStatement()) {
                for (String t : List.of("schema_history", "servers", "profiles", "player_leases", "units", "turret_locations",
                        "drone_ownership", "target_settings", "trust", "player_trust", "ammo_balances", "unit_extras")) {
                    st.execute("DROP TABLE IF EXISTS " + db.table(t));
                }
            }
            return null;
        });
    }

    @Test
    void anErrorInsideATransactionSavesNothing() throws Exception {
        UnitRecord r = Fixtures.turret("survival", 1, 1);
        assertThrows(AssertionError.class, () -> db.transaction(c -> {
            units.save(c, r, 0, "survival");
            throw new AssertionError("something went badly wrong halfway");
        }));
        assertFalse(units.state(r.unitId()).exists(), "an Error is rolled back too, not committed when auto-commit comes back on");
        assertEquals(WriteResult.DONE, units.save(r, 0, "survival"), "the connection is fine afterwards");
    }

    @Test
    void theDatabaseClockIsUtcMilliseconds() throws Exception {
        long before = System.currentTimeMillis();
        long dbNow = new LeaseRepository(db).databaseNow();
        long after = System.currentTimeMillis();
        assertTrue(dbNow >= before - 5_000 && dbNow <= after + 5_000, "database clock " + dbNow + " vs " + before);
        if (db.dialect() == Dialect.MYSQL) {
            String zone = db.read(c -> {
                try (java.sql.Statement st = c.createStatement(); java.sql.ResultSet rs = st.executeQuery("SELECT @@session.time_zone")) {
                    rs.next();
                    return rs.getString(1);
                }
            });
            assertEquals("+00:00", zone, "every session runs in UTC, so daylight saving can't shift the lease clock");
        }
    }

    @Test
    void aDatabaseFromANewerIronroostIsRefused() throws Exception {
        db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("schema_history")
                    + " (version, applied_at, checksum, plugin_version) VALUES (99, 0, 'x', '9.9.9')")) {
                return ps.executeUpdate();
            }
        });
        StorageException e = assertThrows(StorageException.class, () -> Schema.upgrade(db, "test"));
        assertTrue(e.getMessage().contains("newer Ironroost-Arsenal"), e.getMessage());
    }

    @Test
    void everyStoredValueComesBackTheSame() throws Exception {
        UnitRecord r = Fixtures.turret("survival", 1, 1);
        assertEquals(WriteResult.DONE, units.save(r, 0, "survival"));
        UnitRecord back = units.load(r.unitId()).orElseThrow();
        assertEquals(r, back);
        assertTrue(r.sameContent(back));
        assertEquals(List.of("_free", "arrow", "shell"), back.ammo().stream().map(UnitRecord.AmmoBalance::sourceId).toList(),
                "the use order of ammo kinds is kept");
        UnitRecord drone = Fixtures.drone(UUID.randomUUID(), 1);
        assertEquals(WriteResult.DONE, units.save(drone, 0, "survival"));
        assertEquals(drone, units.load(drone.unitId()).orElseThrow());
    }

    @Test
    void aWriteOnlyHappensWhenTheStoredRevisionIsTheExpectedOne() throws Exception {
        UnitRecord r = Fixtures.turret("a", 1, 11);
        assertEquals(WriteResult.DONE, units.save(r, 0, "a"));
        UnitRecord twelve = Fixtures.changed(r, 12);
        assertEquals(WriteResult.DONE, units.save(twelve, 11, "a"));
        UnitRecord lateEleven = Fixtures.changed(Fixtures.changed(r, 1), 13);
        assertEquals(WriteResult.STALE, units.save(lateEleven, 11, "a"), "a write based on revision 11 arrives after 12 was saved");
        assertEquals(twelve, units.load(r.unitId()).orElseThrow(), "revision 12 stays");
        assertEquals(WriteResult.STALE, units.save(r.withRevision(20), 0, "a"), "adding a unit that is already stored is refused");
        assertEquals(twelve, units.load(r.unitId()).orElseThrow());
    }

    @Test
    void aRemovedUnitStaysRemovedWhateverArrivesLate() throws Exception {
        UnitRecord r = Fixtures.turret("a", 1, 1);
        units.save(r, 0, "a");
        assertEquals(WriteResult.DONE, units.delete(r.unitId(), 1, 2, "a"));
        assertEquals(Optional.empty(), units.load(r.unitId()));
        assertEquals(WriteResult.GONE, units.save(Fixtures.changed(r, 2), 1, "a"), "a save that was waiting before the removal");
        assertEquals(WriteResult.GONE, units.save(r.withRevision(3), 0, "a"), "the same id added again");
        assertEquals(Optional.empty(), units.load(r.unitId()));
        UnitRepository.State s = units.state(r.unitId());
        assertTrue(s.exists() && s.deleted() && s.revision() == 2, "the row stays as a marked tombstone: " + s);
        assertEquals(WriteResult.GONE, units.delete(r.unitId(), 2, 3, "a"), "removing twice");
        assertTrue(units.loadTurrets("a").isEmpty());
    }

    @Test
    void aRemovedTurretFreesItsBlockAndTwoTurretsCantShareOne() throws Exception {
        UnitRecord first = Fixtures.turret("a", 1, 1);
        units.save(first, 0, "a");
        UnitRecord sameBlock = Fixtures.turret("a", 1, 1);
        assertThrows(SQLException.class, () -> units.save(sameBlock, 0, "a"));
        assertEquals(Optional.empty(), units.load(sameBlock.unitId()), "the refused write left nothing behind");
        units.delete(first.unitId(), 1, 2, "a");
        assertEquals(WriteResult.DONE, units.save(sameBlock, 0, "a"));
        UnitRecord otherServer = Fixtures.turret("b", 1, 1);
        assertEquals(WriteResult.DONE, units.save(otherServer, 0, "b"), "the same coordinates on another server are another block");
    }

    @Test
    void eachServerLoadsOnlyItsOwnTurretsButCanListEveryone() throws Exception {
        UnitRecord a1 = Fixtures.turret("a", 1, 1);
        UnitRecord a2 = Fixtures.turret("a", 2, 1);
        UnitRecord b1 = Fixtures.turret("b", 1, 1);
        UnitRecord drone = Fixtures.drone(a1.owner(), 1);
        for (UnitRecord r : List.of(a1, a2, b1, drone)) {
            units.save(r, 0, "x");
        }
        assertEquals(java.util.Set.of(a1.unitId(), a2.unitId()),
                units.loadTurrets("a").stream().map(UnitRecord::unitId).collect(java.util.stream.Collectors.toSet()));
        assertEquals(List.of(b1), units.loadTurrets("b"));
        assertEquals(3, units.listTurrets().size());
        assertEquals("b", units.listTurrets().stream().filter(t -> t.unitId().equals(b1.unitId())).findFirst().orElseThrow().serverId());
        assertEquals(List.of(drone), units.loadOwned(a1.owner(), UnitKind.DRONE));
        assertEquals(3, units.count(UnitKind.TURRET));
        assertEquals(1, units.count(UnitKind.DRONE));
    }

    @Test
    void aWriteThatFailsHalfwayChangesNothing() throws Exception {
        UnitRecord r = Fixtures.turret("a", 1, 1);
        units.save(r, 0, "a");
        UnitRecord broken = new UnitRecord(r.unitId(), r.kind(), r.typeId(), r.owner(), r.ownerName(), 9, r.enabled(), 0, 0,
                r.targetSettings(), List.of(new UnitRecord.AmmoBalance("arrow", 1, true), new UnitRecord.AmmoBalance("arrow", 2, true)),
                r.extras(), r.location(), 2);
        assertThrows(SQLException.class, () -> units.save(broken, 1, "a"));
        assertEquals(r, units.load(r.unitId()).orElseThrow(), "the level change before the failure was rolled back");
        assertEquals(WriteResult.DONE, units.save(Fixtures.changed(r, 2), 1, "a"), "and the next write still works");
    }

    @Test
    void profilesUseTheSameRevisionCheck() throws Exception {
        UUID p = UUID.randomUUID();
        assertEquals(Optional.empty(), units.loadProfile(p));
        assertEquals(WriteResult.DONE, units.saveProfile(new ProfileRecord(p, "default", "machine_gun", true, 1), 0));
        assertEquals(WriteResult.STALE, units.saveProfile(new ProfileRecord(p, "x", null, false, 1), 0));
        assertEquals(WriteResult.DONE, units.saveProfile(new ProfileRecord(p, "pvp", null, false, 2), 1));
        assertEquals(WriteResult.STALE, units.saveProfile(new ProfileRecord(p, "late", null, false, 2), 1));
        assertEquals(new ProfileRecord(p, "pvp", null, false, 2), units.loadProfile(p).orElseThrow());
    }

    @Test
    void aDroneIsStoredWithItsOwnershipAndAPlayerCantGetTwoOfOneType() throws Exception {
        UUID owner = UUID.randomUUID();
        UnitRecord d = Fixtures.drone(owner, 1);
        assertEquals(WriteResult.DONE, units.save(d, 0, "a"));
        assertEquals(Optional.of(true), units.droneUnlocked(d.unitId()));
        assertEquals(List.of(d), units.loadOwned(owner, UnitKind.DRONE));
        UnitRecord locked = new UnitRecord(d.unitId(), d.kind(), d.typeId(), owner, d.ownerName(), 1, false, 3, 7, d.targetSettings(),
                d.ammo(), d.extras(), null, 2);
        assertEquals(WriteResult.DONE, units.save(locked, 1, "a"));
        assertEquals(Optional.of(false), units.droneUnlocked(d.unitId()), "locking it again is written to drone_ownership");
        UnitRecord twin = Fixtures.drone(owner, 1);
        assertThrows(SQLException.class, () -> units.save(twin, 0, "b"), "one drone per type and player, whoever writes it");
        assertEquals(List.of(locked), units.loadOwned(owner, UnitKind.DRONE), "the refused twin left nothing behind");
        assertEquals(WriteResult.DONE, units.delete(d.unitId(), 2, 3, "a"));
        assertEquals(Optional.empty(), units.droneUnlocked(d.unitId()));
    }

    @Test
    void theTrustedListsOfTurretOwnersAreReadForTheirServer() throws Exception {
        UnitRecord here = Fixtures.turret("a", 1, 1);
        UnitRecord there = Fixtures.turret("b", 2, 1);
        UnitRecord gone = Fixtures.turret("a", 3, 1);
        UUID ann = UUID.randomUUID();
        for (UnitRecord r : List.of(here, there, gone)) {
            assertEquals(WriteResult.DONE, units.save(r, 0, "a"));
            assertEquals(WriteResult.DONE, units.saveProfile(new ProfileRecord(r.owner(), "default", null, false,
                    List.of(new ProfileRecord.TrustEntry(ann, "Ann", "")), 1), 0));
        }
        units.delete(gone.unitId(), 1, 2, "a");
        assertEquals(java.util.Map.of(here.owner(), java.util.Map.of(ann, "Ann")), units.loadTrusted("a"));
    }

    @Test
    void aProfileKeepsItsTrustedListInTheSameWrite() throws Exception {
        UUID p = UUID.randomUUID();
        UUID ann = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        ProfileRecord first = new ProfileRecord(p, "default", "machine_gun", true,
                List.of(new ProfileRecord.TrustEntry(bob, "bob", ""), new ProfileRecord.TrustEntry(ann, "Ann", "")), 1);
        assertEquals(WriteResult.DONE, units.saveProfile(first, 0));
        ProfileRecord read = units.loadProfile(p).orElseThrow();
        assertEquals(first, read);
        assertEquals(List.of("Ann", "bob"), read.trusted().stream().map(ProfileRecord.TrustEntry::name).toList(), "the same order on every database");
        ProfileRecord fewer = new ProfileRecord(p, "default", "machine_gun", false, List.of(new ProfileRecord.TrustEntry(ann, "Ann", "")), 2);
        assertEquals(WriteResult.DONE, units.saveProfile(fewer, 1));
        assertEquals(fewer, units.loadProfile(p).orElseThrow());
        ProfileRecord late = new ProfileRecord(p, "x", null, false, List.of(), 2);
        assertEquals(WriteResult.STALE, units.saveProfile(late, 1));
        assertEquals(fewer, units.loadProfile(p).orElseThrow(), "a refused profile write doesn't touch the trusted list");
    }

    @Test
    void aReadThatFailsIsAnErrorNotAnEmptyAnswer() {
        db.close();
        assertThrows(SQLException.class, () -> units.loadTurrets("a"));
        assertThrows(SQLException.class, () -> units.load(UUID.randomUUID()));
    }
}
