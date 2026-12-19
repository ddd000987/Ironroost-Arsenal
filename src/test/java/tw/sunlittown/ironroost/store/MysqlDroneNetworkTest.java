package tw.sunlittown.ironroost.store;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Plan 1.1's network half and X01 to X03, with two whole plugin instances (two "servers") on one real MySQL/MariaDB
 * database: a player's drone, its ammo, health and wear follow them to the other server; the new server can't summon
 * before it holds their lease; a slow save on the old server is waited for; a server that crashes lets go after the
 * lease runs out, and never two servers hold the player at once. The turret stays on its own server.
 */
@Tag("mysql")
class MysqlDroneNetworkTest {

    @TempDir
    Path a;
    @TempDir
    Path b;
    final String prefix = Fixtures.uniquePrefix();
    final List<IronroostCore> running = new ArrayList<>();

    @AfterEach
    void stopAll() {
        for (IronroostCore core : running) {
            core.stop();
        }
        Fixtures.dropAll(Fixtures.mysql(prefix, "x"));
    }

    void useMysql(Path dir, String serverId, int leaseSeconds) throws Exception {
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
                .replace("properties: {}", "properties: {allowPublicKeyRetrieval: true, sslMode: DISABLED}")
                .replace("    seconds: 30\n", "    seconds: " + leaseSeconds + "\n")
                .replace("    renew-seconds: 10\n", "    renew-seconds: " + Math.max(1, leaseSeconds / 3) + "\n");
        Files.writeString(config, text);
    }

    record Server(FakePlatform platform, IronroostCore core) {
        DronesCore drones() { return core.drones(); }

        void tick() { platform.runRepeating(); }

        void ticks(int n) { for (int i = 0; i < n; i++) tick(); }

        /** Lets the lease retries and renewals come due (they go by the wall clock). */
        void later(long millis) { platform.now += millis; tick(); }
    }

    Server start(Path dir) {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        running.add(core);
        return new Server(platform, core);
    }

    static Mocks.TestPlayer arrive(Server s, Mocks.TestPlayer p) {
        s.platform().players.put(p.id, p.player);
        s.core().playerJoined(p.id);
        return p;
    }

    static void depart(Server s, Mocks.TestPlayer p) {
        s.core().playerLeft(p.id);
        s.platform().players.remove(p.id);
    }

    static Zombie zombie(Server s, double x, double y, double z) {
        Zombie e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
        when(e.getName()).thenReturn("Zombie");
        s.platform().entities.add(e);
        return e;
    }

    /** P on server A with an unlocked machine gun holding one box (32 rounds), out and firing 10 shots. */
    Drone tenShotsOnA(Server sa, Mocks.TestPlayer p) {
        arrive(sa, p);
        assertTrue(sa.core().storage().leases().ready(p.id));
        assertTrue(sa.drones().player(p.id).ready());
        assertTrue(sa.drones().unlock(p.player, "machine_gun").ok());
        sa.platform().putItem(p.player, 0, "IRON_NUGGET", "light", 1);
        assertTrue(sa.drones().load(p.player, null).ok());
        assertTrue(sa.drones().summon(p.player, "machine_gun").ok());
        Zombie z = zombie(sa, 6, 64, 0);
        for (int i = 0; i < 100 && sa.platform().droneHits.size() < 10; i++) {
            sa.tick();
        }
        sa.platform().entities.remove(z);
        assertEquals(10, sa.platform().droneHits.size());
        Drone d = sa.drones().player(p.id).drone("machine_gun");
        assertEquals(22, d.ammo().total());
        return d;
    }

