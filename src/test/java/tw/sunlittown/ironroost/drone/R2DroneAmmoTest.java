package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Overall review R2 (item and ammo duplication): the two drone ammo gaps it found. */
class R2DroneAmmoTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    @Test
    void aDroneBrokenWhileAVolleyIsInFlightFallsOnceTheVolleyIsPaid() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new AmmoAccount.Entry("light", 64, true)));
        ActiveDrone a = w.summon(p);
        PlayerDrones s = w.drones().player(p.id);
        DroneSpend spend = DroneSpend.begin(w.drones(), s, a, w.drones().stats(s, d), p.player, 3);
        assertNotNull(spend);
        assertTrue(d.ammo().busy(), "the volley's rounds are set aside");
        w.drones().destroy(s, a);
        assertSame(d, s.drone("machine_gun"), "rounds are set aside: it can't go yet");
        spend.act();
        spend.finish();
        assertFalse(d.ammo().busy());
        assertNull(s.drone("machine_gun"));
        assertEquals(63, DroneRecords.fromRecord(w.drones().loose().all().iterator().next().record).ammo().total());
    }

    @Test
    void aVolleyOfALiveDroneKeepsTheRestOfItsAmmo() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new AmmoAccount.Entry("light", 64, true)));
        ActiveDrone a = w.summon(p);
        PlayerDrones s = w.drones().player(p.id);
        DroneSpend spend = DroneSpend.begin(w.drones(), s, a, w.drones().stats(s, d), p.player, 3);
        spend.act();
        spend.finish();
        assertEquals(63, d.ammo().total());
    }

    @Test
    void loadingIsRefusedWhileTheDatabaseCanNotSaveTheDrone() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 2);
        w.core.storage().close();
        assertEquals("storage-busy", w.drones().load(p.player, null).key());
        assertEquals(0, d.ammo().total(), "nothing taken: a refused write would have lost the items");
        assertEquals(2, w.platform.carried(p.player, "IRON_NUGGET", "light"));
    }
}
