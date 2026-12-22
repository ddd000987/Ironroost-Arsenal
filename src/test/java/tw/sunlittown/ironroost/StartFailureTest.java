package tw.sunlittown.ironroost;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;
import tw.sunlittown.turrets.testkit.FakePlatform;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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

    /** A port that is free right now. */
    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void thePackWebServerAndThePacketListenerAreClosedToo() throws IOException {
        Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  resource-pack:\n    delivery: self-host\n"
                + "    self-host:\n      port: " + freePort() + "\n");
        FakePlatform platform = new FakePlatform(dir);
        platform.opensPorts = true;
        platform.guns.packetEvents = true;
        platform.refusedRepeatPeriod = 5; // fails after the files were read, so the web server is already listening
        AtomicInteger served = new AtomicInteger(-2);
        AtomicReference<ZoomMethod> zoom = new AtomicReference<>();
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        platform.onRefusedRepeat = () -> {
            served.set(core.guns().pack().servingPort());
            zoom.set(platform.guns.zoomMethod);
        };
        assertThrows(IllegalStateException.class, core::start);
        assertTrue(served.get() > 0, "the web server was listening when the start failed");
        assertEquals(ZoomMethod.PACKETEVENTS, zoom.get(), "and the zoom was hooked into PacketEvents");
        assertEquals(-1, core.guns().pack().servingPort(), "the web server is closed");
        assertEquals(ZoomMethod.ATTRIBUTE, platform.guns.zoomMethod, "the PacketEvents listener is taken off");
    }
}
