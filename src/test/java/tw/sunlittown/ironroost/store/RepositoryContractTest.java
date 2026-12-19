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
    void aDatabaseFromANewerIronroostIsRefused() throws Exception {
        db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("schema_history")
                    + " (version, applied_at, checksum, plugin_version) VALUES (99, 0, 'x', '9.9.9')")) {
                return ps.executeUpdate();
            }
        });
        StorageException e = assertThrows(StorageException.class, () -> Schema.upgrade(db, "test"));
        assertTrue(e.getMessage().contains("newer Ironroost"), e.getMessage());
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
        assertEquals("Alice", back.trust().getFirst().name(), "trusted players keep the order they were added in");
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
                r.targetSettings(), r.trust(), List.of(new UnitRecord.AmmoBalance("arrow", 1, true), new UnitRecord.AmmoBalance("arrow", 2, true)),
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
    void aReadThatFailsIsAnErrorNotAnEmptyAnswer() {
        db.close();
        assertThrows(SQLException.class, () -> units.loadTurrets("a"));
        assertThrows(SQLException.class, () -> units.load(UUID.randomUUID()));
    }
}
