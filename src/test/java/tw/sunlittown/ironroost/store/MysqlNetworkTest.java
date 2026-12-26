package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Two (or three) whole plugin instances sharing one real MySQL/MariaDB database, as servers behind a proxy would:
 * each server keeps its own turrets (plan X07), different weapon files are reported (X05), one server-id can't be
 * used twice, and a player moving between servers waits for the old server's lease (X01, X02).
 */
@Tag("mysql")
class MysqlNetworkTest {

    @TempDir
    Path a;
    @TempDir
    Path b;
    @TempDir
    Path c;
    final String prefix = Fixtures.uniquePrefix();
    final List<IronroostCore> running = new ArrayList<>();

    @AfterEach
    void stopAll() {
        for (IronroostCore core : running) {
            core.stop();
        }
        Fixtures.dropAll(Fixtures.mysql(prefix, "x"));
    }

    /** Makes the plugin folder (bundled files) and points its config.yml at the test database. */
    void useMysql(Path dir, String serverId) throws Exception {
        new TestCore(dir).core.stop();
        StorageSettings m = Fixtures.mysql(prefix, serverId);
        Path config = dir.resolve("config.yml");
        String text = Files.readString(config)
                .replace("type: sqlite", "type: mysql")
                .replace("server-id: standalone", "server-id: " + serverId)
                .replace("table-prefix: ir_", "table-prefix: " + prefix)
                .replace("host: localhost", "host: " + m.host())
                .replace("port: 3306", "port: " + m.port())
                .replace("database: ironroost", "database: " + m.database())
                .replace("username: ironroost", "username: " + m.username())
                .replace("password: \"\"", "password: \"" + m.password() + "\"")
                .replace("properties: {}", "properties: {allowPublicKeyRetrieval: true, sslMode: DISABLED}");
        Files.writeString(config, text);
    }

    record Server(FakePlatform platform, IronroostCore core) {
    }

    Server start(Path dir) {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        running.add(core);
        return new Server(platform, core);
    }

    @Test
    void eachServerKeepsItsOwnTurretsAndEveryoneCanListThem() throws Exception {
        useMysql(a, "lobby");
        useMysql(b, "survival");
        Server sa = start(a);
        Server sb = start(b);
        Mocks.TestPlayer bob = Mocks.player(sa.platform(), "Bob");
        sa.platform().putBlock(TestCore.pos(1, 64, 1), sa.core().turrets().types().get("burst").block());
        Turret placed = sa.core().turrets().service().place(bob.player, sa.core().turrets().types().get("burst"), TestCore.pos(1, 64, 1));
        assertNotNull(placed);
        assertEquals(0, sb.core().turrets().turrets().size(), "survival doesn't load the lobby's turret");
        var all = sb.core().storage().units().listTurrets();
        assertEquals(1, all.size());
        assertEquals("lobby", all.getFirst().serverId(), "survival can see where it is");
        assertTrue(sa.core().storage().shared());
        assertTrue(sa.core().storage().leases().enabled());

        // an admin on survival lists the network's turrets with a command
        Mocks.TestPlayer admin = Mocks.admin(sb.platform(), "Admin");
        new tw.sunlittown.ironroost.command.IronroostCommand(sb.core(), new tw.sunlittown.turrets.command.TurretCommand(sb.core().turrets()))
                .onCommand(admin.player, org.mockito.Mockito.mock(org.bukkit.command.Command.class), "ars",
                        new String[] {"turret", "list", "network"});
        assertTrue(admin.messages.stream().anyMatch(m -> m.contains("lobby") && m.contains("Bob")), admin.messages.toString());

        // %ironroostarsenal_turrets% is this server's, %ironroostarsenal_turrets_total% the whole network's (counted in the background)
        var survivalValues = new tw.sunlittown.ironroost.papi.PlaceholderValues(sb.core());
        assertEquals("0", survivalValues.value(bob.id, "turrets"));
        survivalValues.value(bob.id, "turrets_total");
        assertEquals("1", survivalValues.value(bob.id, "turrets_total"));

        sa.core().stop();
        running.remove(sa.core());
        Server again = start(a);
        assertNotNull(again.core().turrets().turrets().byId(placed.id()), "the lobby loads it again after a restart");
    }

