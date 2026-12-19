package tw.sunlittown.turrets.config;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** The whole server reads one language, chosen in config.yml, with English for anything a file lacks. */
class LanguagesTest {

    @TempDir
    Path dir;
    TestCore t;
    TurretCommand cmd;
    final Command command = mock(Command.class);

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        cmd = new TurretCommand(t.core);
    }

    void run(Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "st", line.split(" "));
    }

    /** Switches the server to another language. */
    void use(String code) {
        t.edit("config.yml", "language: en_us", "language: " + code);
        assertEquals(code, t.core.lang().code());
    }

    /** A message in the server's language, prefix included. */
    String msg(String key, Object... placeholders) {
        Lang l = t.core.lang();
        return Lang.plain(l.line(l.raw("prefix"), placeholders).append(l.get(key, placeholders)));
    }

    String burst() {
        return Lang.plain(t.core.lang().typeName(t.burst()));
    }

    @Test
    void englishIsTheDefaultAndBothBundledFilesAreWritten() {
        assertEquals("en_us", t.core.lang().code());
        assertEquals("Burst Turret", burst());
        assertTrue(Files.exists(dir.resolve("lang/en_us.yml")));
        assertTrue(Files.exists(dir.resolve("lang/zh_tw.yml")));
        assertEquals(List.of(), t.core.problems());
    }

    @Test
    void everyoneReadsTheChosenLanguageWhateverTheirGameLanguage() {
        String english = burst();
        use("zh_tw");
        assertNotEquals(english, burst());
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob").speaking("zh_TW");
        Mocks.TestPlayer amy = Mocks.player(t.platform, "Amy").speaking("en_US");
        run(bob, "nonsense");
        run(amy, "nonsense");
        assertEquals(msg("command.unknown", "label", "st"), bob.lastMessage());
        assertEquals(bob.lastMessage(), amy.lastMessage());
        List<String> got = new ArrayList<>();
        CommandSender console = mock(CommandSender.class);
        org.mockito.Mockito.doAnswer(i -> got.add(Lang.plain(i.getArgument(0))))
                .when(console).sendMessage(org.mockito.ArgumentMatchers.any(net.kyori.adventure.text.Component.class));
        cmd.onCommand(console, command, "st", new String[]{"nonsense"});
        assertEquals(List.of(bob.lastMessage()), got, "the console reads the same language");
    }

    @Test
    void theCodeMayBeWrittenAnyWay() {
        t.edit("config.yml", "language: en_us", "language: zh-TW");
        assertEquals("zh_tw", t.core.lang().code());
        assertEquals(List.of(), t.core.problems());
    }

    @Test
    void aLanguageWithoutAFileIsReportedAndEnglishIsUsed() {
        t.edit("config.yml", "language: en_us", "language: xx_yy");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("xx_yy")), t.core.problems().toString());
        assertEquals("en_us", t.core.lang().code());
    }

    @Test
    void addingALanguageIsAddingAFileAndMissingTextsComeFromEnglish() throws Exception {
        String english = msg("command.unknown", "label", "st");
        Files.writeString(dir.resolve("lang/ja_jp.yml"), "prefix: \"<gold>[JA]</gold> \"\n");
        use("ja_jp");
        Mocks.TestPlayer ken = Mocks.player(t.platform, "Ken");
        run(ken, "nonsense");
        assertEquals("[JA] " + english.substring(english.indexOf(']') + 2), ken.lastMessage());
        assertEquals(List.of(), t.core.problems());
    }

    @Test
    void editingTheLanguageFileChangesTheText() throws Exception {
        Path en = dir.resolve("lang/en_us.yml");
        Files.writeString(en, Files.readString(en).replace("  burst:\n    name: \"", "  burst:\n    name: \"Big "));
        t.core.reload();
        assertTrue(burst().startsWith("Big "), burst());
    }

    @Test
    void aKeyMissingFromAnOldServerFileComesFromTheBundledFileOfTheSameLanguage() throws Exception {
        use("zh_tw");
        String chinese = burst();
        Path zh = dir.resolve("lang/zh_tw.yml");
        Files.writeString(zh, Files.readString(zh).replace("  burst:\n    name:", "  burst:\n    old-name:"));
        t.core.reload();
        YamlConfigurationCheck.assertHasKey(zh, "turret-types.burst.name");
        assertEquals(chinese, burst());
    }

    @Test
    void itemsAreNamedInTheServersLanguage() {
        use("zh_tw");
        Mocks.TestPlayer amy = Mocks.player(t.platform, "Amy").speaking("en_US");
        ItemStack turret = t.core.service().newTurretItem(t.burst(), 1, 1, amy.player);
        assertEquals(burst(), t.platform.itemTexts.get(turret).getFirst());
        assertTrue(t.platform.itemTexts.get(turret).size() > 1, "the description is there too");
        var shell = t.core.ammo().config().items().get("shell");
        ItemStack ammo = t.core.ammo().make(shell, 1, amy.player);
        assertEquals(Lang.plain(t.core.lang().get("ammo-items.shell.name")), t.platform.itemTexts.get(ammo).getFirst());
    }

    @Test
    void oldDefaultNamesInServerFilesAreIgnoredButOwnNamesAreKept() throws Exception {
        Path burst = dir.resolve("types/burst.yml");
        String old = new String(LanguagesTest.class.getClassLoader().getResourceAsStream("legacy/old-default-texts.yml")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        var legacy = new org.bukkit.configuration.file.YamlConfiguration();
        legacy.loadFromString(old);
        String oldName = legacy.getString("turret-types.burst.name");
        Files.writeString(burst, Files.readString(burst).replace("id: burst\n", "id: burst\ndisplay-name: \"" + oldName + "\"\n"));
        t.core.reload();
        assertEquals("Burst Turret", burst(), "an old default name is treated as not set");
        Files.writeString(burst, Files.readString(burst).replace("display-name: \"" + oldName + "\"", "display-name: \"<gold>Laser\""));
        t.core.reload();
        assertEquals("Laser", burst());
    }

    @Test
    void floatingTextIsOneTextForEveryone() {
        use("zh_tw");
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob").speaking("zh_TW");
        Mocks.player(t.platform, "Amy").speaking("en_US");
        Turret turret = t.placeNew(bob, TestCore.pos(0, 64, 0));
        t.core.displays().run();
        assertEquals(1, t.platform.holograms.size());
        FakePlatform.FakeHologram h = t.platform.holograms.values().iterator().next();
        assertTrue(h.visibleToAll);
        assertTrue(h.plain().contains(burst()), h.plain());
        assertTrue(t.core.displays().isShown(turret.id()));
        t.core.service().forget(turret);
        t.core.displays().run();
        assertEquals(Map.of(), t.platform.holograms);
    }

    @Test
    void damageNumbersAreOneForEveryone() {
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob").speaking("zh_TW");
        Mocks.player(t.platform, "Amy").speaking("en_US");
        t.edit("types/burst.yml", "    accuracy: 1.0\n    max-ammo: 256", "    accuracy: 0.0\n    max-ammo: 256");
        BlockPos at = TestCore.pos(0, 64, 0);
        t.place(bob, at);
        t.platform.entities.add(Mocks.mob(org.bukkit.entity.Zombie.class, org.bukkit.entity.EntityType.ZOMBIE, 5, 64, 0, 20));
        t.fire();
        assertEquals(List.of(Lang.plain(t.core.lang().get("numbers.miss"))), t.platform.visuals.numberTexts());
    }

    @Test
    void theOlderPerPlayerSettingsBecomeOneLanguage() throws Exception {
        t.edit("config.yml", "language: en_us",
                "language:\n  follow-player-language: true\n  default: zh_tw\n  console: auto");
        assertEquals("zh_tw", t.core.lang().code(), "the old default language is kept");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("Triton")), t.core.problems().toString());
        var saved = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dir.resolve("config.yml").toFile());
        assertEquals("zh_tw", saved.getString("language"), "config.yml is updated");
        t.core.reload();
        assertEquals("zh_tw", t.core.lang().code());
        assertTrue(t.core.problems().stream().noneMatch(p -> p.contains("Triton")), "the note is shown once");
    }

    @Test
    void anOldSectionWithoutADefaultBecomesEnglish() {
        t.edit("config.yml", "language: en_us", "language:\n  follow-player-language: true");
        assertEquals("en_us", t.core.lang().code());
        var saved = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dir.resolve("config.yml").toFile());
        assertEquals("en_us", saved.getString("language"));
    }

    /** Reads a YAML file and checks it has a key. */
    static final class YamlConfigurationCheck {
        static void assertHasKey(Path file, String key) {
            var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file.toFile());
            assertTrue(y.contains(key), file + " has " + key);
        }
    }
}
