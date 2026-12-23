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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Overall review of 1.1.0, part 4 (updating from 1.0.0): a plugin folder exactly as 1.0.0 leaves it (its config.yml,
 * ammo.yml, menus.yml and language files, src/test/resources/upgrade/1.0.0, and the data/ markers it writes) starts
 * under 1.1.0 like a new install: no extra problems, every gun, every new setting with its explanation, the owner's own
 * texts kept, the home menu's buttons spaced for the gun shop, and the turrets' health settings applying to guns.
 */
class R4UpgradeTest {

    static final List<String> FILES = List.of("config.yml", "ammo.yml", "menus.yml", "lang/en_us.yml", "lang/zh_tw.yml");

    @TempDir
    Path dir;

    static YamlConfiguration resource(String path) throws Exception {
        try (InputStream in = R4UpgradeTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return y;
        }
    }

    /** The plugin folder as 1.0.0 left it, with data/bundled-list-entries.txt listing the entries it had offered. */
    static void oneZeroFolder(Path folder) throws Exception {
        for (String f : FILES) {
            Path to = folder.resolve(f);
            Files.createDirectories(to.getParent());
            try (InputStream in = R4UpgradeTest.class.getClassLoader().getResourceAsStream("upgrade/1.0.0/" + f)) {
                assertNotNull(in, f);
                Files.write(to, in.readAllBytes());
            }
        }
        List<String> offered = new ArrayList<>();
        for (String tier : resource("upgrade/1.0.0/config.yml").getConfigurationSection("limits.tiers").getKeys(false)) {
            offered.add("limits.tiers." + tier);
        }
        for (String kind : resource("upgrade/1.0.0/ammo.yml").getConfigurationSection("items").getKeys(false)) {
            offered.add("ammo.yml:items." + kind);
        }
        Files.createDirectories(folder.resolve("data"));
        Files.write(folder.resolve("data/bundled-list-entries.txt"), offered);
    }

    static YamlConfiguration onDisk(Path folder, String file) {
        return YamlConfiguration.loadConfiguration(folder.resolve(file).toFile());
    }

    @Test
    void aOneZeroFolderStartsLikeANewInstallWithEveryGunAndNoNewProblem() throws Exception {
        GunWorld fresh = new GunWorld(dir.resolve("fresh"), List.of(), true);
        Path old = dir.resolve("old");
        oneZeroFolder(old);
        GunWorld updated = new GunWorld(old, List.of(), true);

        assertEquals(List.of(), updated.core.turrets().reloadErrors());
        // 1.1's attack mode button takes the place of 1.0's peacekeeping one, which an old menus.yml still has
        Set<String> problems = new TreeSet<>(updated.core.turrets().problems());
        assertTrue(problems.remove("menus.yml drone: attack-mode and peacekeeping are both in slot 24"), problems.toString());
        assertEquals(new TreeSet<>(fresh.core.turrets().problems()), problems,
                "the update brings no problem a new install doesn't have");
        assertEquals(16, updated.guns().registry().all().size());
        assertEquals(fresh.guns().registry().all().size(), updated.guns().registry().all().size());
        for (String kind : AmmoUpgradeTest.GUN_KINDS) {
            assertTrue(onDisk(old, "ammo.yml").isConfigurationSection("items." + kind + ".shop"), kind + " with its shop price");
        }
    }

    @Test
    void everyNewSettingAndLanguageLineIsAddedAndTheOwnersTextsStay() throws Exception {
        oneZeroFolder(dir);
        new GunWorld(dir, List.of(), true);

        YamlConfiguration config = onDisk(dir, "config.yml");
        YamlConfiguration bundled = resource("config.yml");
        for (String key : bundled.getKeys(true)) {
            if (!key.startsWith("limits.tiers.")) {
                assertTrue(config.contains(key, true), "config.yml: " + key);
            }
        }
        for (String lang : List.of("en_us", "zh_tw")) {
            YamlConfiguration file = onDisk(dir, "lang/" + lang + ".yml");
            YamlConfiguration now = resource("lang/" + lang + ".yml");
            YamlConfiguration before = resource("upgrade/1.0.0/lang/" + lang + ".yml");
            for (String key : now.getKeys(true)) {
                assertTrue(file.contains(key, true), lang + ": " + key);
            }
            for (String key : before.getKeys(true)) {
                if (!before.isConfigurationSection(key)) {
                    assertEquals(before.get(key), file.get(key), lang + ": 1.0.0's text of " + key + " is kept");
                }
            }
        }
    }

