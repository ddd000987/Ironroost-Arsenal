package tw.sunlittown.ironroost.drone;

import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The hum of the rotors: only for the pilot of a drone, in pieces and as one long sound. */
class RotorHumTest {

    @TempDir
    Path dir;

    DroneWorld w;
    Mocks.TestPlayer ann;
    PackSoundRouter router;

    @BeforeEach
    void setUp() {
        w = new DroneWorld(dir);
        ann = w.join("Ann");
        router = mock(PackSoundRouter.class);
        when(router.hasPack(any())).thenReturn(true);
        w.drones().rotors().router(router);
        w.unlock(ann);
        when(ann.player.isOnGround()).thenReturn(true);
        w.platform.giveController(ann.player, false);
        w.summon(ann);
    }

    private void fly() {
        assertEquals("pilot.started", w.drones().pilots().start(ann.player).key());
    }

    /** The pitches of the pieces heard so far. */
    private List<Float> pieces() {
        ArgumentCaptor<Float> pitch = ArgumentCaptor.forClass(Float.class);
        verify(ann.player, atLeast(0)).playSound(eq((Entity) ann.player), eq(RotorHum.SOUND), eq(SoundCategory.NEUTRAL), anyFloat(), pitch.capture());
        return pitch.getAllValues();
    }

    /** How often a long hum was started. */
    private int hums(String sound, float volume, float pitch) {
        ArgumentCaptor<Float> all = ArgumentCaptor.forClass(Float.class);
        verify(ann.player, atLeast(0)).playSound(eq((Entity) ann.player), eq(sound), eq(SoundCategory.NEUTRAL), all.capture(), all.capture());
        for (int i = 0; i < all.getAllValues().size(); i += 2) {
            assertEquals(volume, all.getAllValues().get(i), 1e-6f);
            assertEquals(pitch, all.getAllValues().get(i + 1), 1e-6f);
        }
        return all.getAllValues().size() / 2;
    }

    @Test
    void theLongHumStartsAgainBeforeItEndsAndStopsWithTheFlight() {
        fly();
        w.ticks(3 * RotorHum.LONG_TICKS);
        assertEquals(3, hums(RotorHum.LONG, 1, 1));
        assertEquals(0, hums(RotorHum.PLAIN, 0, 0), "that is for players without the pack");
        w.drones().pilots().stop(ann.player, "ended");
        verify(ann.player).stopSound(RotorHum.LONG, SoundCategory.NEUTRAL);
        w.ticks(100);
        assertEquals(3, hums(RotorHum.LONG, 1, 1));
    }

    @Test
    void withoutThePackThePilotHearsABeaconsHum() {
        when(router.hasPack(ann.player)).thenReturn(false);
        fly();
        w.ticks(2 * RotorHum.LONG_TICKS);
        assertEquals(2, hums(RotorHum.PLAIN, 0.55f, 1.35f));
        assertEquals(0, hums(RotorHum.LONG, 0, 0));
        w.drones().pilots().stop(ann.player, "ended");
        verify(ann.player).stopSound(RotorHum.PLAIN, SoundCategory.NEUTRAL);
    }

    /** Else a pilot would hear both hums at once. */
    @Test
    void eachPackLeavesOneOfTheTwoSilent() throws java.io.IOException {
        for (String pack : List.of("resourcepack", "resourcepack-vanilla")) {
            var sounds = com.google.gson.JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources", pack, "assets/ironroost/sounds.json"))).getAsJsonObject();
            boolean pieces = pack.equals("resourcepack");
            assertEquals(pieces, loud(sounds, "rotor.pilot"), pack);
            assertEquals(!pieces, loud(sounds, "rotor.hum"), pack);
        }
    }

    private static boolean loud(com.google.gson.JsonObject sounds, String event) {
        return sounds.getAsJsonObject(event).getAsJsonArray("sounds").get(0).getAsJsonObject().get("volume").getAsDouble() > 0.01;
    }

    @Test
    void onlyThePilotHearsIt() {
        Mocks.TestPlayer bob = w.join("Bob");
        w.ticks(100);
        assertEquals(List.of(), pieces(), "a drone beside its owner is silent");
        fly();
        w.ticks(5 * RotorHum.PIECE_TICKS);
        assertEquals(5, pieces().size());
        verify(bob.player, never()).playSound(any(Entity.class), anyString(), any(SoundCategory.class), anyFloat(), anyFloat());
        w.drones().pilots().stop(ann.player, "ended");
        verify(ann.player).stopSound(RotorHum.SOUND, SoundCategory.NEUTRAL);
        w.ticks(100);
        assertEquals(5, pieces().size());
    }

    @Test
    void itRisesAndFallsWithTheFlightAtOnce() {
        fly();
        w.ticks(16);
        assertEquals(1f, pieces().getLast(), 0.01f);
        w.platform.seats.keys = new DroneSeats.Keys(true, false, false, false, false, false);
        w.ticks(16);
        float flying = pieces().getLast();
        assertTrue(flying > 1.1f, "" + flying);
        w.platform.seats.keys = DroneSeats.Keys.NONE;
        w.ticks(20);
        assertTrue(pieces().getLast() < 1.03f, "" + pieces().getLast());
    }

    @Test
    void onlyWithThePackAndIfTheServerWantsIt() {
        when(router.hasPack(ann.player)).thenReturn(false);
        fly();
        w.ticks(40);
        assertEquals(0, pieces().size());
        when(router.hasPack(ann.player)).thenReturn(true);
        w.ticks(16);
        int had = pieces().size();
        assertTrue(had > 0);
        w.edit("config.yml", "  rotors:\n    enabled: true", "  rotors:\n    enabled: false");
        w.ticks(40);
        assertEquals(had, pieces().size());
        assertEquals(1, hums(RotorHum.LONG, 1, 1), "none after it was switched off");
    }

    @Test
    void bothPacksHaveEverySoundOfTheMenusControllerAndRotors() throws java.io.IOException {
        for (String pack : List.of("resourcepack", "resourcepack-vanilla")) {
            String sounds = Files.readString(Path.of("src/main/resources", pack, "assets/ironroost/sounds.json"));
            for (String event : List.of("menu.open", "menu.close", "menu.click", "menu.back", "menu.on", "menu.off", "menu.refused", "menu.purchase",
                    "controller.mark", "controller.recall", "controller.lock", "controller.return",
                    "controller.refused", "drone.out", "drone.away", "rotor.pilot", "rotor.hum")) {
                assertTrue(sounds.contains('"' + event + '"'), pack + ": " + event);
            }
        }
    }
}
