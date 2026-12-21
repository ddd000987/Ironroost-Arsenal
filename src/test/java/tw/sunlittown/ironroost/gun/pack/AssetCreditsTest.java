package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G04R (plan 6.6, "素材與授權"): every file of the built-in resource pack is listed in CREDITS.md with where it came
 * from, the jar's file list matches the folder, and the pack ships no sound files of its own.
 */
class AssetCreditsTest {

    static final Path ROOT = Path.of("src/main/resources/resourcepack");

    static List<String> files() throws Exception {
        try (Stream<Path> walk = Files.walk(ROOT)) {
            return walk.filter(Files::isRegularFile).map(f -> ROOT.relativize(f).toString().replace('\\', '/'))
                    .filter(f -> !f.equals("index.txt")).sorted().toList();
        }
    }

    @Test
    void theIndexListsExactlyTheFilesInTheFolder() throws Exception {
        List<String> index = new ArrayList<>();
        for (String line : Files.readAllLines(ROOT.resolve("index.txt"))) {
            if (!line.isBlank() && !line.startsWith("#")) {
                index.add(line.trim());
            }
        }
        assertEquals(files(), index.stream().sorted().toList(), "index.txt must list every file in resourcepack/ (and nothing else)");
    }

    @Test
    void everyAssetIsInTheCredits() throws Exception {
        String credits = Files.readString(ROOT.resolve("CREDITS.md"));
        List<String> missing = new ArrayList<>();
        for (String f : files()) {
            if (!f.equals("CREDITS.md") && !credits.contains("`" + f + "`")) {
                missing.add(f);
            }
        }
        assertEquals(List.of(), missing, "add a row to resourcepack/CREDITS.md for each new file (source and license)");
        assertTrue(credits.contains("GPL-3.0"));
        assertTrue(credits.contains("Third-party files"));
    }

    @Test
    void thePackShipsNoSoundFilesAndOnlyPngTextures() throws Exception {
        for (String f : files()) {
            String lower = f.toLowerCase();
            assertFalse(lower.endsWith(".ogg") || lower.endsWith(".wav") || lower.endsWith(".mp3"),
                    f + ": 1.1.0 only points at the player's own game sounds (plan 6.6)");
            if (f.contains("/textures/")) {
                assertTrue(lower.endsWith(".png"), f);
            }
        }
    }

    @Test
    void texturesAreRealSmallPngs() throws Exception {
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        for (String f : files()) {
            if (!f.endsWith(".png")) {
                continue;
            }
            byte[] b = Files.readAllBytes(ROOT.resolve(f));
            assertArrayEquals(signature, Arrays.copyOf(b, 8), f);
            ByteBuffer header = ByteBuffer.wrap(b, 16, 8);
            int w = header.getInt();
            int h = header.getInt();
            assertTrue((w == 16 || w == 32) && w == h, f + " is " + w + "x" + h);
        }
    }

    @Test
    void soundsOnlyPointAtSoundEvents() throws Exception {
        JsonObject sounds = JsonParser.parseString(Files.readString(ROOT.resolve("assets/ironroost/sounds.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        for (var e : sounds.entrySet()) {
            for (var s : e.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                JsonObject o = s.getAsJsonObject();
                assertEquals("event", o.get("type").getAsString(), e.getKey() + " plays a vanilla sound event, no file");
                assertTrue(o.get("name").getAsString().startsWith("minecraft:"), e.getKey());
            }
        }
        for (String gun : List.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg")) {
            for (String fx : List.of("shoot", "reload-start", "reload-finish", "empty")) {
                assertTrue(sounds.has("gun." + gun + "." + fx), gun + "." + fx);
            }
        }
    }

    @Test
    void theAssetGeneratorIsInTheRepository() {
        assertTrue(Files.isRegularFile(Path.of("build-support/gun-assets/generate.py")),
                "CREDITS.md says the models and textures come from this script");
    }
}
