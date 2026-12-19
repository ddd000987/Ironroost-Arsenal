package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Player leases (plan section 8.2): at most one server at a time may change a player's data, a crashed server's lease
 * runs out by itself, and a player moving between servers waits until the old one has saved. "Now" is a stand-in
 * for the database clock that the test moves by hand, except in {@link #theDatabaseClockIsUsedByDefault}.
 * SQLite here, MySQL/MariaDB in {@link MysqlLeaseTest}.
 */
class LeaseTest {

    static final long LEASE = 30_000;

    @TempDir
    Path dir;
    StorageSettings settings;
    Database db;
    final AtomicLong dbNow = new AtomicLong(1_000_000_000L);
    LeaseRepository leases;
    final UUID player = UUID.randomUUID();

    StorageSettings settings(Path dir) {
        return Fixtures.sqlite(dir);
    }

    void cleanUp(StorageSettings s) {
    }

    @BeforeEach
    void open() throws Exception {
        settings = settings(dir);
        db = Database.open(settings, dir);
        Schema.upgrade(db, "test");
        leases = new LeaseRepository(db, dbNow::get);
    }

    @AfterEach
    void close() {
        db.close();
        cleanUp(settings);
    }

    @Test
    void onlyOneServerHoldsAPlayerAtATime() throws Exception {
        assertTrue(leases.acquire(player, "a", "s1", LEASE));
        assertFalse(leases.acquire(player, "b", "s2", LEASE), "B can't take it while A's lease is live");
        assertEquals("a", leases.holder(player).orElseThrow().serverId());
        assertTrue(leases.holder(player).orElseThrow().live());
        assertEquals(List.of(player), leases.heldBy("a"));
        assertEquals(List.of(), leases.heldBy("b"));
    }

    @Test
    void aCrashedServersLeaseRunsOutAndAnotherServerTakesIt() throws Exception {
        assertTrue(leases.acquire(player, "a", "s1", LEASE));
        dbNow.addAndGet(LEASE - 1);
        assertFalse(leases.acquire(player, "b", "s2", LEASE), "not yet");
        dbNow.addAndGet(2);
        assertTrue(leases.acquire(player, "b", "s2", LEASE), "after 30 seconds without renewing, B may carry on (X03)");
        assertFalse(leases.renew(player, "a", "s1", LEASE), "A, coming back, can't renew a lease B holds now");
        assertEquals("b", leases.holder(player).orElseThrow().serverId());
    }

    @Test
    void releasingLetsTheNextServerTakeItAtOnce() throws Exception {
        assertTrue(leases.acquire(player, "a", "s1", LEASE));
        assertTrue(leases.release(player, "a", "s1"));
        assertTrue(leases.acquire(player, "b", "s2", LEASE));
        assertFalse(leases.release(player, "a", "s1"), "A can't give up B's lease");
        assertTrue(leases.holder(player).orElseThrow().live());
    }

    @Test
    void renewingKeepsTheLeaseAlive() throws Exception {
        assertTrue(leases.acquire(player, "a", "s1", LEASE));
        for (int i = 0; i < 10; i++) {
            dbNow.addAndGet(10_000);
            assertTrue(leases.renew(player, "a", "s1", LEASE));
        }
        assertFalse(leases.acquire(player, "b", "s2", LEASE), "100 seconds later A still holds it");
        assertFalse(leases.renew(player, "a", "other-session", LEASE), "another session of A doesn't hold it");
        dbNow.addAndGet(LEASE + 1);
        assertFalse(leases.renew(player, "a", "s1", LEASE), "a lease that ran out can't be renewed (it may have been taken meanwhile)");
    }

    @Test
    void theSameServerTakesOverFromItsOwnEarlierSession() throws Exception {
        assertTrue(leases.acquire(player, "a", "s1", LEASE));
        assertTrue(leases.acquire(player, "a", "s2", LEASE), "the player rejoined A quickly");
        assertEquals("s2", leases.holder(player).orElseThrow().sessionId());
        assertFalse(leases.renew(player, "a", "s1", LEASE));
    }

    @Test
    void shuttingDownGivesUpEveryLeaseOfTheServer() throws Exception {
        UUID other = UUID.randomUUID();
        leases.acquire(player, "a", "s1", LEASE);
        leases.acquire(other, "a", "s2", LEASE);
        assertEquals(2, leases.releaseAll("a"));
        assertTrue(leases.acquire(player, "b", "s3", LEASE));
        assertTrue(leases.acquire(other, "b", "s4", LEASE));
    }

    @Test
    void theDatabaseClockIsUsedByDefault() throws Exception {
        LeaseRepository real = new LeaseRepository(db);
        long before = real.databaseNow();
        assertTrue(Math.abs(before - System.currentTimeMillis()) < 120_000, "the database clock is in UTC milliseconds: " + before);
        assertTrue(real.acquire(player, "a", "s1", LEASE));
        long expires = real.holder(player).orElseThrow().expiresAt();
        assertTrue(expires >= before + LEASE && expires <= real.databaseNow() + LEASE, "expires " + expires + ", now " + before);
    }

    // ------------------------------------------------------------------ moving between servers (PlayerLeases)

    /** Two servers' lease services on one database, with their tasks run by hand. */
    final class Server {
        final Deque<Runnable> async = new ArrayDeque<>();
        final AtomicLong clock;
        final PlayerLeases leases;
        final List<String> events = new ArrayList<>();

        Server(String id, AtomicLong clock) {
            this.clock = clock;
            Executor a = async::add;
            Executor main = Runnable::run;
            leases = new PlayerLeases(new LeaseRepository(db, dbNow::get), id, settings, 250, a, main, clock::get, Logger.getLogger("lease-" + id));
            leases.addListener(new PlayerLeases.Listener() {
                public void ready(UUID p) { events.add("ready"); }
                public void lost(UUID p) { events.add("lost"); }
                public void stillWaiting(UUID p) { events.add("waiting"); }
            });
        }

        void runAsync() {
            while (!async.isEmpty()) {
                async.poll().run();
            }
        }

        void advance(long millis) {
            clock.addAndGet(millis);
            dbNow.addAndGet(millis);
            leases.tick();
            runAsync();
        }
    }

    @Test
    void aPlayerMovingWaitsUntilTheOldServerHasSavedAndReleased() {
        AtomicLong clock = new AtomicLong();
        Server a = new Server("a", clock);
        Server b = new Server("b", clock);
        a.leases.joined(player);
        a.runAsync();
        assertTrue(a.leases.ready(player));

        // with a proxy, the new server sees the player arrive before the old one sees them leave
        b.leases.joined(player);
        b.runAsync();
        assertEquals(PlayerLeases.State.LOADING, b.leases.state(player), "B can't use the data while A holds it (X01)");
        b.advance(250);
        assertEquals(PlayerLeases.State.LOADING, b.leases.state(player));

        List<String> saved = new ArrayList<>();
        a.leases.left(player, () -> saved.add("written"));
        assertEquals(List.of(), saved, "A's last writes run off the main thread");
        a.runAsync();
        assertEquals(List.of("written"), saved, "A wrote the player's waiting data before giving up the lease (X02)");

        b.advance(250);
        assertTrue(b.leases.ready(player), "the next try after A released gets it");
        assertEquals(List.of("ready"), b.events);
    }

    @Test
    void whenTheLastWritesFailTheLeaseIsKeptUntilItRunsOut() {
        AtomicLong clock = new AtomicLong();
        Server a = new Server("a", clock);
        Server b = new Server("b", clock);
        a.leases.joined(player);
        a.runAsync();
        b.leases.joined(player);
        b.runAsync();
        a.leases.left(player, () -> false); // the database went down before A's last writes went in
        a.runAsync();
        b.advance(250);
        assertEquals(PlayerLeases.State.LOADING, b.leases.state(player),
                "B doesn't read the older data at once: A's writes may still go in (X02, X08)");
        dbNow.addAndGet(LEASE + 1);
        b.advance(250);
        assertTrue(b.leases.ready(player), "after the lease runs out B carries on, as after a crash (X03)");
    }

    @Test
    void aPlayerWhoWaitsTooLongIsToldOnceAndTheTriesGoOn() {
        AtomicLong clock = new AtomicLong();
        Server a = new Server("a", clock);
        Server b = new Server("b", clock);
        a.leases.joined(player);
        a.runAsync();
        b.leases.joined(player);
        b.runAsync();
        for (int i = 0; i < 40; i++) {
            a.leases.tick();
            a.runAsync();
            b.advance(250);
        }
        assertEquals(List.of("waiting"), b.events, "told once after 10 seconds");
        assertEquals(PlayerLeases.State.LOADING, b.leases.state(player));
        a.leases.left(player, null);
        a.runAsync();
        b.advance(250);
        assertEquals(List.of("waiting", "ready"), b.events);
    }

    @Test
    void aServerThatLosesItsLeaseStopsAndTakesItBackLater() {
        AtomicLong clock = new AtomicLong();
        Server a = new Server("a", clock);
        a.leases.joined(player);
        a.runAsync();
        // another server took it (A was frozen for longer than the lease)
        dbNow.addAndGet(LEASE + 1);
        assertDoesNotThrow(() -> assertTrue(new LeaseRepository(db, dbNow::get).acquire(player, "b", "x", LEASE)));
        a.advance(10_000);
        assertEquals(PlayerLeases.State.LOST, a.leases.state(player));
        assertEquals(List.of("ready", "lost"), a.events);
        a.advance(250);
        assertEquals(PlayerLeases.State.LOST, a.leases.state(player), "B still holds it");
        assertDoesNotThrow(() -> new LeaseRepository(db, dbNow::get).release(player, "b", "x"));
        a.advance(250);
        assertTrue(a.leases.ready(player), "back once B let go: the data is read again");
        assertEquals(List.of("ready", "lost", "ready"), a.events);
    }

    @Test
    void aPlayerWhoLeavesWhileWaitingDoesntKeepALease() throws Exception {
        AtomicLong clock = new AtomicLong();
        Server a = new Server("a", clock);
        a.leases.joined(player);
        a.leases.left(player, null); // left before the first try even ran
        a.runAsync();
        a.runAsync();
        assertFalse(leases.holder(player).map(LeaseRepository.Lease::live).orElse(false), "nobody holds the lease");
    }

    @Test
    void withOneServerEveryPlayerIsReadyAtOnce() {
        PlayerLeases solo = PlayerLeases.standalone(Runnable::run, System::currentTimeMillis, Logger.getLogger("solo"));
        solo.joined(player);
        assertTrue(solo.ready(player));
        assertFalse(solo.enabled());
    }
}
