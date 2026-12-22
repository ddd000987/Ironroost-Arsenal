package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Moving data from SQLite to MySQL/MariaDB (plan X10): everything arrives the same, turrets become the new server's,
 * the source is only read, and a target that already has data is refused. The same copy is checked SQLite to SQLite
 * (always) and SQLite to MySQL/MariaDB (with -Pmysql).
 */
class MigrateStorageTest {

    @TempDir
    Path dir;

    /** A SQLite file with turrets placed by the real plugin, a drone row and a profile. */
    List<UnitRecord> fillSource(Path folder) throws Exception {
        TestCore t = new TestCore(folder);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        Turret b = t.place(bob, TestCore.pos(30, 64, 1));
        tw.sunlittown.turrets.rule.TrustedList.add(a, UUID.randomUUID(), "Ann");
        t.core.ammo().setByCommand(b, 40);
        Turret gone = t.place(bob, TestCore.pos(60, 64, 1));
        t.core.service().forget(gone);
        t.core.requestSave();
        UnitRepository units = t.core.storage().units();
        units.save(Fixtures.drone(bob.player.getUniqueId(), 1), 0, "standalone");
        units.saveProfile(new ProfileRecord(bob.player.getUniqueId(), "default", "machine_gun", false, 1), 0);
        List<UnitRecord> turrets = units.loadTurrets("standalone");
        t.core.stop();
        return turrets;
    }

    void copiesEverything(StorageSettings targetSettings, Path targetFolder) throws Exception {
        List<UnitRecord> before = fillSource(dir);
        assertEquals(2, before.size());
        Path sqliteFile = dir.resolve("data/ironroost.db");
        long sizeBefore = Files.size(sqliteFile);
        StorageSettings source = StorageSettings.DEFAULTS;
        try (Database from = Database.open(source, dir); Database to = Database.open(targetSettings, targetFolder)) {
            StorageMigrator.Result r = StorageMigrator.copy(from, to, "survival", "test");
            assertTrue(r.total() > 0);
            UnitRepository target = new UnitRepository(to);
            List<UnitRecord> moved = target.loadTurrets("survival");
            assertEquals(before.size(), moved.size());
            for (UnitRecord old : before) {
                UnitRecord now = moved.stream().filter(m -> m.unitId().equals(old.unitId())).findFirst().orElseThrow();
                assertEquals("survival", now.location().serverId(), "the turret now belongs to the server named in the command");
                assertTrue(old.withRevision(0).equals(new UnitRecord(now.unitId(), now.kind(), now.typeId(), now.owner(), now.ownerName(),
                        now.level(), now.enabled(), now.damageTaken(), now.wear(), now.targetSettings(), now.trust(), now.ammo(), now.extras(),
                        old.location(), 0)), "every value is the same");
                assertEquals(old.revision(), now.revision());
            }
            assertEquals(1, target.count(UnitKind.DRONE));
            assertEquals(1, StorageMigrator.count(to, "profiles"));
            assertEquals(StorageMigrator.count(from, "units"), StorageMigrator.count(to, "units"), "tombstones come along too");

            StorageException again = assertThrows(StorageException.class, () -> StorageMigrator.copy(from, to, "survival", "test"));
            assertTrue(again.getMessage().contains("already has Ironroost data"), again.getMessage());
        }
        assertTrue(Files.exists(sqliteFile), "the SQLite file is kept");
        assertTrue(Files.size(sqliteFile) >= sizeBefore);
        // the source still works as before
        assertEquals(2, new TestCore(dir).core.turrets().size());
    }

    /**
     * The new database has to know what the stored rounds were counted at, or a change of ammo.yml's rounds per item
     * made between the copy and the next start turns one item into several. A target that was started once already
     * holds rates of its own, which are replaced.
     */
    void keepsWhatTheRoundsWereCountedAt(StorageSettings targetSettings, Path targetFolder) throws Exception {
        UUID owner = UUID.randomUUID();
        UnitRecord drone = Fixtures.drone(owner, 1);
        try (Database from = Database.open(StorageSettings.DEFAULTS, dir); Database to = Database.open(targetSettings, targetFolder)) {
            Schema.upgrade(from, "test");
            Schema.upgrade(to, "test");
            AmmoRates.reconcile(from, Map.of("light", new AmmoRates.Rate(4, "IRON_NUGGET")), 1);
            new UnitRepository(from).save(drone, 0, "standalone");
            AmmoRates.reconcile(to, Map.of("light", new AmmoRates.Rate(1, "IRON_NUGGET")), 1);

            StorageMigrator.copy(from, to, "survival", "test");

            // the next start, on the new database, with ammo.yml now at 1 round per item
            AmmoRates.reconcile(to, Map.of("light", new AmmoRates.Rate(1, "IRON_NUGGET")), 2);
            long rounds = to.read(c -> {
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT rounds FROM " + to.table("ammo_balances"))) {
                    assertTrue(rs.next());
                    return rs.getLong(1);
                }
            });
            assertEquals(2, rounds, "10 rounds at 4 per item were 2 whole items, so 2 rounds at 1 per item");
        }
    }

    @Test
    void theRatesMoveWithTheBalances(@TempDir Path other) throws Exception {
        keepsWhatTheRoundsWereCountedAt(StorageSettings.DEFAULTS, other);
    }

    @Test
    @Tag("mysql")
    void theRatesMoveWithTheBalancesToMysql() throws Exception {
        StorageSettings target = Fixtures.mysql(Fixtures.uniquePrefix(), "survival");
        try {
            keepsWhatTheRoundsWereCountedAt(target, dir);
        } finally {
            Fixtures.dropAll(target);
        }
    }

    @Test
    void sqliteToAnotherSqliteFileCopiesEverything(@TempDir Path other) throws Exception {
        copiesEverything(StorageSettings.DEFAULTS, other);
    }

    @Test
    @Tag("mysql")
    void sqliteToMysqlCopiesEverything() throws Exception {
        StorageSettings target = Fixtures.mysql(Fixtures.uniquePrefix(), "survival");
        try {
            copiesEverything(target, dir);
        } finally {
            Fixtures.dropAll(target);
        }
    }
}
