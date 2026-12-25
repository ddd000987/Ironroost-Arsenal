package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Allay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vex;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.drone.ActiveDrone;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.ironroost.gun.explode.PulseSpec;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** The EMP grenade: enemy turrets and drones lose their power for a while, a few mobs die, and nobody else is hurt. */
class EmpGrenadeTest {

    @TempDir
    Path dir;

    BlastWorld b;
    Mocks.TestPlayer bob;

    @BeforeEach
    void setUp() {
        b = new BlastWorld(dir, List.of());
        bob = b.w.join("Bob");
        bob.at(0, 64, 12);
    }

    private GunExplosions.Report pulse(Mocks.TestPlayer by, double z) {
        return GunTurretInteractionTest.blast(b, by, "emp-grenade", new Vector(0, 65.6, 0), new Vector(0.5, 64.5, z));
    }

    @Test
    void enemyTurretsLoseTheirPowerForAWhileAndKeepTheirSettings() {
        Turret near = GunTurretInteractionTest.turret(b, bob, 0, 64, 10);
        Turret off = GunTurretInteractionTest.turret(b, bob, 3, 64, 10);
        Turret far = GunTurretInteractionTest.turret(b, bob, 0, 64, 25);
        Turret own = GunTurretInteractionTest.turret(b, b.ann, -3, 64, 10);
        off.settings().setEnabled(false);
        pulse(b.ann, 8);
        assertFalse(near.running());
        assertTrue(near.settings().enabled(), "what the owner set stays");
        assertTrue(far.running(), "out of reach");
        assertTrue(own.running(), "her own is left alone");
        assertEquals(15, b.w.core.turrets().outages().secondsLeft(near));
        assertEquals(0, b.w.core.turrets().health().damageTaken(near));
        b.ticks(290);
        assertFalse(near.running());
        b.ticks(15);
        assertTrue(near.running());
        assertFalse(off.running(), "one that was off stays off");
        assertEquals(0, b.w.core.turrets().outages().secondsLeft(near));
    }

    @Test
    void withoutARestartATurretIsTurnedOffUntilItsOwnerTurnsItOn() {
        Turret t = GunTurretInteractionTest.turret(b, bob, 0, 64, 10);
        assertTrue(b.w.core.turrets().outages().shutDown(t, 0));
        assertFalse(t.settings().enabled());
        b.ticks(400);
        assertFalse(t.running());
        t.settings().setEnabled(true);
        assertTrue(t.running());
    }

    @Test
    void anEnemysDroneDropsWholeTakesNoOrdersAndComesBack() {
        DronesCore drones = b.w.core.drones();
        assertTrue(drones.unlock(bob.player, "machine_gun").ok());
        assertTrue(drones.summon(bob.player, "machine_gun").ok());
        ActiveDrone a = drones.activeOf(bob.player);
        FakePlatform.FakeBody body = (FakePlatform.FakeBody) a.body();
        LivingEntity stand = Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, 0, 0, 0, 20);
        when(stand.getUniqueId()).thenReturn(body.id);
        when(stand.getLocation()).thenAnswer(i -> body.location());
        b.w.port().entities.add(stand);
        b.w.platform.bodies.ground = from -> new Location(from.getWorld(), from.getX(), 64, from.getZ());
        assertTrue(body.location().getY() > 65);

        pulse(bob, 10);
        assertFalse(a.down(), "not his own");
        pulse(b.ann, 10);
        assertTrue(a.down());
        b.ticks(60);
        assertEquals(64.22, body.location().getY(), 1e-6, "it lies on the ground");
        assertEquals(0, a.drone().damageTaken());
        assertFalse(drones.deactivate(bob.player).ok(), "it can't be saved by putting it away");
        assertFalse(drones.park(bob.player).ok());
        assertFalse(drones.control().recall(bob.player).ok());
        assertSame(a, drones.activeOf(bob.player));
        b.ticks(300);
        assertFalse(a.down());
        assertTrue(body.location().getY() > 65, "it flies again");
        assertTrue(drones.deactivate(bob.player).ok());

        drones.summon(bob.player, "machine_gun");
        ActiveDrone again = drones.activeOf(bob.player);
        drones.outages().shutDown(((FakePlatform.FakeBody) again.body()).tag, b.ann.player, 0);
        b.ticks(1000);
        assertTrue(again.down(), "0 = until its owner comes");
        assertTrue(drones.bodyClicked(((FakePlatform.FakeBody) again.body()).tag, bob.player));
        assertFalse(again.down());
    }

    @Test
    void itKillsVexesAndAllaysWithoutANameAndHurtsNobodyElse() {
        LivingEntity vex = mob(Vex.class, EntityType.VEX, 2), allay = mob(Allay.class, EntityType.ALLAY, 4);
        LivingEntity named = mob(Allay.class, EntityType.ALLAY, 5), zombie = b.zombie(0, 64, 6);
        when(named.customName()).thenReturn(Component.text("Pip"));
        b.stoneWall(3);
        GunExplosions.Report r = pulse(b.ann, 2);
        assertEquals(Pulses.DEADLY, damage(r, vex));
        assertEquals(Pulses.DEADLY, damage(r, allay), "behind a wall, too");
        assertEquals(0, damage(r, named));
        assertEquals(0, damage(r, zombie));
    }

    @Test
    void theFileSaysWhatItDoesAndOtherBlastsHaveNoPulse() {
        PulseSpec p = GunExplosions.explosion(b.w.type("emp-grenade")).pulse();
        assertEquals(new PulseSpec(true, new PulseSpec.Outage(true, 300), new PulseSpec.Outage(true, 300), false,
                java.util.Set.of("VEX", "ALLAY"), true, 100), p);
        assertFalse(GunExplosions.explosion(b.w.type("grenade")).pulse().enabled());
    }

    private LivingEntity mob(Class<? extends LivingEntity> kind, EntityType type, double z) {
        LivingEntity e = Mocks.mob(kind, type, 0, 64, z, 20);
        b.w.port().entities.add(e);
        return e;
    }

    private static double damage(GunExplosions.Report r, LivingEntity e) {
        return r.hurt().stream().filter(h -> h.target() == e).findFirst().orElseThrow().damage();
    }
}
