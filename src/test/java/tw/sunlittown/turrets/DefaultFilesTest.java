package tw.sunlittown.turrets;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class DefaultFilesTest {

    static YamlConfiguration bundled(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                DefaultFilesTest.class.getClassLoader().getResourceAsStream(name), StandardCharsets.UTF_8));
    }

    static Set<String> leafKeys(YamlConfiguration y) {
        Set<String> out = new TreeSet<>();
        for (String k : y.getKeys(true)) {
            if (!y.isConfigurationSection(k)) {
                out.add(k);
            }
        }
        return out;
    }

    @Test
    void startsCleanWithBundledFiles(@TempDir Path dir) {
        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        assertTrue(Files.exists(dir.resolve("config.yml")));
        assertTrue(Files.exists(dir.resolve("menus.yml")));
        assertTrue(Files.exists(dir.resolve("lang/zh_tw.yml")));
        assertTrue(Files.exists(dir.resolve("lang/en_us.yml")));
        assertTrue(Files.exists(dir.resolve("turrets/burst.yml")));
        TurretType burst = t.burst();
        assertNotNull(burst);
        assertEquals("LODESTONE", burst.block());
        assertEquals("burst", burst.weapon().id());
        assertEquals("hitscan", burst.attack(), "the burst weapon hits at once");
        assertEquals(12, burst.stats(1).range());
        assertEquals(4.0, burst.stats(1).damage());
        assertEquals(20, burst.stats(1).cooldownTicks());
        assertTrue(burst.defaults().targets(TargetCategory.MONSTERS));
        assertFalse(burst.defaults().targets(TargetCategory.PLAYERS));
        assertEquals(Priority.CLOSEST, burst.defaults().priority());
        assertEquals(8, t.platform.repeating.size(), "head recoil, ticker, healing beams, anti-air, autosave, the floating text, the once-a-second upkeep and the storage tick run");
        assertEquals(1, t.platform.repeatPeriods.getFirst(), "the turret loop runs every tick on the plugin's clock");
    }

    @Test
    void bothLanguagesHaveTheSameKeys() {
        Set<String> zh = leafKeys(bundled("lang/zh_tw.yml"));
        Set<String> en = leafKeys(bundled("lang/en_us.yml"));
        Set<String> onlyZh = new TreeSet<>(zh);
        onlyZh.removeAll(en);
        Set<String> onlyEn = new TreeSet<>(en);
        onlyEn.removeAll(zh);
        assertEquals(Set.of(), onlyZh, "missing in en_us");
        assertEquals(Set.of(), onlyEn, "missing in zh_tw");
    }

    /** Every literal message key used in the code exists in the language file. */
    @Test
    void everyKeyInTheCodeExists() throws Exception {
        YamlConfiguration zh = bundled("lang/zh_tw.yml");
        Pattern p = Pattern.compile("(?:send|get|raw|rawList|item|itemList)\\(\\s*(?:[a-zA-Z]+,\\s*)?\"([a-z0-9_.-]+)\"");
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                Matcher m = p.matcher(Files.readString(f));
                while (m.find()) {
                    String key = m.group(1);
                    if (key.contains(".") && !key.startsWith("minecraft") && !zh.contains(key)) {
                        missing.add(f.getFileName() + ": " + key);
                    }
                }
            }
        }
        for (String sub : List.of("mine", "types", "list", "info", "tp", "remove", "pardon", "setlevel-looked",
                "setammo-looked", "sethealth-looked")) {
            assertTrue(zh.contains("help." + sub), "help." + sub);
        }
        for (String sub : List.of("give", "list", "info", "tp", "remove")) {
            assertTrue(zh.contains("usage." + sub), "usage." + sub);
        }
        for (Priority pr : Priority.values()) {
            assertTrue(zh.contains("priority." + pr.name().toLowerCase()), pr.name());
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void everyMenuButtonHasText() {
        YamlConfiguration menus = bundled("menus.yml");
        YamlConfiguration zh = bundled("lang/zh_tw.yml");
        List<String> missing = new ArrayList<>();
        for (String page : menus.getKeys(false)) {
            if (page.equals("icons")) {
                continue;
            }
            assertTrue(zh.contains("menu." + page + ".title"), page + " title");
            for (String id : menus.getConfigurationSection(page + ".buttons").getKeys(false)) {
                // the shop's four pages share the texts of their tabs
                String base = id.startsWith("tab-") ? "menu.shop-tabs." + id.substring(4) : "menu." + page + "." + id;
                // the shop button changed meaning, so its text has a new key
                String own = base.equals("menu.home.shop") ? ".all" : base.equals("menu.drone.attack-mode") ? ".alert"
                        : base.equals("menu.drone.protect-first") ? ".owner" : ".on";
                if (!zh.contains(base + ".name") && !zh.contains(base + own + ".name") && !zh.contains("menu.nav." + id + ".name")) {
                    missing.add(base);
                }
            }
        }
        assertEquals(List.of(), missing);
        // the places later phases will fill are kept
        for (String id : List.of("peacekeeping", "trusted")) {
            assertTrue(menus.contains(Menus.MAIN + ".buttons." + id), id);
        }
        assertTrue(menus.contains(Menus.MAIN + ".buttons.ammo"));
        assertTrue(menus.contains(Menus.MAIN + ".buttons.upgrade"));
    }

    @Test
    void newKeysAreAddedToOldFilesAndUserValuesKept(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("lang"));
        Files.writeString(dir.resolve("config.yml"), "scan-interval-ticks: 7\n");
        Files.writeString(dir.resolve("lang/en_us.yml"), "prefix: \"<red>[Custom]\"\n");
        TestCore t = new TestCore(dir);
        assertEquals(7, t.core.settings().scanIntervalTicks());
        assertEquals("<red>[Custom]", t.core.lang().raw("prefix"));
        YamlConfiguration written = YamlConfiguration.loadConfiguration(dir.resolve("config.yml").toFile());
        assertEquals(7, written.getInt("scan-interval-ticks"));
        assertTrue(written.contains("protection.break-mode"));
        YamlConfiguration lang = YamlConfiguration.loadConfiguration(dir.resolve("lang/en_us.yml").toFile());
        assertTrue(lang.contains("place.placed"));
    }

    @Test
    void badValuesAreReportedAndFixed(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "scan-interval-ticks: 0\nprotection:\n  break-mode: SOMETIMES\nlanguage: xx_yy\n");
        TestCore t = new TestCore(dir);
        assertEquals(1, t.core.settings().scanIntervalTicks());
        assertTrue(t.core.problems().size() >= 3, t.core.problems().toString());
        assertNotNull(t.core.lang().raw("place.placed"));
        assertFalse(t.core.lang().raw("place.placed").isEmpty());
    }

    @Test
    void brokenYamlFallsBackToBundled(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("menus.yml"), "main: [this is: not: valid\n");
        TestCore t = new TestCore(dir);
        assertFalse(t.core.problems().isEmpty());
        assertNotNull(t.burst());
    }

    @Test
    void anOldOneLanguageSettingStaysAsItIs(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("config.yml"), "language: zh_tw\n");
        TestCore t = new TestCore(dir);
        assertEquals(List.of(), t.core.problems());
        assertEquals("zh_tw", t.core.lang().code());
        YamlConfiguration written = YamlConfiguration.loadConfiguration(dir.resolve("config.yml").toFile());
        assertEquals("zh_tw", written.getString("language"));
    }

}
