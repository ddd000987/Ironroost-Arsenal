package tw.sunlittown.ironroost;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.FakePlatform;

import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

class IronroostCoreTest {

    @TempDir
    Path dir;

    @Test
    void startingAndStoppingTwiceLeavesNoRepeatingTasksBehind() {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        for (int round = 0; round < 2; round++) {
            core.start();
            assertTrue(core.running());
            int whileRunning = platform.repeating.size();
            assertTrue(whileRunning >= 2, "the clock and the turret loop run: " + whileRunning);
            core.start();
            assertEquals(whileRunning, platform.repeating.size(), "starting again while running adds nothing");
            core.stop();
            assertFalse(core.running());
            assertEquals(List.of(), platform.repeating, "round " + round + ": every task stopped");
            core.stop();
        }
    }

    @Test
    void theClockMovesOneTickPerServerTick() {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        assertEquals(0, core.clock().now());
        platform.runRepeating();
        platform.runRepeating();
        assertEquals(2, core.clock().now());
        core.clock().advance(10);
        assertEquals(12, core.clock().now());
        assertThrows(IllegalArgumentException.class, () -> core.clock().advance(-1));
        core.stop();
    }

    @Test
    void theClockKeepsCountingAcrossARestartOfTheSameCore() {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        platform.runRepeating();
        core.stop();
        core.start();
        platform.runRepeating();
        assertEquals(2, core.clock().now(), "the clock never goes back");
        core.stop();
    }

    @Test
    void thePluginsIronroostReplacesAreFound() {
        assertEquals(List.of(), IronroostCore.replacedPluginsAmong(List.of("Vault", "Towny", "Ironroost-Arsenal")));
        assertEquals(List.of("BattleDrones", "SunlitTurrets"),
                IronroostCore.replacedPluginsAmong(List.of("SunlitTurrets", "Vault", "BattleDrones")));
        assertEquals(List.of("battledrones"), IronroostCore.replacedPluginsAmong(List.of("battledrones")));
    }
}
