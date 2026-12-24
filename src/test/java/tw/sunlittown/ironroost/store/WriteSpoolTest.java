package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.store.UnitRecord.AmmoBalance;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Writes that couldn't reach the database at shutdown are kept on disk and written at the next start, with the same
 * revision checks as any write: what the database already has is skipped, what something newer overtook is dropped
 * (and said), and a database that still can't be reached keeps the file for the next try.
 */
abstract class WriteSpoolTest {

    @TempDir
    Path dir;
    StorageSettings settings;
    final List<String> log = new ArrayList<>();
    Logger logger;

    abstract StorageSettings settings(Path dir);

    void cleanUp(StorageSettings s) {
    }

    @BeforeEach
    void setUp() {
        settings = settings(dir);
        logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            public void publish(LogRecord r) { log.add(r.getLevel() + " " + r.getMessage()); }
            public void flush() { }
            public void close() { }
        });
    }

    @AfterEach
    void tearDown() {
        cleanUp(settings);
    }

    StorageService open() throws StorageException {
        return StorageService.open(settings, dir, "test", Runnable::run, Runnable::run, System::currentTimeMillis, logger);
    }

    String server() {
        return settings.serverId();
    }

    /** The database these settings name, as a kept file records it. */
    String here() {
        return settings.describe();
    }

    /** A write that fails as if the database were unreachable (keeps the queue from writing what comes after it). */
    static WriteQueue.Op unreachable() {
        return new WriteQueue.Op() {
            public String key() { return "aaa-unreachable"; }
            public WriteResult run() throws SQLException { throw new SQLException("Communications link failure", "08S01"); }
            public WriteQueue.Op merge(WriteQueue.Op newer) { return this; }
            public String describe() { return "unreachable"; }
        };
    }

    /** A save as the turret store makes them. */
    record Save(UnitRecord record, long expected, UnitRepository units, String server) implements WriteQueue.Op {
        public String key() { return "unit:" + record.unitId(); }
        public WriteResult run() throws SQLException { return units.save(record, expected, server); }
        public WriteQueue.Op merge(WriteQueue.Op newer) { return newer; }
        public String describe() { return "save"; }
        public PendingWrite pending() { return new PendingWrite.SaveUnit(record, expected); }
    }

    @Test
    void whatTheDatabaseDidntGetAtShutdownIsWrittenAtTheNextStart() throws Exception {
        StorageService s = open();
        UnitRecord stored = Fixtures.turret(server(), 1, 1);
        assertEquals(WriteResult.DONE, s.units().save(stored, 0, server()));
        UnitRecord changed = Fixtures.changed(stored, 2);
        UnitRecord fresh = Fixtures.turret(server(), 2, 1);
        s.queue().add(unreachable());
        s.queue().add(new Save(changed, 1, s.units(), server()));
        s.queue().add(new Save(fresh, 0, s.units(), server()));
        s.setShutdownWait(300);
        s.close();
        assertTrue(Files.exists(WriteSpool.file(dir)), "kept on disk");
        assertTrue(log.stream().anyMatch(l -> l.contains("kept in data/pending-writes.dat")), log.toString());

        StorageService again = open();
        assertEquals(new WriteSpool.Replayed(2, 0, 0), again.replayed());
        assertEquals(changed, again.units().load(stored.unitId()).orElseThrow());
        assertEquals(fresh, again.units().load(fresh.unitId()).orElseThrow());
        assertFalse(Files.exists(WriteSpool.file(dir)), "written, so the file is gone");
        again.close();

        StorageService third = open();
        assertEquals(WriteSpool.Replayed.NONE, third.replayed(), "nothing is written twice");
        third.close();
    }

    @Test
    void aProfileAndADroneKeptAtShutdownAreWrittenAtTheNextStart() throws Exception {
        StorageService s = open();
        UUID owner = UUID.randomUUID();
        UnitRecord drone = Fixtures.drone(owner, 1);
        ProfileRecord profile = new ProfileRecord(owner, "default", "machine_gun", true,
                List.of(new UnitRecord.TrustEntry(UUID.randomUUID(), "Friend", "")), PackChoice.ON, 1);
        s.close();
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(drone, 0), new PendingWrite.SaveProfile(profile, 0)));
        StorageService again = open();
        assertEquals(new WriteSpool.Replayed(2, 0, 0), again.replayed());
        assertEquals(profile, again.units().loadProfile(owner).orElseThrow());
        assertEquals(drone, again.units().load(drone.unitId()).orElseThrow());
        again.close();
        // kept again (the answer was lost): recognised as already there
        WriteSpool.write(dir, server(), here(), 2, List.of(new PendingWrite.SaveProfile(profile, 0)));
        StorageService third = open();
        assertEquals(new WriteSpool.Replayed(0, 1, 0), third.replayed());
        third.close();
    }

    @Test
    void writingThemAgainIsSafeToRepeat() throws Exception {
        StorageService s = open();
        UnitRecord r = Fixtures.turret(server(), 1, 1);
        s.units().save(r, 0, server());
        UnitRecord two = Fixtures.changed(r, 2);
        s.units().save(two, 1, server()); // it got through, but the answer was lost
        UnitRecord gone = Fixtures.turret(server(), 3, 1);
        s.units().save(gone, 0, server());
        s.units().delete(gone.unitId(), 1, 2, server()); // so did this removal
        s.close();
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(two, 1),
                new PendingWrite.DeleteUnit(gone.unitId(), 1, 2)));
        StorageService again = open();
        assertEquals(new WriteSpool.Replayed(0, 2, 0), again.replayed());
        assertEquals(two, again.units().load(r.unitId()).orElseThrow());
        again.close();
    }

    @Test
    void aWriteSomethingNewerOvertookIsDroppedNotForced() throws Exception {
        StorageService s = open();
        UnitRecord r = Fixtures.turret(server(), 1, 1);
        s.units().save(r, 0, server());
        UnitRecord byAdmin = Fixtures.changed(r, 2);
        s.units().save(byAdmin, 1, server());
        s.close();
        UnitRecord late = new UnitRecord(r.unitId(), r.kind(), r.typeId(), r.owner(), r.ownerName(), 9, r.enabled(), 0, 0,
                Map.of(), List.of(), List.of(new AmmoBalance("arrow", 99, true)), Map.of(), r.location(), 2);
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(late, 1)));
        StorageService again = open();
        assertEquals(new WriteSpool.Replayed(0, 0, 1), again.replayed());
        assertEquals(byAdmin, again.units().load(r.unitId()).orElseThrow(), "the newer version stays");
        assertTrue(log.stream().anyMatch(l -> l.contains("already has a newer version")), log.toString());
        again.close();
    }

    @Test
    void aFileOfAnotherServerIdIsLeftAlone() throws Exception {
        UnitRecord r = Fixtures.turret("someone-else", 1, 1);
        WriteSpool.write(dir, "someone-else", here(), 1, List.of(new PendingWrite.SaveUnit(r, 0)));
        StorageService s = open();
        assertEquals(WriteSpool.Replayed.NONE, s.replayed());
        assertTrue(Files.exists(WriteSpool.file(dir)));
        assertTrue(s.units().load(r.unitId()).isEmpty());
        assertTrue(log.stream().anyMatch(l -> l.contains("someone-else")), log.toString());
        s.close();
        WriteSpool.write(dir, server(), here(), 7, List.of(new PendingWrite.SaveUnit(Fixtures.turret(server(), 2, 1), 0)));
        assertEquals(server(), WriteSpool.read(WriteSpool.file(dir)).serverId());
        assertEquals(List.of(new PendingWrite.SaveUnit(r, 0)),
                WriteSpool.read(dir.resolve("data/pending-writes.dat.server-someone-else-7")).writes(), "set aside, not overwritten");
    }

    /**
     * A file that can't be read stops the start (review of M05): loading the turrets without its changes would bring
     * back rounds already handed out as items. Moving the file away lets the server start without them.
     */
    @Test
    void aBrokenFileStopsTheStartUntilItIsMovedAway() throws Exception {
        UnitRecord r = Fixtures.turret(server(), 1, 1);
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(r, 0)));
        byte[] bytes = Files.readAllBytes(WriteSpool.file(dir));
        bytes[bytes.length / 2] ^= 0x55;
        Files.write(WriteSpool.file(dir), bytes);
        StorageException e = assertThrows(StorageException.class, this::open);
        assertTrue(e.getMessage().contains("move the file"), e.getMessage());
        assertTrue(Files.exists(WriteSpool.file(dir)), "left where it is for the server owner");
        assertArrayEquals(bytes, Files.readAllBytes(WriteSpool.file(dir)), "and not changed");

        Files.write(WriteSpool.file(dir), java.util.Arrays.copyOf(bytes, bytes.length / 3)); // cut short, as by a full disk
        assertThrows(StorageException.class, this::open);

        Files.move(WriteSpool.file(dir), dir.resolve("kept-aside.dat"));
        // started again at once: in a shared database the failed starts signed out, so this isn't "another server"
        StorageService s = open();
        assertEquals(WriteSpool.Replayed.NONE, s.replayed());
        assertTrue(s.units().load(r.unitId()).isEmpty());
        s.close();
    }

    @Test
    void everyValueSurvivesTheFile() throws Exception {
        UnitRecord turret = Fixtures.turret(server(), 1, 4);
        UnitRecord drone = Fixtures.drone(UUID.randomUUID(), 2);
        UnitRecord longText = new UnitRecord(UUID.randomUUID(), turret.kind(), "burst", UUID.randomUUID(), "x", 1, true, 0, 0,
                Map.of(), List.of(), List.of(), Map.of("big", "長".repeat(40_000)), turret.location(), 1);
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(turret, 3), new PendingWrite.SaveUnit(drone, 1)));
        WriteSpool.write(dir, server(), here(), 2, List.of(new PendingWrite.DeleteUnit(turret.unitId(), 4, 5),
                new PendingWrite.SaveUnit(longText, 0)));
        WriteSpool.Contents c = WriteSpool.read(WriteSpool.file(dir));
        assertEquals(List.of(new PendingWrite.SaveUnit(turret, 3), new PendingWrite.SaveUnit(drone, 1),
                new PendingWrite.DeleteUnit(turret.unitId(), 4, 5), new PendingWrite.SaveUnit(longText, 0)), c.writes(),
                "a second stop adds to what the first kept");
        assertEquals(server(), c.serverId());
    }

    @Test
    void aDatabaseThatStillCantBeReachedKeepsTheFile() throws Exception {
        StorageService s = open();
        UnitRepository units = s.units();
        s.close(); // its connection is closed now: every write fails like an unreachable database
        UnitRecord r = Fixtures.turret(server(), 1, 1);
        WriteSpool.write(dir, server(), here(), 1, List.of(new PendingWrite.SaveUnit(r, 0)));
        assertThrows(StorageException.class, () -> WriteSpool.replay(dir, server(), units, logger));
        assertTrue(Files.exists(WriteSpool.file(dir)), "kept for the next start");
    }

    /**
     * A file kept for another database (the storage settings or the table prefix changed after a stop that couldn't
     * reach the database) is set aside, not written here: a new turret kept there (expected revision 0) would
     * otherwise appear in this database. Review of M05, done in M10.
     */
    @Test
    void aFileKeptForAnotherDatabaseIsSetAsideNotWrittenHere() throws Exception {
        UnitRecord r = Fixtures.turret(server(), 1, 1);
        WriteSpool.write(dir, server(), "MySQL/MariaDB elsewhere:3306/old (tables old_*)", 1, List.of(new PendingWrite.SaveUnit(r, 0)));
        StorageService s = open();
        assertEquals(WriteSpool.Replayed.NONE, s.replayed());
        assertTrue(s.units().load(r.unitId()).isEmpty(), "not written into this database");
        assertFalse(Files.exists(WriteSpool.file(dir)), "set aside, so the next stop doesn't add to it");
        try (var files = Files.list(dir.resolve("data"))) {
            Path aside = files.filter(p -> p.getFileName().toString().startsWith("pending-writes.dat.other-storage-")).findFirst()
                    .orElseThrow();
            assertEquals(List.of(new PendingWrite.SaveUnit(r, 0)), WriteSpool.read(aside).writes(), "kept whole");
        }
        assertTrue(log.stream().anyMatch(l -> l.contains("elsewhere") && l.contains("not written")), log.toString());
        s.close();
    }

    @Test
    void aStopThatCantReachANewDatabaseDoesntMixWithAFileKeptForTheOldOne() throws Exception {
        UnitRecord old = Fixtures.turret(server(), 1, 1);
        WriteSpool.write(dir, server(), "SQLite old.db", 1, List.of(new PendingWrite.SaveUnit(old, 0)));
        UnitRecord now = Fixtures.turret(server(), 2, 1);
        WriteSpool.write(dir, server(), here(), 5, List.of(new PendingWrite.SaveUnit(now, 0)));
        assertEquals(List.of(new PendingWrite.SaveUnit(now, 0)), WriteSpool.read(WriteSpool.file(dir)).writes());
        assertEquals(List.of(new PendingWrite.SaveUnit(old, 0)),
                WriteSpool.read(dir.resolve("data/pending-writes.dat.other-storage-5")).writes());
    }
}
