package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.testkit.MenuEvents;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Items never leave a unit (and a player's data is never read again) while the write behind them hasn't happened. */
class HeldAmmoTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private static void sql(DroneWorld w, String statement) throws SQLException {
        w.core.storage().database().transaction(c -> {
            try (Statement st = c.createStatement()) {
                st.execute(statement);
            }
            return null;
        });
    }

    private static void breakWrites(DroneWorld w) throws SQLException {
        sql(w, "CREATE TRIGGER fail_writes BEFORE UPDATE ON " + w.core.storage().database().table("units")
                + " BEGIN SELECT RAISE(ABORT, 'disk trouble'); END");
    }

    private static void mendWrites(DroneWorld w) throws SQLException {
        sql(w, "DROP TRIGGER fail_writes");
    }

    /** Past the queue's longest pause, then a few ticks. */
    private static void later(DroneWorld w) {
        for (int i = 0; i < 3; i++) {
            w.platform.now += 60_000;
            w.ticks(2);
        }
    }

    private static long light(DroneWorld w, Mocks.TestPlayer p) {
        return w.platform.receivedTotals(p).getOrDefault("ammo:light", 0);
    }

    private static Drone loadedDrone(DroneWorld w, Mocks.TestPlayer p) {
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 2);
        w.drones().ammo().load(p.player, null);
        w.tick();
        return d;
    }

    @Test
    void dronesAmmoIsHeldUntilItsRemovalIsSavedAndThenHandedOverOnce() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        breakWrites(w);
        assertEquals("unloading", w.drones().ammo().unload(p.player, null).key());
        later(w);
        assertEquals(0, light(w, p), "not saved yet, so nothing is handed over");
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("when it is done")), p.messages.toString());
        mendWrites(w);
        later(w);
        later(w);
        assertEquals(2, light(w, p));
        assertEquals(0, w.core.storage().units().load(d.id()).orElseThrow().totalAmmo());
    }

    @Test
    void aPlayerWhoRelogsMeanwhileIsNotReadFromTheOldData() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        loadedDrone(w, p);
        breakWrites(w);
        w.drones().ammo().unload(p.player, null);
        w.leave(p);
        w.rejoin(p);
        later(w);
        assertFalse(w.drones().player(p.id).ready(), "their writes still wait, so their data isn't read");
        assertEquals(0, light(w, p));
        mendWrites(w);
        later(w);
        later(w);
        assertTrue(w.drones().player(p.id).ready());
        assertEquals(0, w.drones().player(p.id).drone("machine_gun").ammo().total());
        assertEquals(2, light(w, p), "handed over once");
    }

    @Test
    void ammoForAPlayerWhoLeftWaitsForThemToComeBack() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        loadedDrone(w, p);
        breakWrites(w);
        w.drones().ammo().unload(p.player, null);
        w.leave(p);
        mendWrites(w);
        later(w);
        assertEquals(0, light(w, p));
        assertTrue(w.platform.drops.isEmpty(), "not thrown on the ground");
        w.rejoin(p);
        later(w);
        assertEquals(2, light(w, p));
    }

    @Test
    void turretsAmmoIsHeldTheSameWay() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Gunner");
        Turret t = w.burst(p, new BlockPos("world", 5, 64, 5));
        w.giveLight(p, 0, 2);
        w.core.turrets().ammo().depositAll(p.player, t);
        later(w);
        long loaded = t.ammo();
        assertTrue(loaded > 0);
        breakWrites(w);
        assertEquals(2, w.core.turrets().ammo().withdrawAll(p.player, t));
        later(w);
        assertEquals(0, light(w, p), "not saved yet, so nothing is handed over");
        mendWrites(w);
        later(w);
        later(w);
        assertEquals(2, light(w, p));
        assertEquals(0, w.core.storage().units().load(t.id()).orElseThrow().totalAmmo());
    }

    /** The next commit goes through, but its answer is lost on the way back (a MySQL connection dropping). */
    private static void loseNextCommitAnswer(DroneWorld w) {
        AtomicBoolean once = new AtomicBoolean();
        w.core.storage().database().afterCommitForTests(() -> {
            if (once.compareAndSet(false, true)) {
                throw new SQLException("Communications link failure", "08S01");
            }
        });
    }

    @Test
    void aSaveWhoseAnswerWasLostStillHandsTheAmmoOver() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        loseNextCommitAnswer(w);
        w.drones().ammo().unload(p.player, null);
        later(w);
        later(w);
        assertEquals(2, light(w, p), "it was this server's own write, not a change made elsewhere");
        assertEquals(0, w.core.storage().units().load(d.id()).orElseThrow().totalAmmo());
    }

    @Test
    void changesMadeAfterALostAnswerAreWrittenOnTopOfIt() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        loseNextCommitAnswer(w);
        w.drones().ammo().unload(p.player, null);
        d.setDamageTaken(1);
        w.drones().saveAll(); // merged into the write waiting to be tried again
        later(w);
        later(w);
        assertEquals(2, light(w, p));
        var saved = w.core.storage().units().load(d.id()).orElseThrow();
        assertEquals(0, saved.totalAmmo());
        assertTrue(saved.damageTaken() > 0 || d.damageTaken() == 0, saved.toString());
        assertEquals(0, w.core.storage().queue().size());
        assertEquals(0, w.core.storage().queue().refusedCount());
    }

    @Test
    void aTurretSaveWhoseAnswerWasLostStillHandsTheAmmoOver() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Gunner");
        Turret t = w.burst(p, new BlockPos("world", 5, 64, 5));
        w.giveLight(p, 0, 2);
        w.core.turrets().ammo().depositAll(p.player, t);
        later(w);
        loseNextCommitAnswer(w);
        w.core.turrets().ammo().withdrawAll(p.player, t);
        later(w);
        later(w);
        assertEquals(2, light(w, p));
        assertEquals(0, w.core.storage().units().load(t.id()).orElseThrow().totalAmmo());
    }

    @Test
    void ammoForADeadPlayerWaitsUntilTheyAreBack() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        loadedDrone(w, p);
        breakWrites(w);
        w.drones().ammo().unload(p.player, null);
        when(p.player.isDead()).thenReturn(true); // their inventory would be emptied at respawn
        mendWrites(w);
        later(w);
        later(w);
        assertEquals(0, light(w, p));
        when(p.player.isDead()).thenReturn(false);
        later(w);
        assertEquals(2, light(w, p));
    }

    @Test
    void stoppingTheServerWithTheDatabaseDownStillHandsOverToThosePresent() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        loadedDrone(w, p);
        breakWrites(w);
        w.drones().ammo().unload(p.player, null);
        w.core.storage().setShutdownWait(50);
        w.core.stop();
        assertEquals(2, light(w, p), "the change is kept on disk for the next start, so the ammo goes out now");
        assertTrue(Files.exists(dir.resolve("data").resolve("pending-writes.dat")));
    }
    @Test
    void aDroneBayMovesNothingWhileItsWritesFail() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        long rounds = d.ammo().total();
        breakWrites(w);
        w.drones().ammo().load(p.player, null); // nothing to put in, but the drone is saved and that fails
        w.give(d, "light", 1);
        rounds = d.ammo().total();
        w.drones().saveAll();
        later(w);
        w.platform.putCursor(p.player, "IRON_NUGGET", "light", 3);
        w.giveLight(p, 1, 2);
        assertEquals("storage-busy", w.drones().ammo().loadFrom(p.player, "machine_gun", PlayerItems.CURSOR, 3).key());
        assertEquals("storage-busy", w.drones().ammo().loadFrom(p.player, "machine_gun", 1, 2).key());
        assertEquals("storage-busy", w.drones().ammo().unload(p.player, "machine_gun").key());
        assertEquals(3, w.platform.onCursor(p.player));
        assertEquals(2, w.platform.carried(p.player, "IRON_NUGGET", "light"));
        assertEquals(rounds, d.ammo().total());
        assertEquals(0, light(w, p));
        mendWrites(w);
        later(w);
        later(w);
        assertEquals("loaded", w.drones().ammo().loadFrom(p.player, "machine_gun", PlayerItems.CURSOR, 1).key());
        assertEquals(2, w.platform.onCursor(p.player));
        assertEquals(rounds + 32, d.ammo().total());
        assertEquals("unloading", w.drones().ammo().unload(p.player, "machine_gun").key());
        later(w);
        assertEquals((rounds + 32) / 32, light(w, p));
        assertEquals(0, d.ammo().total());
    }

    @Test
    void theDroneBayPutsInAndTakesOut() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        MenuEvents menu = new MenuEvents(w.platform, new TurretListener(w.core.turrets()), p);
        w.drones().menus().openDrone(p.player, "machine_gun");
        menu.click(12, ClickType.LEFT);
        assertEquals("drone-ammo", menu.view().page());

        w.platform.putCursor(p.player, "IRON_NUGGET", "light", 3);
        menu.click(9, ClickType.RIGHT);
        assertEquals(32, d.ammo().total(), "one box");
        menu.drag(DragType.EVEN, 9, 10);
        assertEquals(2, w.platform.onCursor(p.player), "not during the event");
        w.platform.runNextTick();
        assertEquals(0, w.platform.onCursor(p.player));
        assertEquals(96, d.ammo().total());
        w.platform.putCursor(p.player, "IRON_NUGGET", null, 5);
        menu.click(9, ClickType.LEFT);
        assertEquals(5, w.platform.onCursor(p.player), "plain nuggets are no ammo");

        w.platform.cursors.clear();
        w.platform.putItem(p.player, 2, "IRON_NUGGET", "light", 9);
        menu.clickOwn(2, ClickType.SHIFT_LEFT);
        long max = w.drones().capacity(w.drones().player(p.id), d);
        assertEquals(max / 32 * 32, d.ammo().total(), "only what fits");
        assertEquals(9 - (max / 32 - 3), w.platform.carried(p.player, "IRON_NUGGET", "light"));
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("(full)")), p.messages.toString());

        menu.click(25, ClickType.LEFT);
        later(w);
        assertEquals(max / 32, light(w, p));
        assertEquals(0, d.ammo().total());

        w.edit("config.yml", "take-out: true", "take-out: false");
        w.give(d, "light", 1);
        w.drones().menus().openDrone(p.player, "machine_gun");
        menu.click(12, ClickType.LEFT);
        assertNull(menu.view().at(25), "ammo stays in, so there is nothing to take out");
        assertEquals("ammo-stays-in", w.drones().ammo().unload(p.player, "machine_gun").key());
        assertEquals(32, d.ammo().total());
        menu.click(18, ClickType.LEFT);
        assertEquals("drone", menu.view().page());
    }

    @Test
    void stoppingWithASharedDatabaseDownLeavesTheAmmoInTheDrone() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        w.core.storage().queue().drain(true);
        long rounds = w.core.storage().units().load(d.id()).orElseThrow().totalAmmo();
        assertTrue(rounds >= 64);
        breakWrites(w);
        w.drones().ammo().unload(p.player, null);
        w.core.storage().setShutdownWait(50);
        w.core.storage().close(true);
        w.core.stop();
        assertEquals(0, light(w, p), "another server would still read the ammo in the drone");
        DroneWorld again = new DroneWorld(dir);
        mendWrites(again);
        assertEquals(rounds, again.core.storage().units().load(d.id()).orElseThrow().totalAmmo(), "and it stays there");
    }
}