    @Test
    void x01TheDroneFollowsThePlayerToTheOtherServerWithItsAmmoHealthAndWear() throws Exception {
        useMysql(a, "lobby", 30);
        useMysql(b, "survival", 30);
        Server sa = start(a);
        Server sb = start(b);
        Mocks.TestPlayer p = Mocks.player(sa.platform(), "Pilot");
        Turret turret = placeTurret(sa, p);
        Drone onA = tenShotsOnA(sa, p);
        onA.setDamageTaken(3);
        long wear = onA.wear();
        assertTrue(wear > 0);

        // B sees them first (the proxy's join comes before the old server's quit): B waits for the lease
        arrive(sb, p);
        assertEquals(PlayerLeases.State.LOADING, sb.core().storage().leases().state(p.id));
        assertEquals("syncing", sb.drones().summon(p.player, "machine_gun").key(), "B can't summon before it holds the lease");
        sb.later(300);
        assertEquals(PlayerLeases.State.LOADING, sb.core().storage().leases().state(p.id), "A still holds them");

        depart(sa, p);
        assertEquals(0, sa.drones().activeCount(), "the drone left A");
        assertEquals(0, sa.platform().bodies.alive().size());
        sb.later(300);
        PlayerDrones onB = sb.drones().player(p.id);
        assertTrue(onB.ready(), "B holds them now and read their data");
        Drone d = onB.drone("machine_gun");
        assertEquals(22, d.ammo().total(), "32 minus the 10 rounds fired on A");
        assertEquals(3, d.damageTaken());
        assertEquals(wear, d.wear());
        assertNotNull(onB.active(), "it was out on A, so it comes out on B");
        assertEquals(1, sb.platform().bodies.alive().size());

        // the turret stays on A
        assertNotNull(sa.core().turrets().turrets().byId(turret.id()));
        assertEquals(0, sb.core().turrets().turrets().size());

        // and back to A: still the same
        sb.ticks(2);
        arrive(sa, p);
        depart(sb, p);
        sa.later(300);
        assertEquals(22, sa.drones().player(p.id).drone("machine_gun").ammo().total());
        assertEquals(1, sa.platform().bodies.alive().size());
    }

    Turret placeTurret(Server s, Mocks.TestPlayer p) {
        var type = s.core().turrets().types().get("burst");
        s.platform().putBlock(TestCore.pos(1, 64, -4), type.block());
        return s.core().turrets().service().place(p.player, type, TestCore.pos(1, 64, -4));
    }

    @Test
    void x02ASlowSaveOnTheOldServerIsWaitedForAndNeverOverwritten() throws Exception {
        useMysql(a, "lobby", 30);
        useMysql(b, "survival", 30);
        Server sa = start(a);
        Server sb = start(b);
        Mocks.TestPlayer p = Mocks.player(sa.platform(), "Pilot");
        tenShotsOnA(sa, p);
        // the last change before leaving is still in A's queue when they move
        sa.drones().player(p.id).drone("machine_gun").setDamageTaken(4);
        sa.platform().holdAsync = true;
        depart(sa, p);
        arrive(sb, p);
        for (int i = 0; i < 12; i++) {
            sb.later(1000);
        }
        assertEquals(PlayerLeases.State.LOADING, sb.core().storage().leases().state(p.id), "B waits while A is still saving");
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("still being saved")), "they are told their data is being synced: " + p.messages);
        assertEquals("syncing", sb.drones().summon(p.player, "machine_gun").key());
        sa.platform().holdAsync = false;
        for (Runnable r : List.copyOf(sa.platform().heldAsync)) {
            r.run();
        }
        sa.platform().heldAsync.clear();
        sb.later(300);
        PlayerDrones onB = sb.drones().player(p.id);
        assertTrue(onB.ready());
        assertEquals(22, onB.drone("machine_gun").ammo().total());
        assertEquals(4, onB.drone("machine_gun").damageTaken(), "the save A finished last is what B reads");
    }

    @Test
    void x03AServerThatCrashesLetsGoAfterTheLeaseAndNeverTwoHoldThePlayer() throws Exception {
        useMysql(a, "lobby", 10);
        useMysql(b, "survival", 10);
        Server sa = start(a);
        Server sb = start(b);
        Mocks.TestPlayer p = Mocks.player(sa.platform(), "Pilot");
        tenShotsOnA(sa, p);
        sa.tick(); // the last autosave (at most autosave-seconds of firing can be lost in a real crash)
        // A "crashes": it stops ticking and never says goodbye
        arrive(sb, p);
        sb.later(300);
        assertEquals(PlayerLeases.State.LOADING, sb.core().storage().leases().state(p.id));
        Thread.sleep(10_500); // the lease runs out by the database's clock
        sb.later(300);
        PlayerDrones onB = sb.drones().player(p.id);
        assertTrue(onB.ready(), "B took over once A's lease ran out");
        assertEquals(22, onB.drone("machine_gun").ammo().total());
        assertNotNull(onB.active(), "it was out on A, so it comes out on B");
        assertTrue(sb.drones().summon(p.player, "machine_gun").key().equals("already-out"));

        // A comes back to life: its renewal fails, so it lets go and puts its drone away
        sa.later(20_000);
        assertEquals(PlayerLeases.State.LOST, sa.core().storage().leases().state(p.id));
        assertEquals(0, sa.drones().activeCount(), "never a drone on two servers");
        assertFalse(sa.drones().player(p.id).ready(), "and nothing of theirs is written from A");
        // B still holds them
        sb.later(5000);
        assertTrue(sb.core().storage().leases().ready(p.id));
    }
}
