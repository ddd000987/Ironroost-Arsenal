package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A level's ammo cost, the grace for a hidden target, the pursuit fee and a shield that takes a whole hit. */
class CombatRulesDroneTest {

    @TempDir
    Path dir;
    DroneWorld w;
    Mocks.TestPlayer p;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        w = new DroneWorld(dir);
        p = w.join("Pilot");
    }

    @Test
    void aLevelMayUseMoreRoundsForEachShotAndNeverFiresWithTooFew() {
        w.edit("drones/machine_gun.yml", "        max-ammo: 160\n", "        max-ammo: 160\n        rounds-per-shot: 5\n");
        Drone d = w.unlock(p);
        d.ammo().load(java.util.List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 12, true)));
        w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(60);
        assertEquals(2, w.droneShotsAt(z), "12 rounds are two shots of 5");
        assertEquals(2, d.ammo().total(), "the rest is too little for a third");
    }

    @Test
    void anAutomaticTargetBehindAWallForAMomentStaysLocked() {
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(30);
        long shots = w.droneShotsAt(z);
        assertTrue(shots > 0);
        w.platform.behindWalls.add(z);
        w.ticks(12);
        assertEquals(shots, w.droneShotsAt(z), "never through the wall");
        assertEquals(java.util.List.of(z), w.drones().runtimes().get(d.id(), 0).lock().targets(), "still locked");
        w.platform.behindWalls.remove(z);
        w.ticks(30);
        assertTrue(w.droneShotsAt(z) > shots);
        w.platform.behindWalls.add(z);
        w.ticks(80);
        assertTrue(w.drones().runtimes().get(d.id(), 0).lock().targets().isEmpty(), "hidden too long: given up");
    }

    @Test
    void aPursuitSurvivesAMomentBehindAWall() {
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        Zombie z = w.zombie(9, 64, 0);
        w.ticks(30);
        w.platform.giveController(p.player, false);
        assertEquals("controller.pursue-on", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, true, null).key());
        w.platform.behindWalls.add(z);
        w.ticks(12);
        assertEquals(ActiveDrone.Mode.PURSUE, a.mode());
    }

    @Test
    void noPursuitFeeForATargetThatIsGone() {
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(30);
        w.platform.giveController(p.player, false);
        w.dead.add(z); // gone since the drone's last look
        assertEquals("controller.no-target", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, true, null).key());
        assertNotEquals(ActiveDrone.Mode.PURSUE, a.mode());
    }

    /** Charges 35 for pursuing with the drone of this type file, and gives the pilot 60. */
    private void pursuitCosts(String type) {
        w.edit("drones/" + type + ".yml", "\nshop:\n", "\ncosts:\n  pursue:\n    money: 35\nshop:\n");
    }

    private DronesCore.Answer pursueKey() {
        return w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, true, null);
    }

    @Test
    void aStationaryDroneNeverMovesSoPursuingCostsNothing() {
        pursuitCosts("machine_gun");
        w.edit("drones/machine_gun.yml", "stationary: false", "stationary: true");
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        w.zombie(6, 64, 0);
        w.ticks(30);
        w.platform.giveController(p.player, false);
        w.platform.wallet.set(p.player, 60);
        assertEquals("controller.cant-pursue", pursueKey().key());
        assertNotEquals(ActiveDrone.Mode.PURSUE, a.mode());
        assertEquals(60, w.platform.wallet.balance(p.player));
    }

    private Drone shield() {
        w.edit("weapons/shield_generator.yml", "  min: 0.4\n  max: 0.6", "  min: 1.0\n  max: 1.0");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        return d;
    }

    /** A damage event of 10 on the pilot: {@code absorbed} of it goes to absorption hearts, the rest to health. */
    @SuppressWarnings("deprecation")
    private EntityDamageByEntityEvent hit(Zombie from, double absorbed, double blocked) {
        EntityDamageByEntityEvent e = mock(EntityDamageByEntityEvent.class);
        double[] damage = {10};
        when(e.getEntity()).thenReturn(p.player);
        when(e.getDamager()).thenReturn(from);
        when(e.getDamage()).thenAnswer(i -> damage[0]);
        doAnswer(i -> damage[0] = i.getArgument(0)).when(e).setDamage(anyDouble());
        when(e.isApplicable(DamageModifier.ABSORPTION)).thenReturn(true);
        when(e.getDamage(DamageModifier.ABSORPTION)).thenAnswer(i -> -Math.min(absorbed, damage[0] * (1 - blocked)));
        when(e.getFinalDamage()).thenAnswer(i -> Math.max(0, damage[0] * (1 - blocked) - absorbed));
        return e;
    }

    private void deal(EntityDamageByEntityEvent e) {
        DroneListener listener = new DroneListener(w.drones(), null);
        listener.onOwnerHurt(e);
        listener.onOwnerHurtDone(e);
    }

    @Test
    void aShieldThatTakesTheWholeHitIsPaidForAndRests() {
        Drone d = shield();
        Zombie z = w.zombie(3, 64, 0);
        EntityDamageByEntityEvent e = hit(z, 0, 0);
        deal(e);
        assertEquals(0, e.getDamage(), 1e-9);
        assertEquals(4, d.ammo().total(), "paid");
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "and resting");
    }

    @Test
    void aHitThatOnlyHurtsAbsorptionHeartsIsStillAHit() {
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        deal(hit(w.zombie(3, 64, 0), 20, 0));
        assertEquals(4, d.ammo().total());
    }

    @Test
    void aHitBlockedOutrightCostsTheShieldNothing() {
        Drone d = shield();
        EntityDamageByEntityEvent e = hit(w.zombie(3, 64, 0), 0, 1);
        deal(e);
        assertEquals(5, d.ammo().total());
        assertEquals(10, e.getDamage(), 1e-9);
    }
}
