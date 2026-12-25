package tw.sunlittown.turrets;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.TestCore;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A server updating from an older version gets the new turret kinds and ammo once. */
class UpdateFilesTest {

    static String bundledText(String name) throws Exception {
        try (InputStream in = UpdateFilesTest.class.getClassLoader().getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void newInstallsGetEveryBundledKind(@TempDir Path dir) {
        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        for (String f : List.of("rapid", "machine_gun", "siege", "freeze", "healing", "example-custom")) {
            assertTrue(Files.exists(dir.resolve("turrets/" + f + ".yml")), f);
        }
        assertNotNull(t.core.types().get("siege"));
        assertNotNull(t.core.types().get("freeze"));
        assertNotNull(t.core.types().get("healing"));
        assertNull(t.core.types().get("poison-example"), "the example is switched off");
    }

    @Test
    void oldInstallsGetTheNewKindsOnceAndDeletedOnesStayDeleted(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("turrets"));
        Files.writeString(dir.resolve("turrets/rapid.yml"), bundledText("turrets/rapid.yml"));
        String ammoText = bundledText("ammo.yml");
        String oldConfig;
        // drop the whole energy-cell entry (every line indented under it)
        StringBuilder sb = new StringBuilder();
        boolean skipping = false;
        for (String line : ammoText.split("\n", -1)) {
            if (line.equals("  energy-cell:")) {
                skipping = true;
                continue;
            }
            if (skipping && line.startsWith("    ")) {
                continue;
            }
            skipping = false;
            sb.append(line).append('\n');
        }
        oldConfig = sb.toString();
        assertFalse(oldConfig.contains("\n  energy-cell:"));
        Files.writeString(dir.resolve("ammo.yml"), oldConfig);

        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        assertTrue(Files.exists(dir.resolve("turrets/siege.yml")), "new kinds are added");
        assertTrue(YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile()).isConfigurationSection("items.energy-cell"),
                "the new ammo is added");
        t.core.stop();

        Files.delete(dir.resolve("turrets/siege.yml"));
        Files.writeString(dir.resolve("ammo.yml"), oldConfig);
        TestCore again = new TestCore(dir);
        assertFalse(Files.exists(dir.resolve("turrets/siege.yml")), "a kind the owner deleted stays deleted");
        assertFalse(YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile()).isConfigurationSection("items.energy-cell"),
                "and so does ammo they deleted");
        assertNull(again.core.types().get("siege"));
    }
}
