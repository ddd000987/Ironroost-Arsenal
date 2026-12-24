package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.turret.TurretRecords;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Old or late writes never overwrite newer data, at the level of placed turrets (plan section 8.1 and S01, S02): a
 * turret changed or removed in the database by someone else is read again instead of overwritten, a turret placed and
 * removed before it was written leaves nothing, failed writes are kept and tried again, shutdown writes everything,
 * and a crash loses at most the changes since the last save.
 */
class StaleWriteTest {

    @TempDir
    Path dir;

    static final class Logs extends Handler {
        final List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
        @Override public void publish(LogRecord r) { lines.add(r.getLevel() + " " + r.getMessage()); }
        @Override public void flush() { }
        @Override public void close() { }
        boolean has(String text) { return lines.stream().anyMatch(l -> l.contains(text)); }
    }

    Logs logs(TestCore t) {
        Logs l = new Logs();
        t.platform.logger.addHandler(l);
        return l;
    }

    @Test
    void aTurretChangedElsewhereIsReadAgainInsteadOfOverwritten() throws SQLException {
        TestCore t = new TestCore(dir);
        Logs logs = logs(t);
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        UnitRepository units = t.core.storage().units();
        UnitRecord stored = units.load(turret.id()).orElseThrow();
        // another writer (another server, an admin tool) saves a newer version
        UnitRecord theirs = TurretRecords.toRecord(turret, "standalone", stored.revision() + 5);
        java.util.Map<String, String> s = new java.util.LinkedHashMap<>(theirs.targetSettings());
        s.put("priority", "FARTHEST");
        theirs = new UnitRecord(theirs.unitId(), theirs.kind(), theirs.typeId(), theirs.owner(), theirs.ownerName(), 3, theirs.enabled(),
                theirs.damageTaken(), theirs.wear(), s, theirs.trust(), theirs.ammo(), theirs.extras(), theirs.location(), theirs.revision());
        assertEquals(WriteResult.DONE, units.save(theirs, stored.revision(), "admin-tool"));

        // this server changes the turret too, from the revision it knew
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        t.core.requestSave();

        UnitRecord now = units.load(turret.id()).orElseThrow();
        assertEquals("FARTHEST", now.targetSettings().get("priority"), "the newer data in the database stays");
        assertEquals(3, now.level());
        assertEquals(Priority.FARTHEST, turret.settings().priority(), "the placed turret took the database's version");
        assertEquals(3, turret.level());
        assertTrue(logs.has("changed in the database by someone else"), logs.lines.toString());
        assertEquals(now.revision(), t.core.store().revision(turret.id()));

        turret.setLevel(4);
        t.core.requestSave();
        assertEquals(4, units.load(turret.id()).orElseThrow().level(), "later saves go on from the database's revision");
    }

    @Test
    void aTurretRemovedElsewhereLeavesThisServersListAndIsNotBroughtBack() throws SQLException {
        TestCore t = new TestCore(dir);
        Logs logs = logs(t);
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        UnitRepository units = t.core.storage().units();
        long rev = units.load(turret.id()).orElseThrow().revision();
        assertEquals(WriteResult.DONE, units.delete(turret.id(), rev, rev + 1, "admin-tool"));
        turret.setLevel(2);
        t.core.requestSave();
        assertNull(t.core.turrets().byId(turret.id()), "taken off this server's list");
        assertTrue(units.state(turret.id()).deleted(), "and still removed in the database");
        assertTrue(logs.has("removed in the database by someone else"), logs.lines.toString());
    }

    @Test
    void aTurretPlacedAndRemovedBeforeItWasWrittenLeavesNothing() throws SQLException {
        TestCore t = new TestCore(dir);
        StorageService storage = t.core.storage();
        // hold the writes back: nothing is written until the queue drains
        storage.queue().add(blocker());
        Turret turret = t.placeNew(Mocks.player(t.platform, "Bob"), TestCore.pos(2, 64, 2));
        t.core.service().forget(turret);
        storage.queue().cancel("blocker");
        storage.queue().drain(true);
        assertFalse(storage.units().state(turret.id()).exists(), "nothing was ever written for it");
    }

    @Test
    void aFailedWriteIsKeptAndTriedAgain() throws SQLException {
        TestCore t = new TestCore(dir);
        StorageService storage = t.core.storage();
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        FailingOp fail = new FailingOp();
        storage.queue().add(fail);
        turret.setLevel(3);
        t.core.requestSave();
        assertTrue(storage.queue().failing());
        assertEquals(2, storage.queue().size(), "the failed write and the turret change both wait");
        assertFalse(storage.status().connected(), "/ars status shows the database isn't taking writes");
        assertEquals(1, storage.units().load(turret.id()).orElseThrow().level(), "not written yet");
        fail.broken = false;
        storage.queue().drain(true);
        assertEquals(3, storage.units().load(turret.id()).orElseThrow().level(), "written once the database works again");
        assertFalse(storage.queue().failing());
        assertTrue(storage.queue().isEmpty());
    }

