package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.drone.weapon.DroneShot;

import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** However a projectile ends, it is told once, so nothing that shows it is left hanging in the air. */
class DroneProjectilesTest {

    private static final Logger LOG = Logger.getLogger("test");

    private static final class Flying implements DroneShot.Projectile {
        int ticksLeft = 100;
        boolean breaks;
        int gone;

        public boolean step() {
            if (breaks) {
                throw new IllegalStateException("on purpose");
            }
            return --ticksLeft <= 0;
        }

        public Location location() {
            return null;
        }

        public void gone() {
            gone++;
        }
    }

    private final DroneProjectiles all = new DroneProjectiles();
    private final UUID drone = UUID.randomUUID();

    private Flying launch() {
        Flying f = new Flying();
        assertTrue(all.launch(drone, 1, f));
        return f;
    }

    @Test
    void itIsToldWhenItLandsOrBreaks() {
        Flying lands = launch(), breaks = launch(), flies = launch();
        lands.ticksLeft = 1;
        LOG.setUseParentHandlers(false);
        breaks.breaks = true;
        all.tick((unit, generation) -> true, LOG);
        all.tick((unit, generation) -> true, LOG);
        assertEquals(1, lands.gone);
        assertEquals(1, breaks.gone);
        assertEquals(0, flies.gone);
        assertEquals(1, all.size());
    }

    @Test
    void itIsToldWhenItsDroneIsGoneOrThePluginStops() {
        Flying moved = launch();
        all.tick((unit, generation) -> false, LOG);
        assertEquals(1, moved.gone);
        Flying forgotten = launch();
        all.forget(drone);
        assertEquals(1, forgotten.gone);
        Flying last = launch();
        all.clear();
        assertEquals(1, last.gone);
        assertEquals(0, all.size());
    }
}
