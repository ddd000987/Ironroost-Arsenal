package tw.sunlittown.ironroost.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** config-version, and new settings added to an owner's config.yml without losing what they set. */
class ConfigUpgradeTest {

    static YamlConfiguration config(Path dir) {
        return YamlConfiguration.loadConfiguration(dir.resolve("config.yml").toFile());
    }

    @Test
    void aNewFolderGetsTheCurrentVersionAndNothingToReport(@TempDir Path dir) {
        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        assertEquals(ConfigUpgrader.CURRENT, config(dir).getInt(ConfigUpgrader.KEY));
        assertTrue(Files.exists(dir.resolve("weapons/burst.yml")));
        assertTrue(Files.exists(dir.resolve("turrets/burst.yml")));
    }

    @Test
    void aNewerVersionIsReportedAndNotLowered(@TempDir Path dir) throws Exception {
        new TestCore(dir).core.stop();
        String text = Files.readString(dir.resolve("config.yml")).replace("config-version: 1", "config-version: 99");
        Files.writeString(dir.resolve("config.yml"), text);
        TestCore t = new TestCore(dir);
        assertEquals(1, t.core.problems().size(), t.core.problems().toString());
        assertTrue(t.core.problems().getFirst().contains("newer Ironroost-Arsenal"));
        assertEquals(99, config(dir).getInt(ConfigUpgrader.KEY));
        assertNotNull(t.burst(), "it still works");
    }

    @Test
    void aVersionThatIsNoNumberIsSetBack(@TempDir Path dir) throws Exception {
        new TestCore(dir).core.stop();
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("config-version: 1", "config-version: latest"));
        TestCore t = new TestCore(dir);
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("'latest'")), t.core.problems().toString());
        assertEquals(ConfigUpgrader.CURRENT, config(dir).getInt(ConfigUpgrader.KEY));
    }

    @Test
    void reloadingAddsNewSettingsAndNeverChangesSetOnes(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        String text = Files.readString(dir.resolve("config.yml"))
                .replace("scan-interval-ticks: 5", "scan-interval-ticks: 9")
                .replace("autosave-seconds: 5\n", "");
        Files.writeString(dir.resolve("config.yml"), text);
        t.core.reload();
        YamlConfiguration c = config(dir);
        assertEquals(9, c.getInt("scan-interval-ticks"));
        assertEquals(5, c.getInt("autosave-seconds"), "a removed setting comes back with its default");
        assertEquals(9, t.core.settings().scanIntervalTicks());
        assertEquals(List.of(), t.core.problems());
    }

    @Test
    void aVersionWrittenAsTextIsReadAsThatVersion() {
        YamlConfiguration c = new YamlConfiguration();
        c.set(ConfigUpgrader.KEY, "1");
        List<String> problems = new ArrayList<>();
        assertTrue(ConfigUpgrader.upgrade(c, problems), "written back as a number");
        assertEquals(List.of(), problems);
        assertTrue(c.isInt(ConfigUpgrader.KEY));
        assertFalse(ConfigUpgrader.upgrade(c, problems), "and the second run does nothing");
    }

    @Test
    void aFileWithoutTheVersionGetsItWithItsExplanation(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "language: zh_tw\nscan-interval-ticks: 7\n");
        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        YamlConfiguration c = config(dir);
        assertEquals(ConfigUpgrader.CURRENT, c.getInt(ConfigUpgrader.KEY));
        assertFalse(c.getComments(ConfigUpgrader.KEY).isEmpty());
        assertEquals(7, c.getInt("scan-interval-ticks"), "the owner's value stays");
    }
}
