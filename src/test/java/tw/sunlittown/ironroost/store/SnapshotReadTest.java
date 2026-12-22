package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A unit or a profile is read with several queries; another server writing between them must not give a mix of the
 * old and the new version. The second {@link Database} stands for the other server. SQLite here, MySQL/MariaDB in
 * {@link MysqlSnapshotReadTest}.
 */
class SnapshotReadTest {

    @TempDir
    Path dir;

    StorageSettings settings(Path dir) {
        return Fixtures.sqlite(dir);
    }

    void cleanUp(StorageSettings s) {
    }

    @Test
    void aUnitIsReadAsOneMomentsData() throws Exception {
        StorageSettings s = settings(dir);
        try (Database db = Database.open(s, dir); Database other = Database.open(s, dir)) {
            Schema.upgrade(db, "test");
            UnitRepository units = new UnitRepository(db);
            UnitRecord first = Fixtures.turret("lobby", 1, 1);
            assertEquals(WriteResult.DONE, units.save(first, 0, "lobby"));
            UnitRecord changed = Fixtures.turret("lobby", 1, 2);
            UnitRecord second = new UnitRecord(first.unitId(), first.kind(), first.typeId(), first.owner(), first.ownerName(),
                    first.level(), first.enabled(), first.damageTaken(), first.wear(), java.util.Map.of(),
                    List.of(), List.of(), java.util.Map.of(), changed.location(), 2);
            units.betweenReadsForTests(() -> ServerIdentityTest.sql(() -> new UnitRepository(other).save(second, 1, "other")));

            UnitRecord read = units.load(first.unitId()).orElseThrow();

            assertEquals(1, read.revision());
            assertEquals(first.ammo(), read.ammo(), "the ammo of the revision that was read");
            assertEquals(first.targetSettings(), read.targetSettings());
            units.betweenReadsForTests(null);
            assertEquals(2, units.load(first.unitId()).orElseThrow().revision(), "the other server's save went through");
        } finally {
            cleanUp(s);
        }
    }

    @Test
    void aProfileAndItsFriendsAreReadAsOneMomentsData() throws Exception {
        StorageSettings s = settings(dir);
        try (Database db = Database.open(s, dir); Database other = Database.open(s, dir)) {
            Schema.upgrade(db, "test");
            UnitRepository units = new UnitRepository(db);
            UUID owner = UUID.randomUUID();
            List<UnitRecord.TrustEntry> friends = List.of(new UnitRecord.TrustEntry(UUID.randomUUID(), "Ann", ""));
            assertEquals(WriteResult.DONE, units.saveProfile(new ProfileRecord(owner, "default", "laser", false, friends, 1), 0));
            units.betweenReadsForTests(() -> ServerIdentityTest.sql(() -> new UnitRepository(other)
                    .saveProfile(new ProfileRecord(owner, "vip", "laser", false, List.of(), 2), 1)));

            ProfileRecord read = units.loadProfile(owner).orElseThrow();

            assertEquals(1, read.revision());
            assertEquals(friends, read.friends());
        } finally {
            cleanUp(s);
        }
    }
}
