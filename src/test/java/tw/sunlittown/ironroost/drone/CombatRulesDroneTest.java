package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** A level's ammo cost, the grace for a hidden target and locking onto a target. */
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
    void aLockSurvivesAWall() {
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        Zombie z = w.zombie(9, 64, 0);
        w.ticks(30);
        assertEquals("controller.locked", w.drones().control().lock(p.player, z).key());
        w.platform.behindWalls.add(z);
        w.ticks(60);
        assertSame(z, a.chosen());
    }

    /** Charges 35 for locking on with the drone of this type file. */
    private void lockCosts(String type) {
        w.edit("drones/" + type + ".yml", "\nshop:\n", "\ncosts:\n  pursue:\n    money: 35\nshop:\n");
    }

    @Test
    void aLockIsPaidOnceAndNotForATargetThatIsGone() {
        lockCosts("machine_gun");
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        Zombie gone = w.zombie(6, 64, 0);
        Zombie z = w.zombie(7, 64, 0);
        w.platform.wallet.set(p.player, 60);
        w.dead.add(gone);
        assertEquals("controller.refused", w.drones().control().lock(p.player, gone).key());
        assertNull(a.chosen());
        assertEquals(60, w.platform.wallet.balance(p.player));
        assertEquals("controller.locked", w.drones().control().lock(p.player, z).key());
        assertEquals("controller.locked", w.drones().control().lock(p.player, z).key(), "the same one again");
        assertEquals(25, w.platform.wallet.balance(p.player));
    }

    @Test
    void aStationaryDroneCanBeLockedOnButNotSentAway() {
        w.edit("drones/machine_gun.yml", "stationary: false", "stationary: true");
        Drone d = w.unlock(p);
        w.give(d, "light", 64);
        ActiveDrone a = w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        org.bukkit.Location at = a.body().location();
        assertEquals("controller.locked", w.drones().control().lock(p.player, z).key());
        w.ticks(30);
        assertEquals(0, at.distance(a.body().location()), 1e-9);
        assertEquals("controller.stationary",
                w.drones().control().send(p.player, at, new org.bukkit.util.Vector(0, 1, 0)).key());
    }

    @Test
    void aLockCountsMoreThanTheTargetSwitchesButNotThanFriendsOrThePermission() {
        w.unlock(p);
        w.summon(p);
        Mocks.TestPlayer q = w.join("Quinn").at(6, 64, 0);
        w.platform.entities.add(q.player);
        assertTrue(w.drones().orders().setTarget(p.player, null, tw.sunlittown.ironroost.target.TargetCategory.PLAYERS, false).ok());
        assertEquals("controller.locked", w.drones().control().lock(p.player, q.player).key());
        p.denied.add(DronesCore.PERM_TARGET_PLAYERS);
        assertEquals("controller.refused", w.drones().control().lock(p.player, q.player).key());
        p.denied.clear();
        assertTrue(w.core.turrets().trustEdits().add(p.player, "Quinn"));
        assertEquals("controller.refused", w.drones().control().lock(p.player, q.player).key());
    }

    @Test
    void withoutThePermissionADroneStopsShootingPlayersByItselfToo() {
        w.give(w.unlock(p), "light", 200);
        w.summon(p);
        Mocks.TestPlayer q = w.join("Quinn").at(6, 64, 0);
        w.platform.entities.add(q.player);
        assertTrue(w.drones().orders().setMode(p.player, null, AttackMode.ALERT).ok());
        assertTrue(w.drones().orders().setTarget(p.player, null, tw.sunlittown.ironroost.target.TargetCategory.PLAYERS, true).ok());
        w.ticks(60);
        int before = w.platform.droneHits.size();
        assertTrue(before > 0, "allowed so far");
        p.denied.add(DronesCore.PERM_TARGET_PLAYERS);
        w.ticks(60);
        assertEquals(before, w.platform.droneHits.size());
    }

    @Test
    void aDroneWhoseTypeWasTakenAwayStillTakesOrders() {
        Drone d = w.unlock(p);
        assertEquals(net.kyori.adventure.text.Component.text("gone"), w.drones().typeName("gone"));
        assertNotNull(w.drones().typeName(d.typeId()));
    }
}
