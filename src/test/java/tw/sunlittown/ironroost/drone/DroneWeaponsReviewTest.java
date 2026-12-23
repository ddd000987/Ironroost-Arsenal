package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Location;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Bugs found in the independent review of M08 (the nine new drone weapons). */
class DroneWeaponsReviewTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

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

    /**
     * A flame jet that misses its target (it moved) must not stay in the air for 16 seconds: each drone may only
     * have a few projectiles in the air, and jets that missed would stop the flamethrower firing at all.
     */
    @Test
    void aFlamethrowerKeepsFiringAtATargetThatKeepsMovingOutOfTheWay() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "flamethrower");
        w.give(d, "fuel", 40);
        w.summon(p, "flamethrower");
        Zombie z = w.zombie(6, 64, 0);
        AtomicReference<Location> where = new AtomicReference<>(DroneWorld.at(6, 64, 0));
        when(z.getLocation()).thenAnswer(i -> where.get().clone());
        long left = d.ammo().total();
        for (int i = 0; i < 400; i++) {
            w.tick();
            if (d.ammo().total() < left) {
                // a jet just left towards where the zombie stands: it steps aside
                left = d.ammo().total();
                where.set(DroneWorld.at(6, 64, where.get().getZ() == 0 ? 4 : 0));
            }
        }
        assertEquals(0, w.droneShotsAt(z), "every jet missed");
        long launched = 40 - d.ammo().total();
        assertTrue(launched >= 14, "one jet every 25 ticks, not stuck at the limit of jets in the air: " + launched);
        assertTrue(w.drones().projectiles().size() <= 2, "jets that missed are gone: " + w.drones().projectiles().size());
    }

    /**
     * Plan 5.1: a projectile never loads a chunk. One that would fly into an unloaded chunk ends there quietly (the
     * server would otherwise load the chunk, or even generate it, on the main thread to answer the wall check).
     */
    @Test
    void aRocketThatFliesIntoAnUnloadedChunkEndsWithoutLoadingIt() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.rocket");
        w.unlock(p, "rocket");
        w.summon(p, "rocket");
        Zombie z = w.zombie(6, 64, 0);
        List<Location> asked = new ArrayList<>();
        w.platform.bodies.blocked = (a, b) -> {
            asked.add(b.clone());
            return false;
        };
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        w.dead.add(z); // it flies on along its line (no self-destruct)
        w.platform.unloadedChunks.add("world:1:0");
        w.ticks(80);
        assertEquals(0, w.drones().projectiles().size(), "it ended at the unloaded chunk, long before its 120 ticks");
        assertTrue(asked.stream().noneMatch(l -> l.getBlockX() >= 16), "nothing in the unloaded chunk was looked at");
        assertTrue(w.platform.visuals.blasts.isEmpty(), "it ends quietly");
    }

    @Test
    void aFlameJetNeverLooksIntoAnUnloadedChunkEither() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/flamethrower.yml", "  max-steps: 160", "  max-steps: 160\n  max-distance: 40");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.flamethrower");
        w.unlock(p, "flamethrower");
        w.summon(p, "flamethrower");
        Zombie z = w.zombie(6, 64, 0);
        List<Location> asked = new ArrayList<>();
        w.platform.bodies.blocked = (a, b) -> {
            asked.add(b.clone());
            return false;
        };
        AtomicReference<Location> where = new AtomicReference<>(DroneWorld.at(6, 64, 0));
        when(z.getLocation()).thenAnswer(i -> where.get().clone());
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        where.set(DroneWorld.at(6, 64, 4)); // it steps aside: the jet flies on along its line
        w.platform.unloadedChunks.add("world:1:0");
        w.ticks(100);
        assertTrue(asked.stream().noneMatch(l -> l.getBlockX() >= 16), "nothing in the unloaded chunk was looked at");
    }
}
