package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Smaller fixes from the independent review of M07: a repeated join, and idle drones. */
class DroneRejoinAndIdleTest {

    @TempDir
    Path dir;

    @Test
    void aSecondJoinWithoutAQuitKeepsWhatTheOldSessionChangedSinceTheLastSave() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.ticks(200); // saved
        d.setDamageTaken(7); // changed after the last save, nothing queued yet
        w.core.playerJoined(p.id); // joined again: no quit reached the plugin
        w.ticks(5);
        PlayerDrones now = w.drones().player(p.id);
        assertTrue(now.ready());
        assertEquals(7, now.drone("machine_gun").damageTaken(), "the old session's change was saved before the new read");
        w.core.stop();
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        again.rejoin(p);
        assertEquals(7, again.drones().player(p.id).drone("machine_gun").damageTaken());
        again.core.stop();
    }

    @Test
    void aParkedDroneWithNothingToFaceIsNotTeleportedEveryTick() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        w.tick();
        assertEquals("parked", w.drones().park(p.player).key());
        w.tick();
        FakePlatform.FakeBody body = (FakePlatform.FakeBody) a.body();
        int moves = body.moves;
        w.ticks(20);
        assertEquals(moves, body.moves);
        assertEquals("unparked", w.drones().park(p.player).key());
        p.at(10, 64, 0);
        w.tick();
        assertTrue(body.moves > moves, "following moves it again");
        w.core.stop();
    }
}
