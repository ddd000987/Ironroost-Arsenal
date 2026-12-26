package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Drones and {@code no-use-regions.drones}, and {@code damage-scale.drones}. */
class DronePlaceAndScaleTest {

    static final String PUT_AWAY = "drones aren't allowed in this region";

    @TempDir
    Path dir;
    private int worlds;

    private static List<String> set(DroneWorld w, String path, Object value) {
        File file = w.platform.dataFolder.resolve("config.yml").toFile();
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        c.set(path, value);
        try {
            c.save(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return w.core.turrets().reload();
    }

    private DroneWorld regionWorld(int x) {
        DroneWorld w = new DroneWorld(dir);
        w.platform.regions.installed = true;
        w.platform.regions.region(x, 0, "spawn");
        set(w, "no-use-regions.drones", List.of("SPAWN"));
        return w;
    }

    @Test
    void noDroneIsBroughtOutInAListedRegion() {
        DroneWorld w = regionWorld(0);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        assertEquals("region-not-allowed", w.drones().summon(p.player, "machine_gun").key());
        p.with(DronesCore.PERM_BYPASS_REGION);
        w.summon(p);
        w.ticks(20);
        assertNotNull(w.drones().activeOf(p.player));
    }

    @Test
    void walkingOrTeleportingInPutsTheDroneAway() {
        DroneWorld w = regionWorld(5);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        p.at(5, 64, 0);
        w.ticks(10);
        assertNull(w.drones().activeOf(p.player));
        assertTrue(p.messages.stream().anyMatch(m -> m.contains(PUT_AWAY)), p.messages.toString());

        p.at(0, 64, 0);
        w.summon(p);
        p.at(5, 64, 0);
        w.drones().ownerMoved(p.player);
        assertNull(w.drones().activeOf(p.player));
    }

    @Test
    void whoFliesADroneCountsWhereTheirBodyIs() {
        DroneWorld w = regionWorld(5);
        Mocks.TestPlayer p = w.join("Pilot");
        when(p.player.isOnGround()).thenReturn(true);
        w.unlock(p);
        w.summon(p);
        w.platform.giveController(p.player, false);
        w.drones().pilots().start(p.player);
        assertTrue(w.drones().pilots().flies(p.player));
        p.at(5, 64, 0); // where the drone is
        w.ticks(10);
        assertNotNull(w.drones().activeOf(p.player));

        w.platform.regions.region(0, 0, "spawn"); // where the body was left
        w.ticks(10);
        assertNull(w.drones().activeOf(p.player));
        w.tick(); // the flight ends on the next tick after its drone is gone
        assertFalse(w.drones().pilots().flies(p.player));
    }

    @Test
    void anEmptyListOrNoWorldGuardRefusesNothing() {
        DroneWorld w = regionWorld(0);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.platform.regions.installed = false;
        assertTrue(w.core.turrets().reload().stream().anyMatch(x -> x.contains("no-use-regions.drones")));
        w.summon(p);
        w.ticks(20);
        assertNotNull(w.drones().activeOf(p.player));
    }

    /** What the machine-gun drone's first shot deals to a zombie or to a player. */
    private double shot(boolean atPlayer, double players, double mobs, String own) {
        DroneWorld w = new DroneWorld(dir.resolve("w" + worlds++));
        if (own != null) {
            try {
                Files.writeString(w.platform.dataFolder.resolve("drones/machine_gun.yml"),
                        "\ndamage-scale: " + own + "\n", StandardOpenOption.APPEND);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        set(w, "damage-scale.drones.players", players);
        set(w, "damage-scale.drones.mobs", mobs);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        LivingEntity target;
        if (atPlayer) {
            assertTrue(w.drones().orders().setTarget(p.player, "machine_gun", TargetCategory.PLAYERS, true).ok());
            Mocks.TestPlayer q = w.join("Quinn").at(6, 64, 0);
            w.platform.entities.add(q.player);
            target = q.player;
        } else {
            target = w.zombie(6, 64, 0);
        }
        w.summon(p);
        w.ticks(8);
        return w.platform.droneHits.stream().filter(h -> h.target() == target).mapToDouble(h -> h.amount())
                .findFirst().orElse(0);
    }

    @Test
    void shotsAreScaledOnceForPlayersAndMobsAndATypeCanSetItsOwn() {
        double mob = shot(false, 1, 1, null);
        double player = shot(true, 1, 1, null);
        assertTrue(mob > 0 && player > 0);
        assertEquals(mob * 2, shot(false, 0.5, 2, null), 1e-9);
        assertEquals(player * 0.5, shot(true, 0.5, 2, null), 1e-9);
        assertEquals(mob * 3, shot(false, 0.5, 2, "{mobs: 3}"), 1e-9, "the type's own file");
        assertEquals(player * 0.5, shot(true, 0.5, 2, "{mobs: 3}"), 1e-9, "what it leaves out follows config.yml");
        assertEquals(0, shot(false, 0, 0, null));
    }
}
