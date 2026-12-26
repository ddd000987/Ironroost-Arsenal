package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An update brings new settings and texts: they are added to the owner's config.yml and language files with their
 * explanations, and everything the owner has stays. The older file is played by the bundled one without a whole block.
 */
class SettingsUpdateTest {

    @TempDir
    Path dir;

    static YamlConfiguration resource(String path) throws Exception {
        try (InputStream in = SettingsUpdateTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return y;
        }
    }

    private YamlConfiguration onDisk(String file) {
        return YamlConfiguration.loadConfiguration(dir.resolve(file).toFile());
    }

    @Test
    void aNewBlockOfSettingsIsAddedWithItsExplanation() throws Exception {
        YamlConfiguration older = resource("config.yml");
        older.set("guns", null);
        older.set("scan-interval-ticks", 9);
        Files.writeString(dir.resolve("config.yml"), older.saveToString());
        GunWorld w = new GunWorld(dir, List.of(), true);
        assertEquals(List.of(), w.core.turrets().reloadErrors());

        YamlConfiguration config = onDisk("config.yml");
        YamlConfiguration bundled = resource("config.yml");
        for (String key : bundled.getKeys(true)) {
            assertTrue(config.contains(key, true), "config.yml: " + key);
        }
        assertEquals(9, config.getInt("scan-interval-ticks"), "the owner's value");
        for (String section : List.of("guns", "guns.damage", "guns.repair", "guns.dual-wield", "guns.resource-pack")) {
            assertFalse(bundled.getComments(section).isEmpty(), "the bundled file explains " + section);
            assertEquals(bundled.getComments(section), config.getComments(section), section + "'s explanation");
        }
        assertEquals(bundled.getComments("drones"), config.getComments("drones"), "the other sections keep theirs");
    }

    @Test
    void newTextsAreAddedToTheLanguageFilesAndTheOwnersStay() throws Exception {
        for (String lang : List.of("en_us", "zh_tw")) {
            YamlConfiguration older = resource("lang/" + lang + ".yml");
            older.set("gun", null);
            older.set("command.unknown", "my own text");
            Files.createDirectories(dir.resolve("lang"));
            Files.writeString(dir.resolve("lang/" + lang + ".yml"), older.saveToString());
        }
        new GunWorld(dir, List.of(), true);
        for (String lang : List.of("en_us", "zh_tw")) {
            YamlConfiguration file = onDisk("lang/" + lang + ".yml");
            for (String key : resource("lang/" + lang + ".yml").getKeys(true)) {
                assertTrue(file.contains(key, true), lang + ": " + key);
            }
            assertEquals("my own text", file.getString("command.unknown"), lang);
        }
    }

    @Test
    void theMenuFileHasNoTwoButtonsInOneSlot() {
        GunWorld w = new GunWorld(dir, List.of(), true);
        assertTrue(w.core.turrets().reload().stream().noneMatch(l -> l.contains("menus.yml")), "no two buttons clash");
    }

    @Test
    void theTurretsHealthSettingsApplyToGuns() {
        GunWorld w = new GunWorld(dir, List.of(), true);
        w.port().walls.add(new BoundingBox(-60, 60, -60, 60, 64, 60));
        Mocks.TestPlayer ann = w.join("Ann");
        Mocks.TestPlayer bob = w.join("Bob");
        var type = w.core.turrets().types().get("burst");
        BlockPos pos = new BlockPos("world", 0, 65, 10);
        w.platform.putBlock(pos, type.block());
        w.port().stone(0, 65, 10);
        Turret t = w.core.turrets().service().place(bob.player, type, pos);
        assertNotNull(t);

        w.hold(ann, "rifle", 0);
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(2);
        assertTrue(w.core.turrets().health().damageTaken(t) > 0, "health.from-projectiles");
    }
}
