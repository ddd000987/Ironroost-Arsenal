package tw.sunlittown.ironroost;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.FakePlatform;

import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** A start that fails half way leaves nothing open or running: the plugin is disabled without ever being "running". */
class StartFailureTest {

    @TempDir
    Path dir;

    private IronroostCore failedStart(FakePlatform platform) {
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        assertThrows(IllegalStateException.class, core::start);
        return core;
    }

    @Test
    void aFailureAfterTheStorageOpenedClosesIt() {
        FakePlatform platform = new FakePlatform(dir);
        platform.refusedRepeatPeriod = 5; // the storage tick, scheduled last in the turret part
        IronroostCore core = failedStart(platform);
        assertNull(core.turrets().storage());
        assertTrue(platform.repeating.isEmpty(), "no task is left running: " + platform.repeatPeriods);
    }

    @Test
    void aFailureInTheDronePartStopsTheTurretPartToo() {
        FakePlatform platform = new FakePlatform(dir);
        platform.failDroneStart = true;
        IronroostCore core = failedStart(platform);
        assertNull(core.turrets().storage());
        assertTrue(platform.repeating.isEmpty(), "no task is left running: " + platform.repeatPeriods);
        assertFalse(core.running());
    }
}
