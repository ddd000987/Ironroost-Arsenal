package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/** A bundled gun's file gets the settings a newer version added; what the owner set or made themselves stays. */
class GunFileUpdateTest {

    @TempDir
    Path dir;

    static YamlConfiguration bundled(String file) throws Exception {
        try (InputStream in = Objects.requireNonNull(GunsCore.class.getResourceAsStream("/guns/" + file), file)) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    @Test
    void theBundledFilesAreUpToDate() throws Exception {
        for (String file : GunsCore.BUNDLED_GUNS) {
            List<String> problems = new ArrayList<>();
            assertFalse(GunFiles.upgrade(file, bundled(file), bundled(file), problems), file);
            assertEquals(List.of(), problems, file);
        }
    }

    @Test
    void missingSettingsAreAddedWithTheirCommentsAndTheOwnersValuesStay() throws Exception {
        YamlConfiguration mine = bundled("rifle.yml");
        mine.set("item.material", "BLAZE_ROD");
        mine.set("effects.reload-start", null);
        assertTrue(GunFiles.upgrade("rifle.yml", mine, bundled("rifle.yml"), new ArrayList<>()));
        assertEquals("BLAZE_ROD", mine.getString("item.material"));
        assertEquals(bundled("rifle.yml").getStringList("effects.reload-start.sounds"), mine.getStringList("effects.reload-start.sounds"));
        assertFalse(GunFiles.upgrade("rifle.yml", mine, bundled("rifle.yml"), new ArrayList<>()), "nothing more the second time");
    }

    @Test
    void theOwnersOwnGunFileOnlyGetsItsVersion() throws Exception {
        YamlConfiguration own = yaml("item:\n  material: feather\n");
        assertTrue(GunFiles.upgrade("own.yml", own, null, new ArrayList<>()));
        assertEquals(java.util.Set.of("item", GunFiles.KEY), own.getKeys(false));
        assertEquals(GunFiles.CURRENT, own.getInt(GunFiles.KEY));
    }

    @Test
    void aNewerOrBrokenVersionIsReported() throws Exception {
        List<String> problems = new ArrayList<>();
        YamlConfiguration newer = yaml("config-version: 99\n");
        assertFalse(GunFiles.upgrade("own.yml", newer, null, problems));
        assertTrue(problems.getFirst().contains("newer Ironroost-Arsenal"), problems.toString());
        assertEquals(99, newer.getInt(GunFiles.KEY), "not lowered");
        problems.clear();
        YamlConfiguration broken = yaml("config-version: latest\n");
        assertTrue(GunFiles.upgrade("own.yml", broken, null, problems));
        assertEquals(1, problems.size(), problems.toString());
        assertEquals(GunFiles.CURRENT, broken.getInt(GunFiles.KEY));
    }

    @Test
    void whatWasAddedIsSaved() throws Exception {
        String text = bundled("rifle.yml").saveToString().replaceFirst("(?m)^config-version: \\d+\n", "");
        GunWorld w = PackSoundsTest.PackWorldWith.gun(dir, "rifle.yml", text);
        assertNotNull(w.type("rifle"));
        assertTrue(Files.readString(dir.resolve("guns/rifle.yml")).contains("config-version: " + GunFiles.CURRENT));
    }
}
