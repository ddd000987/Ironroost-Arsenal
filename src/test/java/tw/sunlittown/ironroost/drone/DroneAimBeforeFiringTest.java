package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.turrets.testkit.LegacyAmmo;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** A drone holds its fire until it faces its target. */
class DroneAimBeforeFiringTest {

    @TempDir
    Path dir;
    DroneWorld w;
    Drone d;
    ActiveDrone a;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        w = new DroneWorld(dir);
        w.platform.bodies.turnFirst = true;
        Mocks.TestPlayer p = w.join("Pilot");
        d = w.unlock(p);
        w.give(d, "light", 160);
        a = w.summon(p);
        w.ticks(20);
    }

    /** A zombie this many degrees to the right of where the drone looks. */
    private Zombie zombie(double degrees, double away) {
        Zombie z = w.zombie(0, 64, 0);
        stand(z, a.body().location().getYaw() + degrees, away);
        return z;
    }

    private void stand(Zombie z, double yaw, double away) {
        Location at = a.body().location();
        double r = Math.toRadians(yaw);
        Location to = new Location(at.getWorld(), at.getX() - Math.sin(r) * away, at.getY(), at.getZ() + Math.cos(r) * away);
        when(z.getLocation()).thenAnswer(i -> to.clone());
    }

    @Test
    void itTurnsRoundFirstAndPaysNothingMeanwhile() {
        long ammo = d.ammo().total();
        Zombie z = zombie(180, 6);
        int waited = 0;
        while (w.droneShotsAt(z) == 0 && waited++ < 40) {
            assertEquals(ammo, d.ammo().total());
            w.tick();
        }
        assertTrue(waited >= 6 && waited <= 25, "waited " + waited);
        assertTrue(a.body().off(Aim.point(z)) <= 10, "off by " + a.body().off(Aim.point(z)));
        w.ticks(40);
        assertTrue(w.droneShotsAt(z) > 1);
    }

    @Test
    void aTargetRunningAroundItIsStillShot() {
        Zombie z = zombie(0, 5);
        double yaw = a.body().location().getYaw();
        w.ticks(20);
        long before = w.droneShotsAt(z);
        assertTrue(before > 0);
        for (int i = 1; i <= 100; i++) {
            stand(z, yaw + 6 * i, 5);
            w.tick();
        }
        int cooldown = w.drones().stats(w.drones().player(w.platform.players.keySet().iterator().next()), d).cooldownTicks();
        assertTrue(w.droneShotsAt(z) - before >= 100 / cooldown * 0.8, "shots " + (w.droneShotsAt(z) - before));
    }

    @Test
    void ofTwoTargetsItTurnsToTheOneItCanShoot() {
        Zombie hidden = zombie(0, 5);
        w.ticks(10);
        w.platform.behindWalls.add(hidden);
        Zombie other = zombie(150, 6);
        w.ticks(60);
        assertTrue(w.droneShotsAt(other) > 0);
    }
}
