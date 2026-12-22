package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Servers sharing a database (plan sections 8.1 and 8.3): one server-id per running server, and the settings
 * fingerprint that tells which weapon and unit files differ between servers (X05). SQLite here, MySQL/MariaDB in
 * {@link MysqlServerIdentityTest}.
 */
class ServerIdentityTest {

    @TempDir
    Path dir;
    StorageSettings settings;
    Database db;
    final AtomicLong now = new AtomicLong(5_000_000L);
    ServerRegistry servers;
    final ConfigFingerprint fp = new ConfigFingerprint("abc", Map.of("turrets/burst.yml", "1"));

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
        servers = new ServerRegistry(db, now::get);
    }

    @AfterEach
    void close() {
        db.close();
        cleanUp(settings);
    }

    @Test
    void aSecondRunningServerWithTheSameIdIsRefused() throws Exception {
        servers.register("lobby", "i1", "0.4.0", fp, "turrets", 30_000);
        now.addAndGet(5_000);
        ServerRegistry.DuplicateServerException e = assertThrows(ServerRegistry.DuplicateServerException.class,
                () -> servers.register("lobby", "i2", "0.4.0", fp, "turrets", 30_000));
        assertEquals(5_000, e.ageMillis());
        servers.register("survival", "i3", "0.4.0", fp, "turrets", 30_000);
    }

    @Test
    void aStoppedOrCrashedServerCanStartAgain() throws Exception {
        servers.register("lobby", "i1", "0.4.0", fp, "turrets", 30_000);
        servers.goodbye("lobby", "i1");
        servers.register("lobby", "i2", "0.4.0", fp, "turrets", 30_000);
        now.addAndGet(31_000); // i2 crashed: no heartbeat for longer than the window
        servers.register("lobby", "i3", "0.4.0", fp, "turrets", 30_000);
        assertFalse(servers.heartbeat("lobby", "i2", fp), "the crashed instance, coming back, learns its id is taken");
        assertTrue(servers.heartbeat("lobby", "i3", fp));
    }

    interface SqlCall {
        Object call() throws java.sql.SQLException;
    }

    static void sql(SqlCall c) {
        try {
            c.call();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aServerRestartedRightAfterACrashWaitsForItsOldRowAndStarts() throws Exception {
        servers.register("lobby", "crashed", "0.4.0", fp, "turrets", 30_000);
        now.addAndGet(5_000); // a hosting panel restarts the crashed server five seconds later
        AtomicLong waited = new AtomicLong();
        AtomicLong told = new AtomicLong(-1);
        servers.registerWaiting("lobby", "restarted", "0.4.0", fp, "turrets", 30_000,
                ms -> { waited.addAndGet(ms); now.addAndGet(ms); }, told::set);
        assertTrue(servers.heartbeat("lobby", "restarted", fp), "the restarted server holds the id");
        assertFalse(servers.heartbeat("lobby", "crashed", fp));
        assertEquals(25_000, told.get(), "the owner is told how long it may wait");
        assertTrue(waited.get() >= 25_000 && waited.get() <= 32_000, "waited " + waited.get());
    }

    @Test
    void aServerWaitingForAnIdThatIsStillRenewedIsRefused() throws Exception {
        servers.register("lobby", "alive", "0.4.0", fp, "turrets", 30_000);
        now.addAndGet(5_000);
        AtomicLong waited = new AtomicLong();
        assertThrows(ServerRegistry.DuplicateServerException.class, () -> servers.registerWaiting("lobby", "second", "0.4.0", fp,
                "turrets", 30_000, ms -> {
                    waited.addAndGet(ms);
                    now.addAndGet(ms);
                    if (waited.get() >= 4_000) {
                        sql(() -> servers.heartbeat("lobby", "alive", fp)); // the other server renews every 10 seconds at most
                    }
                }, ms -> { }));
        assertTrue(waited.get() < 10_000, "refused as soon as the row was renewed, after " + waited.get());
        assertTrue(servers.heartbeat("lobby", "alive", fp), "the running server keeps its id");
    }

    @Test
    void aServerWaitingForAnIdThatShutsDownMeanwhileStarts() throws Exception {
        servers.register("lobby", "stopping", "0.4.0", fp, "turrets", 30_000);
        now.addAndGet(1_000);
        servers.registerWaiting("lobby", "next", "0.4.0", fp, "turrets", 30_000, ms -> {
            now.addAndGet(ms);
            sql(() -> { servers.goodbye("lobby", "stopping"); return null; });
        }, ms -> { });
        assertTrue(servers.heartbeat("lobby", "next", fp));
    }

    @Test
    void twoServersStartingAtTheSameMomentWithOneIdCantBothGetIn() throws Exception {
        servers.register("lobby", "old", "0.4.0", fp, "turrets", 30_000);
        servers.goodbye("lobby", "old"); // the row is there and free: the case a read-then-write lets two through
        int n = 8;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        java.util.List<Database> dbs = new java.util.ArrayList<>();
        try {
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            java.util.List<java.util.concurrent.Future<Boolean>> starts = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                Database own = db.dialect() == Dialect.SQLITE ? db : Database.open(settings, dir);
                if (own != db) {
                    dbs.add(own);
                }
                ServerRegistry r = new ServerRegistry(own, now::get);
                String instance = "i" + i;
                starts.add(pool.submit(() -> {
                    go.await();
                    try {
                        r.register("lobby", instance, "0.4.0", fp, "turrets", 30_000);
                        return true;
                    } catch (ServerRegistry.DuplicateServerException e) {
                        return false;
                    }
                }));
            }
            go.countDown();
            int in = 0;
            for (java.util.concurrent.Future<Boolean> f : starts) {
                if (f.get(30, java.util.concurrent.TimeUnit.SECONDS)) {
                    in++;
                }
            }
            assertEquals(1, in, "exactly one of the servers with the same id starts");
        } finally {
            pool.shutdownNow();
            dbs.forEach(Database::close);
        }
    }

    @Test
    void otherServersAreListedWithTheirFiles() throws Exception {
        servers.register("a", "ia", "0.4.0", fp, "turrets", 30_000);
        servers.register("b", "ib", "0.4.0", new ConfigFingerprint("def", Map.of("turrets/burst.yml", "2")), "turrets", 30_000);
        List<ServerRegistry.ServerRow> others = servers.others("a", 60_000);
        assertEquals(1, others.size());
        assertEquals("b", others.getFirst().serverId());
        assertEquals(List.of("turrets/burst.yml"), fp.differences(others.getFirst().files()));
        now.addAndGet(61_000);
        assertTrue(servers.others("a", 60_000).isEmpty(), "a server that stopped writing is no longer listed");
    }

    @Test
    void theFingerprintCoversWeaponAndUnitFilesOnly(@TempDir Path a, @TempDir Path b) throws Exception {
        for (Path p : List.of(a, b)) {
            Files.createDirectories(p.resolve("turrets"));
            Files.createDirectories(p.resolve("weapons"));
            Files.writeString(p.resolve("weapons/burst.yml"), "behavior: hitscan\n");
            Files.writeString(p.resolve("config.yml"), p.equals(a) ? "language: en_us\n" : "language: zh_tw\n");
        }
        Files.writeString(a.resolve("turrets/burst.yml"), "weapon: burst\nrange: 16\n");
        Files.writeString(b.resolve("turrets/burst.yml"), "weapon: burst\r\nrange: 16\r\n");
        ConfigFingerprint fa = ConfigFingerprint.compute(a);
        assertEquals(fa, ConfigFingerprint.compute(b), "line endings and config.yml don't count");
        Files.writeString(b.resolve("turrets/burst.yml"), "weapon: burst\nrange: 20\n");
        Files.createDirectories(b.resolve("drones"));
        Files.writeString(b.resolve("drones/machine_gun.yml"), "weapon: burst\n");
        ConfigFingerprint fb = ConfigFingerprint.compute(b);
        assertNotEquals(fa.hash(), fb.hash());
        assertEquals(List.of("drones/machine_gun.yml", "turrets/burst.yml"), fa.differences(fb.files()));
        assertEquals(fb.files(), ConfigFingerprint.decode(ConfigFingerprint.encode(fb.files())));
    }

    @Test
    void aHeartbeatArrivingAfterTheGoodbyeDoesNotBringTheRowBack() throws Exception {
        servers.register("lobby", "i1", "0.4.0", fp, "turrets", 30_000);
        servers.goodbye("lobby", "i1");
        assertFalse(servers.heartbeat("lobby", "i1", fp), "the server said goodbye");
        servers.register("lobby", "i2", "0.4.0", fp, "turrets", 30_000);
    }
}
