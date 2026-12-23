package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** A drone's rest between actions belongs to the drone, not to the body that is out: recalling it recharges nothing. */
class CooldownRecallTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private static int bolts(DroneWorld w) {
        return w.platform.visuals.lightning.size();
    }

    private static void recall(DroneWorld w, Mocks.TestPlayer p, String type) {
        assertTrue(w.drones().deactivate(p.player).ok());
        w.summon(p, type);
    }

    @Test
    void aRecalledLightningDroneStillWaitsOutItsCooldown() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "lightning");
        w.give(d, "energy", 5);
        w.summon(p, "lightning");
        w.zombie(6, 64, 0);
        w.ticks(10);
        assertEquals(1, bolts(w));
        for (int i = 0; i < 5; i++) {
            recall(w, p, "lightning");
            w.ticks(10);
        }
        assertEquals(1, bolts(w), "cooldown 100 ticks: recalling doesn't skip it");
        w.ticks(60);
        assertEquals(2, bolts(w), "and it fires again once the cooldown is over");
    }

    @Test
    void swappingToAnotherDroneAndBackKeepsTheCooldown() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "lightning");
        w.unlock(p, "laser");
        w.give(d, "energy", 5);
        w.summon(p, "lightning");
        w.zombie(6, 64, 0);
        w.ticks(10);
        w.summon(p, "laser");
        w.summon(p, "lightning");
        w.ticks(30);
        assertEquals(1, bolts(w));
    }

    @Test
    void aDroneThatFollowsItsOwnerFarAwayKeepsTheCooldown() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "lightning");
        w.give(d, "energy", 5);
        w.summon(p, "lightning");
        w.zombie(6, 64, 0);
        w.ticks(10);
        p.at(60.5, 64, 0.5);
        w.drones().ownerMoved(p.player);
        w.zombie(66, 64, 0);
        w.ticks(30);
        assertEquals(1, bolts(w));
        w.ticks(80);
        assertEquals(2, bolts(w), "the new body does shoot from there afterwards");
    }

    @Test
    void aRecalledShieldIsStillResting() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        var z = w.zombie(3, 64, 0);
        assertTrue(w.drones().shieldHit(p.player, z, 10) < 10);
        w.drones().shieldDone(p.player, false);
        recall(w, p, "shield_generator");
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "recalled: still resting");
        w.drones().shieldDone(p.player, false);
        assertEquals(4, d.ammo().total());
        w.ticks(160);
        assertTrue(w.drones().shieldHit(p.player, z, 10) < 10);
        w.drones().shieldDone(p.player, false);
    }

    @Test
    void reconnectingDoesNotRechargeTheShieldEither() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        var z = w.zombie(3, 64, 0);
        assertTrue(w.drones().shieldHit(p.player, z, 10) < 10);
        w.drones().shieldDone(p.player, false);
        w.leave(p);
        w.ticks(5);
        w.rejoin(p);
        w.ticks(5);
        if (w.drones().activeOf(p.player) == null) {
            w.summon(p, "shield_generator");
        }
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "rejoined: still resting");
        w.drones().shieldDone(p.player, false);
    }

    /** The shot's own wear destroys the drone while it is still firing; the rest after that shot counts all the same. */
    @Test
    void aDroneThatItsOwnShotWoreOutStillRestsAfterBeingRepaired() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "lightning");
        w.give(d, "energy", 5);
        ActiveDrone a = w.summon(p, "lightning");
        d.setDamageTaken(w.drones().maxHealth(w.drones().player(p.id), a.drone()) - 1);
        w.zombie(6, 64, 0);
        w.ticks(10);
        assertEquals(1, bolts(w));
        assertNull(w.drones().activeOf(p.player), "worn out by that shot");
        d.setDamageTaken(0);
        d.setUnlocked(true); // bought again
        w.give(d, "energy", 5); // a destroyed drone gave its rounds back
        w.summon(p, "lightning");
        w.ticks(30);
        assertEquals(1, bolts(w), "repaired and summoned again, still inside the 100 ticks");
        w.ticks(80);
        assertEquals(2, bolts(w), "and it fires again once the cooldown is over");
    }
}
