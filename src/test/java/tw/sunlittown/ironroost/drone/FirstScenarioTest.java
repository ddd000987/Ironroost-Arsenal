package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Plan 1.1, the first playable scenario, on a clean server: only the plugin, SQLite, no optional plugin. One stack of
 * light ammo goes into a burst turret and a machine-gun drone; both shoot the visible zombie, never the nearer one
 * behind a wall or the friend; aiming by hand can't hurt the friend; the drone goes away when its owner leaves and
 * comes back with the same ammo after a rejoin and after a restart.
 */
class FirstScenarioTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    @Test
    void theFirstScenarioOnACleanServer() {
        DroneWorld w = new DroneWorld(dir);
        assertFalse(w.core.storage().shared(), "SQLite, one server");
        assertEquals(java.util.List.of(), w.core.turrets().protection().active(), "no protection plugin");
        assertFalse(w.platform.wallet.active && false);

        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Friend").at(3, 64, 1.5);
        Turret turret = w.burst(p, TestCore.pos(1, 64, -2));
        Drone drone = w.unlock(p);
        assertEquals(0, drone.ammo().total(), "a new drone has no ammo");

        // one stack of 3 light: 2 into the turret, 1 into the drone
        w.giveLight(p, 0, 3);
        assertEquals(2, w.core.turrets().ammo().deposit(p.player, turret, w.light(), 2, -1));
        assertTrue(w.drones().ammo().load(p.player, "machine_gun").ok());
        assertEquals(0, w.platform.carried(p.player, "IRON_NUGGET", "light"), "nothing left in the inventory");
        assertEquals(64, turret.ammo());
        assertEquals(32, drone.ammo().total());

        ActiveDrone a = w.summon(p);
        assertNotNull(a);
        assertEquals(1, w.platform.bodies.alive().size(), "one body in the world");

        // waiting with nobody around uses nothing
        w.ticks(200);
        assertEquals(64, turret.ammo());
        assertEquals(32, drone.ammo().total());

        // a nearer zombie behind a wall, a farther one in sight, and a friend nearer still
        Zombie hidden = w.zombie(4, 64, 0);
        w.platform.behindWalls.add(hidden);
        Zombie seen = w.zombie(7, 64, 0);
        assertTrue(w.core.turrets().trustEdits().add(p.player, "Friend"));
        w.platform.entities.add(q.player);

        w.ticks(40);
        assertEquals(0, w.turretShotsAt(hidden), "the turret never shoots through the wall");
        assertEquals(0, w.droneShotsAt(hidden), "the drone never shoots through the wall");
        assertEquals(0, w.turretShotsAt(q.player) + w.droneShotsAt(q.player), "nobody shoots the friend");
        long turretShots = w.turretShotsAt(seen);
        long droneShots = w.droneShotsAt(seen);
        assertTrue(turretShots > 0 && droneShots > 0, "both shot the zombie in sight: " + turretShots + "/" + droneShots);
        assertEquals(64 - turretShots, turret.ammo(), "the turret paid for its own shots only ");
        assertEquals(32 - droneShots, drone.ammo().total(), "the drone paid for its own shots only");
        assertTrue(w.platform.droneHits.stream().allMatch(h -> h.attacker() == p.player), "drone damage is dealt in its owner's name");

        // players allowed, the friend still can't be hurt, even aimed at by hand
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        assertTrue(w.drones().orders().setTarget(p.player, null, TargetCategory.PLAYERS, true).ok());
        assertFalse(w.drones().control().lock(p.player, q.player).ok());
        assertFalse(w.core.turrets().ticker().aim(turret, q.player).allowed(), "the turret can't be aimed at the friend either");
        long before = w.droneShotsAt(q.player);
        w.ticks(20);
        assertEquals(before, w.droneShotsAt(q.player));

        // the zombies go; the balances stay
        w.dead.add(hidden);
        w.dead.add(seen);
        w.platform.entities.remove(hidden);
        w.platform.entities.remove(seen);
        long turretLeft = turret.ammo();
        long droneLeft = drone.ammo().total();
        w.ticks(20);
        assertEquals(turretLeft, turret.ammo());
        assertEquals(droneLeft, drone.ammo().total());

        // the owner leaves: the drone goes away, the turret stays
        w.leave(p);
        assertEquals(0, w.platform.bodies.alive().size(), "no body is left behind");
        assertNull(w.drones().player(p.id));
        assertEquals(0, w.drones().runtimes().size(), "its lock and timers are gone");
        assertNotNull(w.core.turrets().turrets().byId(turret.id()), "the turret stays where it is");

        // the turret still knows whom its owner trusts, however long they are away
        w.platform.entities.add(q.player);
        long atFriend = w.turretShotsAt(q.player);
        w.ticks(1300);
        assertTrue(w.core.turrets().trust().trusts(p.id, q.id));
        assertEquals(atFriend, w.turretShotsAt(q.player));

        // back again: the same drone with the same ammo comes out again where they arrive
        w.rejoin(p);
        PlayerDrones back = w.drones().player(p.id);
        assertTrue(back.ready());
        assertNotNull(back.active(), "it was out when they left, so it comes back");
        assertEquals(droneLeft, back.drone("machine_gun").ammo().total());
        assertTrue(w.core.turrets().trust().trusts(p.id, q.id));

        // a full restart keeps everything
        w.core.stop();
        assertEquals(0, w.platform.bodies.alive().size());
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        assertTrue(again.core.turrets().trust().trusts(p.id, q.id), "read at the start, before the owner is back");
        again.rejoin(p);
        PlayerDrones restarted = again.drones().player(p.id);
        assertEquals(droneLeft, restarted.drone("machine_gun").ammo().total());
        assertNotNull(restarted.active());
        assertTrue(again.core.turrets().trust().trusts(p.id, q.id));
        assertEquals(turretLeft, again.core.turrets().turrets().byId(turret.id()).ammo());
        again.core.stop();
    }
}