    @Test
    void theNewGunsBlockKeepsItsExplanationNotOnlyItsSettings() throws Exception {
        oneZeroFolder(dir);
        new GunWorld(dir, List.of(), true);

        YamlConfiguration config = onDisk(dir, "config.yml");
        YamlConfiguration bundled = resource("config.yml");
        for (String section : List.of("guns", "guns.damage", "guns.repair", "guns.dual-wield", "guns.resource-pack")) {
            assertFalse(bundled.getComments(section).isEmpty(), "the bundled file explains " + section);
            assertEquals(bundled.getComments(section), config.getComments(section), section + "'s explanation");
        }
        String text = Files.readString(dir.resolve("config.yml"));
        assertTrue(text.contains("Hand-held guns (guns/ has one file per gun)"), "the block's heading is written");
        // the owner's own sections keep their comments
        assertEquals(resource("upgrade/1.0.0/config.yml").getComments("drones"), config.getComments("drones"));
    }

    @Test
    void anOldHomeMenuIsKeptAsItWasAndGetsNoGunButton() throws Exception {
        oneZeroFolder(dir.resolve("a"));
        new GunWorld(dir.resolve("a"), List.of(), true);
        YamlConfiguration menus = onDisk(dir.resolve("a"), "menus.yml");
        assertEquals(List.of(11, 13, 15, 22), List.of(menus.getInt("home.buttons.turrets.slot"),
                menus.getInt("home.buttons.drones.slot"), menus.getInt("home.buttons.shop.slot"),
                menus.getInt("home.buttons.close.slot")), "1.0.0's slots are the current layout: nothing moves");
        assertFalse(menus.contains("home.buttons.guns"), "one way into the shop: no gun button is added");
        for (String page : List.of("gun-shop", "turret-shop", "drone-shop", "ammo-shop")) {
            assertEquals(List.of(1, 3, 5, 7), List.of(menus.getInt(page + ".buttons.tab-guns.slot"),
                    menus.getInt(page + ".buttons.tab-turrets.slot"), menus.getInt(page + ".buttons.tab-drones.slot"),
                    menus.getInt(page + ".buttons.tab-ammo.slot")), page + " got its tabs");
        }

        Path b = dir.resolve("b");
        oneZeroFolder(b);
        Files.writeString(b.resolve("menus.yml"), Files.readString(b.resolve("menus.yml"))
                .replace("      slot: 15\n      material: EMERALD", "      slot: 17\n      material: EMERALD"));
        new GunWorld(b, List.of(), true);
        YamlConfiguration own = onDisk(b, "menus.yml");
        assertEquals(List.of(11, 13, 17), List.of(own.getInt("home.buttons.turrets.slot"),
                own.getInt("home.buttons.drones.slot"), own.getInt("home.buttons.shop.slot")),
                "a home menu the owner changed is left as it is");
    }

    @Test
    void aFreshHomeMenuIsNotMovedAndNoTwoButtonsShareASlot() throws Exception {
        GunWorld w = new GunWorld(dir, List.of(), true);
        YamlConfiguration menus = onDisk(dir, "menus.yml");
        assertEquals(List.of(11, 13, 15, 22), List.of(menus.getInt("home.buttons.turrets.slot"),
                menus.getInt("home.buttons.drones.slot"), menus.getInt("home.buttons.shop.slot"),
                menus.getInt("home.buttons.close.slot")));
        assertFalse(menus.contains("home.buttons.guns"));
        assertTrue(w.core.turrets().reload().stream().noneMatch(l -> l.contains("menus.yml")), "no two buttons clash");
    }

    @Test
    void theTurretsHealthSettingsOfA1_0_0ConfigApplyToGuns() throws Exception {
        oneZeroFolder(dir);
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
        w.guns().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(2);
        assertTrue(w.core.turrets().health().damageTaken(t) > 0, "health.from-projectiles of 1.0.0's config.yml");
    }

    /** Guards the fixture: it is 1.0.0's files, not 1.1.0's (no gun settings, no gun ammo, no gun shop button). */
    @Test
    void theFixtureIsTheOneZeroFolder() throws Exception {
        assertFalse(resource("upgrade/1.0.0/config.yml").contains("guns"));
        assertFalse(resource("upgrade/1.0.0/ammo.yml").contains("items.rifle-round"));
        assertFalse(resource("upgrade/1.0.0/menus.yml").contains("home.buttons.guns"));
        assertFalse(resource("upgrade/1.0.0/lang/en_us.yml").contains("gun"));
    }
}
