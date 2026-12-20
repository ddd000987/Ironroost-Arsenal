package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Bugs found in the independent review of M08 (the nine new drone weapons). */
class DroneWeaponsReviewTest {

    @TempDir
    Path dir;

    /**
     * The original shield took its share of any entity's hit on its owner, other players' drones included (their
     * damage is dealt in their owner's name, so it is an entity's hit like any other).
     */
    @Test
    void theShieldAlsoTakesItsShareOfAHitFromAnotherPlayersDrone() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer foe = w.join("Foe");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        double after = DroneDamage.run(new DroneDamage.Source(UUID.randomUUID(), foe.id, "rocket"),
                () -> w.drones().shieldHit(p.player, foe.player, 10));
        w.drones().shieldDone(p.player, false);
        assertTrue(after >= 7 && after <= 8, "20 to 30 % taken off a drone's hit: " + after);
        assertEquals(4, d.ammo().total(), "paid once");
    }
}
