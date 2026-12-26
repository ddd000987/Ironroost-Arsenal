package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** {@code drones.summon-cooldown-seconds}: the wait before a player can bring a drone out again. */
class SummonCooldownTest {

    @TempDir
    Path dir;

    private static DroneWorld waiting(Path dir) {
        DroneWorld w = new DroneWorld(dir);
        assertEquals(List.of(), w.edit("config.yml", "summon-cooldown-seconds: 0", "summon-cooldown-seconds: 30"));
        return w;
    }

    @Test
    void thereIsNoWaitByDefault() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.unlock(p, "laser");
        w.summon(p);
        w.summon(p, "laser");
        assertTrue(w.drones().deactivate(p.player).ok());
        w.summon(p);
    }

    @Test
    void puttingAwayStartsTheWaitAndTheMessageSaysHowLongIsLeft() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.platform.now += 100_000;
        assertTrue(w.drones().deactivate(p.player).ok(), "putting away is never held back");
        DronesCore.Answer a = w.drones().summon(p.player, "machine_gun");
        assertEquals("summon-cooldown", a.key());
        w.drones().tell(p.player, a);
        assertTrue(p.lastMessage().contains("30s"), p.lastMessage());
        w.platform.now += 29_001;
        assertArrayEquals(new Object[] {"seconds", 1L}, w.drones().summon(p.player, "machine_gun").placeholders());
        w.platform.now += 999;
        w.summon(p);
    }

    @Test
    void switchingWaitsTooAndTheOldDroneStaysOut() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.unlock(p, "laser");
        w.summon(p);
        assertEquals("already-out", w.drones().summon(p.player, "machine_gun").key());
        assertEquals("summon-cooldown", w.drones().summon(p.player, "laser").key());
        assertEquals("machine_gun", w.drones().activeOf(p.player).drone().typeId());
        w.platform.now += 30_000;
        w.summon(p, "laser");
    }

    @Test
    void theHotkeyWaitsToo() {
        DroneWorld w = waiting(dir);
        w.edit("config.yml", "  hotkey:\n    enabled: false", "  hotkey:\n    enabled: true");
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        assertEquals("summoned", w.drones().hotkey(p.player).key());
        assertEquals("deactivated", w.drones().hotkey(p.player).key());
        assertEquals("summon-cooldown", w.drones().hotkey(p.player).key());
    }

    @Test
    void theBypassPermissionSkipsTheWait() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot").with(DronesCore.PERM_BYPASS_COOLDOWN);
        w.unlock(p);
        w.summon(p);
        w.drones().deactivate(p.player);
        w.summon(p);
    }

    @Test
    void rejoiningDoesNotSkipTheWait() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.drones().deactivate(p.player);
        w.leave(p);
        w.rejoin(p);
        assertEquals("summon-cooldown", w.drones().summon(p.player, "machine_gun").key());
    }

    @Test
    void aDroneThatComesBackOnItsOwnDoesNotWait() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.leave(p);
        w.rejoin(p);
        assertNotNull(w.drones().activeOf(p.player), "resume-on-join");
        long first = w.drones().activeOf(p.player).generation();
        p.at(500, 64, 500);
        w.drones().ownerMoved(p.player);
        assertNotNull(w.drones().activeOf(p.player), "it comes along");
        assertNotEquals(first, w.drones().activeOf(p.player).generation());
        assertTrue(w.drones().park(p.player).ok());
        assertTrue(w.drones().control().recall(p.player).ok());
    }

    @Test
    void losingTheDroneAtADeathStartsNoNewWait() {
        DroneWorld w = waiting(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.platform.now += 30_000;
        w.drones().ownerDied(p.player);
        w.summon(p);
    }

    @Test
    void aNegativeWaitIsReportedAndMeansNone() {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("config.yml", "summon-cooldown-seconds: 0", "summon-cooldown-seconds: -5");
        assertTrue(problems.stream().anyMatch(x -> x.contains("summon-cooldown-seconds")), problems.toString());
        assertEquals(0, w.drones().settings().players().summonCooldownSeconds());
    }
}
