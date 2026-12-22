package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

/** Items never leave a unit (and a player's data is never read again) while the write behind them hasn't happened. */
class HeldAmmoTest {

    @TempDir
    Path dir;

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
        w.drones().load(p.player, null);
        w.tick();
        return d;
    }

    @Test
    void dronesAmmoIsHeldUntilItsRemovalIsSavedAndThenHandedOverOnce() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = loadedDrone(w, p);
        breakWrites(w);
        assertEquals("unloading", w.drones().unload(p.player, null).key());
        later(w);
        assertEquals(0, light(w, p), "not saved yet, so nothing is handed over");
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("once that is saved")), p.messages.toString());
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
        w.drones().unload(p.player, null);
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
        w.drones().unload(p.player, null);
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
}
