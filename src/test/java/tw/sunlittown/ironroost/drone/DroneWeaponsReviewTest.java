package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Location;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Bugs found in the independent review of M08 (the drone weapons). */
class DroneWeaponsReviewTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    /**
     * Plan 5.1: a projectile never loads a chunk. One that would fly into an unloaded chunk ends there quietly (the
     * server would otherwise load the chunk, or even generate it, on the main thread to answer the wall check).
     */
    @Test
    void aShellThatFliesIntoAnUnloadedChunkEndsWithoutLoadingIt() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.mortar");
        w.unlock(p, "mortar");
        w.summon(p, "mortar");
        w.zombie(17, 64, 0);
        List<Location> asked = new ArrayList<>();
        w.platform.bodies.blocked = (a, b) -> {
            asked.add(b.clone());
            return false;
        };
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        w.platform.unloadedChunks.add("world:1:0");
        w.platform.unloadedChunks.add("world:1:-1"); // the drone hovers on either side of z 0
        asked.clear(); // the drone itself looked at its target before
        w.ticks(70);
        assertEquals(0, w.drones().projectiles().size(), "it ended at the unloaded chunk, and never went on");
        assertTrue(asked.stream().noneMatch(l -> l.getBlockX() >= 16), "nothing in the unloaded chunk was looked at");
        assertTrue(w.platform.visuals.blasts.isEmpty(), "it ends quietly");
    }
}
