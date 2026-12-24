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

    /** A server whose machine-gun drone rests 100 ticks after each shot. */
    private DroneWorld slowGun() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/machine_gun.yml", "\ncooldown-ticks: 4\n", "\ncooldown-ticks: 100\n");
        return w;
    }

    private static int shots(DroneWorld w) {
        return w.platform.droneHits.size();
    }

    private static void recall(DroneWorld w, Mocks.TestPlayer p, String type) {
        assertTrue(w.drones().deactivate(p.player).ok());
        w.summon(p, type);
    }

    /** A zombie hits the player, and a shield drone has time to come. */
    private static void hit(DroneWorld w, Mocks.TestPlayer p) {
        var z = w.zombie(3, 64, 0);
        w.drones().shields().struck(p.player, z, z.getLocation(), 2);
        w.ticks(5);
    }

    @Test
    void aRecalledDroneStillWaitsOutItsCooldown() {
        DroneWorld w = slowGun();
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "machine_gun");
        w.give(d, "light", 1);
        w.summon(p, "machine_gun");
        w.zombie(6, 64, 0);
        w.ticks(10);
        assertEquals(1, shots(w));
        for (int i = 0; i < 5; i++) {
            recall(w, p, "machine_gun");
            w.ticks(10);
        }
        assertEquals(1, shots(w), "cooldown 100 ticks: recalling doesn't skip it");
        w.ticks(60);
        assertEquals(2, shots(w), "and it fires again once the cooldown is over");
    }

    @Test
    void swappingToAnotherDroneAndBackKeepsTheCooldown() {
        DroneWorld w = slowGun();
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "machine_gun");
        w.unlock(p, "laser");
        w.give(d, "light", 1);
        w.summon(p, "machine_gun");
        w.zombie(6, 64, 0);
        w.ticks(10);
        w.summon(p, "laser");
        w.summon(p, "machine_gun");
        w.ticks(30);
        assertEquals(1, shots(w));
    }

    @Test
    void aDroneThatFollowsItsOwnerFarAwayKeepsTheCooldown() {
        DroneWorld w = slowGun();
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "machine_gun");
        w.give(d, "light", 1);
        w.summon(p, "machine_gun");
        w.zombie(6, 64, 0);
        w.ticks(10);
        p.at(60.5, 64, 0.5);
        w.drones().ownerMoved(p.player);
        w.zombie(66, 64, 0);
        w.ticks(30);
        assertEquals(1, shots(w));
        w.ticks(80);
        assertEquals(2, shots(w), "the new body does shoot from there afterwards");
    }

    @Test
    void aRecalledShieldIsStillResting() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        w.platform.entities.add(p.player);
        hit(w, p);
        assertEquals(4, d.ammo().total(), "a shield");
        recall(w, p, "shield_generator");
        hit(w, p);
        assertEquals(4, d.ammo().total(), "recalled: still resting");
        w.ticks(100); // that shield is over, too
        hit(w, p);
        assertEquals(3, d.ammo().total());
    }

    @Test
    void reconnectingDoesNotRechargeTheShieldEither() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        w.edit("weapons/shield_generator.yml", "cooldown-ticks: 50", "cooldown-ticks: 300");
        w.platform.entities.add(p.player);
        hit(w, p);
        assertEquals(4, d.ammo().total(), "a shield");
        w.leave(p);
        w.ticks(5);
        w.rejoin(p);
        w.ticks(5);
        if (w.drones().activeOf(p.player) == null) {
            w.summon(p, "shield_generator");
        }
        w.ticks(100);
        hit(w, p);
        assertEquals(4, w.drones().player(p.id).drone("shield_generator").ammo().total(), "rejoined: still resting");
    }

}
