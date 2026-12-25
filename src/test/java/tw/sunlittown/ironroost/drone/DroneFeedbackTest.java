package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The sound and effects of a drone that is hit or destroyed (config.yml drones:, as a turret's health: block). */
class DroneFeedbackTest {

    private static final String HIT = "minecraft:block.anvil.land";
    private static final String BOOM = "minecraft:entity.generic.explode";

    @TempDir
    Path dir;

    private DroneWorld w;
    private Mocks.TestPlayer pilot;
    private Mocks.TestPlayer enemy;
    private Drone drone;
    private ActiveDrone active;

    private void setUp() {
        w = new DroneWorld(dir);
        pilot = w.join("Pilot");
        enemy = w.join("Enemy");
        drone = w.unlock(pilot);
        active = w.summon(pilot);
        quiet();
    }

    private void quiet() {
        w.platform.visuals.sounds.clear();
        w.platform.visuals.numbers.clear();
        w.platform.visuals.blasts.clear();
        w.platform.visuals.blastStyles.clear();
    }

    private DroneBodies.Tag tag() {
        return new DroneBodies.Tag(drone.id(), active.generation(), pilot.id);
    }

    private void leaveOneHealth() {
        drone.setDamageTaken(w.drones().maxHealth(w.drones().player(pilot.id), drone) - 1);
    }

    private boolean destroySeen() {
        return w.platform.visuals.blastStyles.stream()
                .anyMatch(s -> s.particle().equals("EXPLOSION") && s.sound().equals(BOOM));
    }

    @Test
    void aCountedHitSoundsAndShowsItsDamageOnce() {
        setUp();
        assertTrue(w.drones().hits().bodyHit(tag(), enemy.player, 1));
        assertEquals(List.of(HIT), w.platform.visuals.sounds);
        assertEquals(List.of("-1"), w.platform.visuals.numberTexts().stream().map(t -> t.replace(".0", "")).toList());
        assertTrue(w.platform.visuals.blasts.isEmpty());

        // inside the cooldown, and the owner's own swing: nothing
        quiet();
        assertFalse(w.drones().hits().bodyHit(tag(), enemy.player, 1));
        w.ticks(10);
        quiet();
        assertFalse(w.drones().hits().bodyHit(tag(), pilot.player, 1));
        assertTrue(w.platform.visuals.sounds.isEmpty());
        assertTrue(w.platform.visuals.numbers.isEmpty());
        w.core.stop();
    }

    @Test
    void theKillingHitAlsoShowsTheDestruction() {
        setUp();
        leaveOneHealth();
        assertTrue(w.drones().hits().bodyHit(tag(), enemy.player, 1));
        assertTrue(w.platform.visuals.sounds.contains(HIT));
        assertTrue(destroySeen());
        assertEquals(1, w.platform.visuals.blasts.size());
        assertNull(w.drones().activeOf(pilot.player));
        w.core.stop();
    }

    @Test
    void puttingADroneAwayIsNotDestroyingIt() {
        setUp();
        w.drones().retract(w.drones().player(pilot.id), null);
        assertTrue(w.platform.visuals.blasts.isEmpty());
        assertFalse(w.platform.visuals.sounds.contains(HIT));
        w.core.stop();
    }

    @Test
    void everyPartCanBeSwitchedOff() {
        setUp();
        assertEquals(List.of(), w.edit("config.yml", "  hit-sound: \"minecraft:block.anvil.land\"\n  hit-volume: 0.4\n  hit-pitch: 1.6\n  # What mobs do",
                "  hit-sound: \"\"\n  hit-volume: 0.4\n  hit-pitch: 1.6\n  # What mobs do"));
        assertEquals(List.of(), w.edit("config.yml", "    # Explosion particles and sound (no real explosion)\n    effect: true\n    sound: \"minecraft:entity.generic.explode\"\n  # Drones on the ground",
                "    # Explosion particles and sound (no real explosion)\n    effect: false\n    sound: \"minecraft:entity.generic.explode\"\n  # Drones on the ground"));
        assertEquals(List.of(), w.edit("config.yml", "drone-damage: true", "drone-damage: false"));
        active = w.drones().activeOf(pilot.player) != null ? w.drones().activeOf(pilot.player) : w.summon(pilot);
        drone = active.drone();
        leaveOneHealth();
        quiet();
        assertTrue(w.drones().hits().bodyHit(tag(), enemy.player, 1));
        assertTrue(w.platform.visuals.sounds.stream().noneMatch(s -> s.contains("anvil") || s.contains("explode")));
        assertTrue(w.platform.visuals.numbers.isEmpty());
        assertTrue(w.platform.visuals.blasts.isEmpty());
        w.core.stop();
    }

    @Test
    void anOlderConfigGetsTheNewKeys() throws Exception {
        setUp();
        Path file = w.platform.dataFolder.resolve("config.yml");
        String text = Files.readString(file);
        int from = text.indexOf("  # Sound when a hit counts");
        int to = text.indexOf("  # The drone controller");
        assertTrue(from > 0 && to > from);
        Files.writeString(file, text.substring(0, from) + text.substring(to)
                .replace("    # Damage to drones\n    drone-damage: true\n", ""));
        assertEquals(List.of(), w.core.turrets().reload());
        String added = Files.readString(file);
        for (String key : List.of("hit-sound:", "on-destroy:", "drone-damage: true")) {
            assertTrue(added.contains(key), key);
        }
        var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals(HIT, yaml.getString("drones.hit-sound"));
        assertEquals(BOOM, yaml.getString("drones.on-destroy.sound"));
        assertTrue(yaml.getBoolean("drones.on-destroy.effect"));
        w.core.stop();
    }
}
