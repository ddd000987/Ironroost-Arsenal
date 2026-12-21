package tw.sunlittown.ironroost.gun;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G05 (user priority: players with the pack first; players without it only need to play and roughly tell what is
 * going on): with {@code guns.resource-pack.sounds: both} every gun sound that has a pack sound plays both to everyone,
 * and the pack silences the vanilla fallbacks, which are rare events; each gun type has its own vanilla base item.
 */
class PackSoundsBothTest {

    @TempDir
    Path dir;

    @Test
    void bothSoundsPlayToEveryoneByDefaultEvenWithDeliveryNone() {
        GunWorld w = PackWorld.start(dir, "delivery: none");
        assertTrue(w.guns().pack().bothSounds(), "sounds: both is the default");
        Mocks_ann ann = new Mocks_ann(w);
        w.platform.visuals.sounds.clear();
        w.guns().input(ann.p.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(w.platform.visuals.sounds.contains("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds.toString());
        assertTrue(w.platform.visuals.sounds.contains("ironroost:gun.rifle.shoot"), w.platform.visuals.sounds.toString());
    }

    /** Ann with the bundled rifle in hand. */
    static final class Mocks_ann {
        final tw.sunlittown.turrets.testkit.Mocks.TestPlayer p;

        Mocks_ann(GunWorld w) {
            p = w.join("Ann");
            w.hold(p, "rifle", 0);
        }
    }

    @Test
    void thePackSilencesExactlyTheBundledFallbacksAndAllAreRare() {
        GunWorld w = PackWorld.start(dir, "delivery: none");
        Map<String, byte[]> files = w.guns().pack().built().entries();
        byte[] mute = files.get(PackBuilder.MUTE_FILE);
        assertNotNull(mute, "assets/minecraft/sounds.json is in the pack");
        JsonObject json = JsonParser.parseString(new String(mute, StandardCharsets.UTF_8)).getAsJsonObject();
        Set<String> muted = new TreeSet<>();
        for (Map.Entry<String, JsonElement> e : json.entrySet()) {
            JsonObject ev = e.getValue().getAsJsonObject();
            assertTrue(ev.get("replace").getAsBoolean());
            assertEquals(0, ev.getAsJsonArray("sounds").size(), "replaced by no sound at all");
            muted.add("minecraft:" + e.getKey());
        }
        assertEquals(new TreeSet<>(PackBuilder.RARE_FALLBACKS), muted, "every bundled fallback, and nothing else");
        assertTrue(w.platform.warnings.stream().noneMatch(m -> m.contains("stop hearing")), w.platform.warnings.toString());
    }

    @Test
    void thePacksOwnSoundsNeverPointAtASilencedEvent() throws Exception {
        JsonObject sounds = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/resourcepack/assets/ironroost/sounds.json"))).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : sounds.entrySet()) {
            for (JsonElement s : e.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                String name = s.getAsJsonObject().get("name").getAsString();
                assertFalse(PackBuilder.RARE_FALLBACKS.contains(name), e.getKey() + " would be silenced too: " + name);
            }
        }
    }

    @Test
    void aCommonFallbackIsWarnedAbout() {
        GunWorld w = PackWorldWith.gun(dir, "loud.yml", """
                shoot:
                  mode: semi
                reload:
                  ammo: none
                effects:
                  shoot:
                    sounds: ["entity.generic.explode 1 1"]
                    pack-sounds: ["ironroost:gun.rifle.shoot 1 1"]
                """);
        assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("minecraft:entity.generic.explode")
                && m.contains("stop hearing")), w.platform.warnings.toString());
    }

    @Test
    void perPlayerSoundsSilenceNothing() {
        GunWorld w = PackWorld.start(dir, "delivery: none", "sounds: per-player");
        assertFalse(w.guns().pack().bothSounds());
        assertNull(w.guns().pack().built().entries().get(PackBuilder.MUTE_FILE));
    }

    @Test
    void eachBundledGunHasItsOwnVanillaItemAndNoneIsAFeather() {
        GunWorld w = PackWorld.start(dir, "delivery: none");
        Set<String> seen = new HashSet<>();
        for (String id : List.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg", "grenade", "rocket-launcher")) {
            String m = w.type(id).item().material();
            assertNotEquals("FEATHER", m, id);
            assertTrue(seen.add(m), id + " shares " + m + " with another gun");
        }
    }

    @Test
    void theBundledFallbackSoundsAreTheRareOnes() {
        GunWorld w = PackWorld.start(dir, "delivery: none");
        Set<String> used = GunsCore.fallbackSounds(w.guns().registry().all());
        assertEquals(new TreeSet<>(PackBuilder.RARE_FALLBACKS), used);
    }

    /** {@link PackWorld} with one extra gun file. */
    static final class PackWorldWith {
        static GunWorld gun(Path dir, String file, String text) {
            try {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  resource-pack:\n    delivery: none\n");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new GunWorld(dir, java.util.List.<String[]>of(new String[] {file, text}), true);
        }
    }
}