    @Test
    void severalChangesMadeWhileTheDatabaseIsDownAreAllWrittenWhenItIsBack() throws SQLException {
        TestCore t = new TestCore(dir);
        StorageService storage = t.core.storage();
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        t.core.requestSave();
        FailingOp fail = new FailingOp();
        storage.queue().add(fail);
        turret.setLevel(2);
        t.core.requestSave();
        turret.setLevel(3);
        turret.settings().setPriority(Priority.FARTHEST);
        t.core.requestSave();
        assertEquals(2, storage.queue().size(), "the two saves of the turret became one");
        fail.broken = false;
        storage.queue().drain(true);
        UnitRecord stored = storage.units().load(turret.id()).orElseThrow();
        assertEquals(3, stored.level(), "the merged save still expected the revision the database had, so it was written");
        assertEquals("FARTHEST", stored.targetSettings().get("priority"));
        assertEquals(3, turret.level(), "and the turret kept its changes");
        assertEquals(0, storage.queue().refusedCount());
    }

    @Test
    void newTurretsAreRefusedWhileTooManyWritesWait() throws Exception {
        TestCore first = new TestCore(dir);
        first.core.stop();
        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("write-queue-limit: 10000", "write-queue-limit: 100"));
        TestCore t = new TestCore(dir);
        StorageService storage = t.core.storage();
        for (int i = 0; i < 100; i++) {
            FailingOp f = new FailingOp();
            f.key = "stuck:" + i;
            storage.queue().add(f);
        }
        storage.queue().drain(true);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        assertNotNull(t.core.service().checkPlace(bob.player, t.burst(), TestCore.pos(5, 64, 5)), "placing is refused");
        assertEquals("place.storage-busy", t.core.service().checkPlace(bob.player, t.burst(), TestCore.pos(5, 64, 5)).langKey());
        for (int i = 0; i < 100; i++) {
            storage.queue().cancel("stuck:" + i);
        }
        assertNull(t.core.service().checkPlace(bob.player, t.burst(), TestCore.pos(5, 64, 5)), "allowed again once the writes are done");
    }

    @Test
    void stoppingWritesEveryChangeStillWaiting() {
        TestCore t = new TestCore(dir);
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        turret.settings().setPriority(Priority.HIGHEST_HEALTH);
        t.core.ammo().setByCommand(turret, 7);
        t.core.stop();
        Turret back = new TestCore(dir).core.turrets().byId(turret.id());
        assertEquals(Priority.HIGHEST_HEALTH, back.settings().priority());
        assertEquals(7, back.ammo());
    }

    @Test
    void aCrashLosesOnlyTheChangesSinceTheLastSave() {
        TestCore t = new TestCore(dir);
        Turret turret = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        long saved = turret.ammo();
        turret.setLevel(2);
        t.core.requestSave();
        turret.setLevel(3); // changed after the last save; the server then dies without stopping
        Turret back = new TestCore(dir).core.turrets().byId(turret.id());
        assertEquals(2, back.level(), "the last saved value, never something older and never an empty turret");
        assertEquals(saved, back.ammo());
    }

    @Test
    void savingOnlyWritesTurretsThatChanged() {
        TestCore t = new TestCore(dir);
        Turret a = t.place(Mocks.player(t.platform, "Bob"), TestCore.pos(1, 64, 1));
        t.place(Mocks.player(t.platform, "Ann"), TestCore.pos(9, 64, 9));
        t.core.requestSave(); // filling the ammo after placing only marked the turrets as changed
        assertEquals(0, t.core.store().capture(t.core.turrets().all()), "nothing changed since the last save");
        a.setLevel(2);
        assertEquals(1, t.core.store().capture(t.core.turrets().all()));
    }

    static WriteQueue.Op blocker() {
        return new WriteQueue.Op() {
            public String key() { return "blocker"; }
            public WriteResult run() throws SQLException { throw new SQLException("held back"); }
            public WriteQueue.Op merge(WriteQueue.Op newer) { return newer; }
            public String describe() { return "blocker"; }
        };
    }

    static final class FailingOp implements WriteQueue.Op {
        volatile boolean broken = true;
        String key = "failing:" + UUID.randomUUID();
        public String key() { return key; }
        public WriteResult run() throws SQLException {
            if (broken) {
                throw new SQLException("Communications link failure", "08S01");
            }
            return WriteResult.DONE;
        }
        public WriteQueue.Op merge(WriteQueue.Op newer) { return newer; }
        public String describe() { return "test write"; }
    }
}
