package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Low-health sparse smoke upkeep cue and destruction spark accent for drones. */
class DroneDamageVisualsTest {

    @TempDir
    Path dir;

    @Test
    void lowHealthSmokeEmitsOnlyBelowQuarterHealthOnUpkeep() {
        DroneWorld w = new DroneWorld(dir);
        try {
            Mocks.TestPlayer pilot = w.join("Pilot");
            Drone drone = w.unlock(pilot);
            w.summon(pilot);
            PlayerDrones session = w.drones().player(pilot.id);
            double max = w.drones().maxHealth(session, drone);

            // Full health: no smoke
            w.platform.visuals.particles.clear();
            w.tick();
            assertFalse(w.platform.visuals.particles.contains(DroneUpkeep.LOW_HEALTH_SMOKE_PARTICLE));

            // Exactly 25% health: not below threshold, no smoke
            drone.setDamageTaken(max * 0.75);
            w.platform.visuals.particles.clear();
            w.tick();
            assertFalse(w.platform.visuals.particles.contains(DroneUpkeep.LOW_HEALTH_SMOKE_PARTICLE));

            // Strictly below 25% health: emits sparse smoke cue once per upkeep
            drone.setDamageTaken(max * 0.75 + 1.0);
            w.platform.visuals.particles.clear();
            w.tick();
            long smokeCount = w.platform.visuals.particles.stream()
                    .filter(DroneUpkeep.LOW_HEALTH_SMOKE_PARTICLE::equals)
                    .count();
            assertEquals(1, smokeCount);

            // Retracted drone (even while damaged): no smoke
            w.drones().retract(session, null);
            w.platform.visuals.particles.clear();
            w.tick();
            assertFalse(w.platform.visuals.particles.contains(DroneUpkeep.LOW_HEALTH_SMOKE_PARTICLE));
        } finally {
            w.core.stop();
        }
    }

    @Test
    void destroyEmitsCompactSparkOnlyWhenDestroyEffectEnabled() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        try {
            Mocks.TestPlayer pilot = w.join("Pilot");
            Mocks.TestPlayer enemy = w.join("Enemy");
            Drone drone = w.unlock(pilot);
            ActiveDrone active = w.summon(pilot);
            PlayerDrones session = w.drones().player(pilot.id);

            // Putting a drone away is not destruction: no blast or spark
            w.platform.visuals.blasts.clear();
            w.platform.visuals.particles.clear();
            w.drones().retract(session, null);
            assertTrue(w.platform.visuals.blasts.isEmpty());
            assertFalse(w.platform.visuals.particles.contains(DroneHits.DESTROY_SPARK_PARTICLE));

            // Default destroy effect enabled: emits blast and compact spark
            active = w.summon(pilot);
            drone.setDamageTaken(w.drones().maxHealth(session, drone) - 1.0);
            w.platform.visuals.blasts.clear();
            w.platform.visuals.particles.clear();
            assertTrue(w.drones().hits().bodyHit(new DroneBodies.Tag(drone.id(), active.generation(), pilot.id), enemy.player, 1));
            assertEquals(1, w.platform.visuals.blasts.size());
            assertEquals(1, w.platform.visuals.particles.stream()
                    .filter(DroneHits.DESTROY_SPARK_PARTICLE::equals)
                    .count());

            // Disable destroy effect: neither blast nor spark is emitted
            var file = w.platform.dataFolder.resolve("config.yml").toFile();
            var settings = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
            settings.set("drones.on-destroy.effect", false);
            settings.save(file);
            assertEquals(List.of(), w.core.turrets().reload());
            w.drones().unlock(pilot.player, "machine_gun");
            active = w.summon(pilot);
            drone = active.drone();
            drone.setDamageTaken(w.drones().maxHealth(session, drone) - 1.0);
            w.platform.visuals.blasts.clear();
            w.platform.visuals.particles.clear();
            assertTrue(w.drones().hits().bodyHit(new DroneBodies.Tag(drone.id(), active.generation(), pilot.id), enemy.player, 1));
            assertTrue(w.platform.visuals.blasts.isEmpty());
            assertFalse(w.platform.visuals.particles.contains(DroneHits.DESTROY_SPARK_PARTICLE));
        } finally {
            w.core.stop();
        }
    }
}
