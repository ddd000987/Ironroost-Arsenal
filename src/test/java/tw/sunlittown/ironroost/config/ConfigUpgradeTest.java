package tw.sunlittown.ironroost.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** config-version: older plugin folders are brought up to date without losing what the server owner set. */
class ConfigUpgradeTest {

    static String resource(String name) throws Exception {
        try (InputStream in = ConfigUpgradeTest.class.getClassLoader().getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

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
        assertFalse(Files.exists(dir.resolve("types")));
    }

    /** An Ironroost-Arsenal 0.2.0 folder: no config-version, turret types in types/ choosing an attack. */
    @Test
    void aFolderFromOneVersionAgoIsMovedOverAndKeepsTheOwnersValues(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "language: zh_tw\nscan-interval-ticks: 7\n");
        tw.sunlittown.turrets.testkit.LegacyAmmo.catalogue(dir); // the old type files name the old kinds
        Files.createDirectories(dir.resolve("types"));
        Files.writeString(dir.resolve("types/burst.yml"), resource("upgrade/types-burst-0.2.0.yml")
                .replace("    damage: 4.0\n", "    damage: 4.5\n"));
        Files.writeString(dir.resolve("types/notes.txt"), "the owner's own notes");
        Files.createDirectories(dir.resolve("data"));
        // 0.2.0 had offered every bundled type; the owner deleted siege afterwards
        Files.writeString(dir.resolve("data/bundled-types.txt"),
                "burst.yml\nsiege.yml\nslowness.yml\nhealing.yml\nexample-custom.yml\n");

        List<String> logged = new ArrayList<>();
        java.util.logging.Handler h = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord r) { logged.add(r.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        java.util.logging.Logger.getLogger("FakePlatform").addHandler(h);
        TestCore t;
        try {
            t = new TestCore(dir);
        } finally {
            java.util.logging.Logger.getLogger("FakePlatform").removeHandler(h);
        }

        assertEquals(List.of(), t.core.problems());
        YamlConfiguration c = config(dir);
        assertEquals(ConfigUpgrader.CURRENT, c.getInt(ConfigUpgrader.KEY));
        assertEquals(7, c.getInt("scan-interval-ticks"), "the owner's value stays");
        assertEquals("zh_tw", c.getString("language"));
        assertTrue(c.contains("autosave-seconds"), "settings the old file didn't have are added");
        assertFalse(Files.exists(dir.resolve("types/burst.yml")));
        assertTrue(Files.exists(dir.resolve("types/notes.txt")), "a file that isn't a type stays where it was");
        String moved = Files.readString(dir.resolve("turrets/burst.yml"));
        assertTrue(moved.contains("\nweapon: burst\n"), moved);
        assertFalse(moved.contains("\nattack:"));
        assertEquals(4.5, t.burst().stats(1).damage(), "the owner's change in the old file is kept");
        assertEquals("burst", t.burst().weapon().id());
        assertEquals(12, t.burst().stats(1).range());
        assertFalse(Files.exists(dir.resolve("turrets/siege.yml")), "a type the owner deleted stays deleted");
        assertNull(t.core.types().get("siege"));
        assertTrue(Files.exists(dir.resolve("data/bundled-turrets.txt")));
        assertFalse(Files.exists(dir.resolve("data/bundled-types.txt")));
        assertTrue(Files.exists(dir.resolve("weapons/siege.yml")), "the weapons are new, so all of them are offered");
        assertTrue(logged.stream().anyMatch(l -> l.contains("types/ to turrets/")), logged.toString());

        t.core.stop();
        TestCore again = new TestCore(dir);
        assertEquals(List.of(), again.core.problems(), "the next start has nothing to do");
        assertEquals(4.5, again.burst().stats(1).damage());
        assertFalse(Files.exists(dir.resolve("turrets/siege.yml")));
    }

    @Test
    void aFileThatWouldBeOverwrittenIsLeftForTheOwner(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "debug: false\n");
        Files.createDirectories(dir.resolve("types"));
        Files.createDirectories(dir.resolve("turrets"));
        Files.writeString(dir.resolve("types/burst.yml"), resource("upgrade/types-burst-0.2.0.yml"));
        Files.writeString(dir.resolve("turrets/burst.yml"), resource("upgrade/types-burst-0.2.0.yml")
                .replace("attack: burst", "weapon: burst").replace("    range: 12\n", "    range: 13\n"));
        TestCore t = new TestCore(dir);
        assertTrue(Files.exists(dir.resolve("types/burst.yml")));
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("types/burst.yml") && p.contains("already exists")),
                t.core.problems().toString());
        assertEquals(13, t.burst().stats(1).range(), "the file already in turrets/ is the one used");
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
    void theRenameOnlyTouchesTheTopLevelAttackKey() {
        assertEquals("id: x\nweapon: siege\nhead:\n  attack: no\n",
                ConfigUpgrader.renameAttack("id: x\nattack: siege\nhead:\n  attack: no\n"));
        assertEquals("weapon: a\nattack: b\n", ConfigUpgrader.renameAttack("weapon: a\nattack: b\n"),
                "a file that already names a weapon is left alone");
        assertEquals("# attack: was not set, which meant burst\nweapon: burst\nid: x\n", ConfigUpgrader.renameAttack("id: x\n"),
                "0.1 and 0.2 fired a type without attack: as burst");
    }

    @Test
    void anOldTypeWithoutAttackStillFiresAsBurst(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "language: en_us\n");
        tw.sunlittown.turrets.testkit.LegacyAmmo.catalogue(dir); // the old type file names the old kinds
        Files.createDirectories(dir.resolve("types"));
        String old = resource("upgrade/types-burst-0.2.0.yml");
        assertTrue(old.contains("\nattack: burst\n"));
        Files.writeString(dir.resolve("types/plain.yml"), old.replace("\nattack: burst\n", "\n")
                .replace("id: burst", "id: plain").replace("block: LODESTONE", "block: OBSIDIAN"));
        TestCore t = new TestCore(dir);
        TurretType plain = t.core.types().get("plain");
        assertNotNull(plain, t.core.problems().toString());
        assertEquals("burst", plain.weapon().id());
        // the same numbers as the bundled burst it was copied from; since 0.6 the bundled burst writes the cooldowns
        // the old turrets really fired at (rounded up to their 5-tick search), which the old file still fired at too
        assertEquals(t.burst().levels(), plain.levels().stream().map(l -> new tw.sunlittown.turrets.type.LevelStats(
                l.range(), l.damage(), (l.cooldownTicks() + 4) / 5 * 5, l.maxTargets(), l.accuracy(), l.extra())).toList());
        assertEquals(List.of(), t.core.problems());
    }

    @Test
    void aMoveThatFailsKeepsTheOldVersionAndIsTriedAgain(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("types"));
        Files.writeString(dir.resolve("types/burst.yml"), resource("upgrade/types-burst-0.2.0.yml"));
        Files.writeString(dir.resolve("turrets"), "a file where the folder should go");
        YamlConfiguration c = new YamlConfiguration();
        List<String> problems = new ArrayList<>();
        assertFalse(ConfigUpgrader.upgrade(dir, c, problems, s -> { }));
        assertFalse(c.contains(ConfigUpgrader.KEY), "not marked as done");
        assertTrue(problems.stream().anyMatch(p -> p.contains("tried again")), problems.toString());
        assertTrue(Files.exists(dir.resolve("types/burst.yml")));

        Files.delete(dir.resolve("turrets"));
        problems.clear();
        assertTrue(ConfigUpgrader.upgrade(dir, c, problems, s -> { }));
        assertEquals(List.of(), problems);
        assertEquals(ConfigUpgrader.CURRENT, c.getInt(ConfigUpgrader.KEY));
        assertTrue(Files.readString(dir.resolve("turrets/burst.yml")).contains("\nweapon: burst\n"));
    }

    @Test
    void aVersionWrittenAsTextIsReadAsThatVersion(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("types"));
        Files.writeString(dir.resolve("types/burst.yml"), resource("upgrade/types-burst-0.2.0.yml"));
        YamlConfiguration c = new YamlConfiguration();
        c.set(ConfigUpgrader.KEY, "1");
        List<String> problems = new ArrayList<>();
        assertTrue(ConfigUpgrader.upgrade(dir, c, problems, s -> { }), "written back as a number");
        assertEquals(List.of(), problems);
        assertTrue(c.isInt(ConfigUpgrader.KEY));
        assertTrue(Files.exists(dir.resolve("types/burst.yml")), "version 1 has no steps to run");
        assertFalse(ConfigUpgrader.upgrade(dir, c, problems, s -> { }), "and the second run does nothing");
    }

    @Test
    void theUpgraderReportsWhatItDid(@TempDir Path dir) throws Exception {
        YamlConfiguration c = new YamlConfiguration();
        List<String> problems = new ArrayList<>();
        List<String> info = new ArrayList<>();
        assertTrue(ConfigUpgrader.upgrade(dir, c, problems, info::add));
        assertEquals(1, c.getInt(ConfigUpgrader.KEY));
        assertEquals(List.of(), problems);
        assertEquals(1, info.size(), info.toString());
        assertFalse(ConfigUpgrader.upgrade(dir, c, problems, info::add), "nothing to do the second time");
    }
}
