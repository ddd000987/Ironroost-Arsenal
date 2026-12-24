package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.papi.IronroostExpansion;
import tw.sunlittown.ironroost.papi.PlaceholderValues;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** M09: the PlaceholderAPI placeholders, read from memory. */
class PlaceholderTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    @Test
    void dronePlaceholdersFollowTheDroneThatIsOut() {
        DroneWorld w = new DroneWorld(dir);
        PlaceholderValues v = new PlaceholderValues(w.core);
        Mocks.TestPlayer p = w.join("Pilot");
        assertEquals("", v.value(p.id, "drone"));
        assertEquals("0", v.value(p.id, "drones_unlocked"));
        assertEquals("default", v.value(p.id, "drone_group"));
        assertEquals("0", v.value(p.id, "turrets"));
        Drone d = w.unlock(p);
        w.give(d, "light", 1);
        w.summon(p);
        d.setDamageTaken(10.5);
        assertEquals("machine_gun", v.value(p.id, "DRONE"));
        assertEquals("1", v.value(p.id, "drone_level"));
        assertEquals("3", v.value(p.id, "drone_max_level"));
        assertEquals("29.5", v.value(p.id, "drone_health"));
        assertEquals("40", v.value(p.id, "drone_health_max"));
        assertEquals("74", v.value(p.id, "drone_health_percent"));
        assertEquals("32", v.value(p.id, "drone_ammo"));
        assertEquals("160", v.value(p.id, "drone_ammo_max"));
        assertEquals("20", v.value(p.id, "drone_ammo_percent"));
        assertEquals("follow", v.value(p.id, "drone_mode"));
        assertFalse(v.value(p.id, "drone_name").isBlank());
        assertEquals("1", v.value(p.id, "drones_unlocked"));
        assertNull(v.value(p.id, "dance"), "not ours: PlaceholderAPI leaves the text as it is");
        assertEquals("", v.value(UUID.randomUUID(), "drone"), "nobody loaded");
    }

    @Test
    void theExpansionAnswersForPlaceholderApi() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        IronroostExpansion e = new IronroostExpansion(new PlaceholderValues(w.core), "0.9.0");
        assertEquals("ironroostarsenal", e.getIdentifier());
        assertTrue(e.persist());
        assertTrue(e.getPlaceholders().contains("%ironroostarsenal_drone_health%"));
        OfflinePlayer op = mock(OfflinePlayer.class);
        when(op.getUniqueId()).thenReturn(p.id);
        assertEquals("machine_gun", e.onRequest(op, "drone"));
        assertNull(e.onRequest(null, "drone"));
    }
}