    @Test
    void serversWithDifferentWeaponFilesAreTold() throws Exception {
        useMysql(a, "lobby");
        useMysql(b, "survival");
        Path burst = b.resolve("weapons/burst.yml");
        Files.writeString(burst, Files.readString(burst) + "\n# survival's own change\n");
        Server sa = start(a);
        Server sb = start(b);
        List<String> seenByB = sb.core().storage().configMismatches();
        assertEquals(1, seenByB.size(), seenByB.toString());
        assertTrue(seenByB.getFirst().contains("lobby") && seenByB.getFirst().contains("weapons/burst.yml"), seenByB.toString());
        sa.platform().runRepeating(); // lobby's next heartbeat
        assertTrue(sa.core().storage().configMismatches().getFirst().contains("survival"));
        assertEquals(1, sa.core().storage().status().otherServers());
    }

    @Test
    void oneServerIdCantBeUsedByTwoRunningServers() throws Exception {
        useMysql(a, "lobby");
        useMysql(c, "lobby");
        Server sa = start(a);
        FakePlatform platform = new FakePlatform(c);
        IronroostCore twin = new IronroostCore(platform, new SplittableRandom(1));
        // since 0.10.0 a start finding its server-id in use watches the row (a crashed copy of itself stops renewing
        // it); lobby keeps renewing, as a running server does every renew-seconds
        StorageService la = sa.core().storage();
        java.util.concurrent.ScheduledExecutorService beat = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        beat.scheduleAtFixedRate(() -> {
            try {
                la.servers().heartbeat("lobby", la.instanceId(), la.fingerprint());
            } catch (java.sql.SQLException ignored) {
            }
        }, 500, 500, java.util.concurrent.TimeUnit.MILLISECONDS);
        try {
            long started = System.nanoTime();
            IllegalStateException e = assertThrows(IllegalStateException.class, twin::start);
            assertTrue(e.getMessage().contains("needs its own server-id"), e.getMessage());
            assertTrue(System.nanoTime() - started < 10_000_000_000L, "refused as soon as lobby renewed, not after the lease");
        } finally {
            beat.shutdownNow();
        }
    }

    /** A server restarted right after it crashed (its old row no longer renewed) waits for the row and starts. */
    @Test
    void aServerRestartedRightAfterACrashStartsOnceItsOldRowRunsOut() throws Exception {
        useMysql(a, "lobby");
        Files.writeString(a.resolve("config.yml"), Files.readString(a.resolve("config.yml")).replace("    seconds: 30\n", "    seconds: 10\n")
                .replace("renew-seconds: 10", "renew-seconds: 3"));
        start(a); // and never renews again: as if it crashed
        IronroostCore again = new IronroostCore(new FakePlatform(a), new SplittableRandom(2));
        long started = System.nanoTime();
        again.start();
        try {
            long waited = (System.nanoTime() - started) / 1_000_000;
            assertTrue(waited >= 5_000 && waited < 15_000, "waited " + waited + " ms for the 10-second lease");
            assertTrue(again.storage().shared());
        } finally {
            again.stop();
        }
    }

    @Test
    void aPlayerMovingToAnotherServerWaitsForTheOldOneToSave() throws Exception {
        useMysql(a, "lobby");
        useMysql(b, "survival");
        Server sa = start(a);
        Server sb = start(b);
        UUID player = UUID.randomUUID();
        sa.core().playerJoined(player);
        assertTrue(sa.core().storage().leases().ready(player));
        sb.core().playerJoined(player);
        assertEquals(PlayerLeases.State.LOADING, sb.core().storage().leases().state(player));
        sa.core().playerLeft(player);
        sb.platform().now += 300;
        sb.platform().runRepeating();
        assertTrue(sb.core().storage().leases().ready(player), "survival has the player once the lobby let go");
        assertEquals(1, sb.core().storage().status().leasesHeld());
    }
}
