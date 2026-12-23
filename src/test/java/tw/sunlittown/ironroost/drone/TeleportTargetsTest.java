package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.GameMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The user's decision (2026-12-20): the teleport drone never takes its owner to a player in spectator mode or to a
 * vanished player (whatever vanish plugin hides them, and with none installed), whether picked with the controller or
 * turned so while the drone flies there.
 */
class TeleportTargetsTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private record Setup(DroneWorld w, Mocks.TestPlayer pilot, Drone drone) {
    }

    private Setup setup() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "teleport");
        w.give(d, "phase_cell", 5);
        w.summon(p, "teleport");
        w.platform.giveController(p.player, false);
        return new Setup(w, p, d);
    }

    @Test
    void aPlayerInSpectatorModeCanNotBePicked() {
        Setup s = setup();
        Mocks.TestPlayer watcher = s.w().join("Watcher").at(9, 64, 0);
        watcher.gameMode = GameMode.SPECTATOR;
        s.w().platform.entities.add(watcher.player);
        DronesCore.Answer a = s.w().drones().controllerClick(s.pilot().player, false, DronesCore.Click.LEFT, false, watcher.player);
        assertEquals("controller.refused", a.key());
        s.w().ticks(80);
        assertTrue(s.w().platform.bodies.teleports.isEmpty());
        assertEquals(5, s.drone().ammo().total());
    }

    @Test
    void aVanishedPlayerCanNotBePicked() {
        Setup s = setup();
        Mocks.TestPlayer hidden = s.w().join("Hidden").at(9, 64, 0);
        s.w().platform.entities.add(hidden.player);
        s.w().platform.vanished.add(hidden.id);
        DronesCore.Answer a = s.w().drones().controllerClick(s.pilot().player, false, DronesCore.Click.LEFT, false, hidden.player);
        assertEquals("controller.refused", a.key());
        s.w().ticks(80);
        assertTrue(s.w().platform.bodies.teleports.isEmpty());
    }

    @Test
    void aPlayerWhoVanishesWhileTheDroneFliesThereIsLetGoAndNothingIsPaid() {
        Setup s = setup();
        Mocks.TestPlayer target = s.w().join("Target").at(12, 64, 0);
        s.w().platform.entities.add(target.player);
        assertEquals("controller.selected",
                s.w().drones().controllerClick(s.pilot().player, false, DronesCore.Click.LEFT, false, target.player).key());
        s.w().ticks(3);
        s.w().platform.vanished.add(target.id);
        s.w().ticks(80);
        assertTrue(s.w().platform.bodies.teleports.isEmpty());
        assertEquals(5, s.drone().ammo().total());
    }

    @Test
    void anOrdinaryPlayerStillCanBePicked() {
        Setup s = setup();
        Mocks.TestPlayer target = s.w().join("Target").at(9, 64, 0);
        s.w().platform.entities.add(target.player);
        assertEquals("controller.selected",
                s.w().drones().controllerClick(s.pilot().player, false, DronesCore.Click.LEFT, false, target.player).key());
        s.w().ticks(80);
        assertEquals(1, s.w().platform.bodies.teleports.size());
    }
}
