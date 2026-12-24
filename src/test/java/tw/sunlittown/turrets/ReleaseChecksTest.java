package tw.sunlittown.turrets;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.platform.VaultWallet;
import tw.sunlittown.turrets.platform.Wallet;
import tw.sunlittown.turrets.upgrade.UpgradeService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Checks before a release: commands, permissions, texts in both languages and safe defaults. */
class ReleaseChecksTest {

    static YamlConfiguration bundled(String name) {
        return DefaultFilesTest.bundled(name);
    }

    static Set<String> adminChildren() {
        // Bukkit's YAML splits keys on '.', and permission names have dots, so read with '/' instead
        Set<String> out = new TreeSet<>();
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('/');
        try {
            y.loadFromString(new String(ReleaseChecksTest.class.getClassLoader()
                    .getResourceAsStream("plugin.yml").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        ConfigurationSection children = y.getConfigurationSection("permissions/ironroost.arsenal.admin/children");
        for (String k : children.getKeys(false)) {
            if (children.getBoolean(k)) {
                out.add(k);
            }
        }
        return out;
    }

    static Set<String> declared() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('/');
        try {
            y.loadFromString(new String(ReleaseChecksTest.class.getClassLoader()
                    .getResourceAsStream("plugin.yml").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return new TreeSet<>(y.getConfigurationSection("permissions").getKeys(false));
    }

    @Test
    void everyCommandHasHelpUsageTextAndAPermission() {
        YamlConfiguration zh = bundled("lang/zh_tw.yml");
        YamlConfiguration en = bundled("lang/en_us.yml");
        Set<String> perms = declared();
        Set<String> admin = adminChildren();
        // help lists the shown subcommands only; every subcommand still needs its permission
        for (String sub : TurretCommand.SHOWN) {
            assertTrue(zh.contains(TurretCommand.helpKey(sub)), "zh " + TurretCommand.helpKey(sub));
            assertTrue(en.contains(TurretCommand.helpKey(sub)), "en " + TurretCommand.helpKey(sub));
        }
        for (String sub : TurretCommand.SUBCOMMANDS) {
            assertTrue(perms.contains("ironroost.arsenal.turret.command." + sub), "plugin.yml ironroost.arsenal.turret.command." + sub);
            assertTrue(admin.contains("ironroost.arsenal.turret.command." + sub), "admin gets ironroost.arsenal.turret.command." + sub);
        }
    }

    @Test
    void everyPermissionInTheCodeIsDeclared() throws Exception {
        Set<String> perms = declared();
        Pattern p = Pattern.compile("\"(ironroost\\.[a-z0-9.\\-]*[a-z0-9])\"");
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                Matcher m = p.matcher(Files.readString(f));
                while (m.find()) {
                    if (!perms.contains(m.group(1))) {
                        missing.add(f.getFileName() + ": " + m.group(1));
                    }
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void adminsGetEveryManagementPermission() {
        // these are left out on purpose: they change how the game treats the admin as a player
        Set<String> notForAdmins = Set.of("ironroost.arsenal.admin", "ironroost.arsenal.bypass", "ironroost.arsenal.turret.upgrade.free",
                "ironroost.arsenal.turret.repair.free", "ironroost.arsenal.turret.ammo.infinite", "ironroost.arsenal.turret.limit.vip",
                "ironroost.arsenal.turret.limit.mvp", "ironroost.arsenal.turret.limit.unlimited", "ironroost.arsenal.drone.ammo.infinite.machine_gun",
                "ironroost.arsenal.drone.upgrade.free", "ironroost.arsenal.drone.repair.free", "ironroost.arsenal.drone.costs.free",
                "ironroost.arsenal.gun.ammo.infinite", "ironroost.arsenal.gun.repair.free");
        Set<String> admin = adminChildren();
        List<String> missing = new ArrayList<>();
        for (String perm : declared()) {
            if (!notForAdmins.contains(perm) && !admin.contains(perm)) {
                missing.add(perm);
            }
        }
        assertEquals(List.of(), missing);
        for (String child : admin) {
            assertTrue(declared().contains(child), "admin child is declared: " + child);
        }
    }

    @Test
    void everyRefusalHasTextInBothLanguages() {
        YamlConfiguration zh = bundled("lang/zh_tw.yml");
        YamlConfiguration en = bundled("lang/en_us.yml");
        List<String> keys = new ArrayList<>();
        for (UpgradeService.Denial d : UpgradeService.Denial.values()) {
            keys.add(d.langKey);
        }
        for (RepairService.Denial d : RepairService.Denial.values()) {
            keys.add(d.langKey);
        }
        keys.addAll(List.of("money.refund-failed", "upgrade.cost-money-ok", "upgrade.cost-money-missing",
                "upgrade.cost-money-unavailable", "upgrade.cost-money-off", "repair.price", "repair.price-partial",
                "repair.price-free", "repair.done", "repair.done-partial", "repair.owner-notice"));
        for (String k : keys) {
            assertFalse(zh.getString(k, "").isBlank(), "zh " + k);
            assertFalse(en.getString(k, "").isBlank(), "en " + k);
        }
    }

    @Test
    void bothLanguagesHaveEveryText() {
        YamlConfiguration zh = bundled("lang/zh_tw.yml");
        YamlConfiguration en = bundled("lang/en_us.yml");
        Set<String> zhKeys = new TreeSet<>(zh.getKeys(true));
        Set<String> enKeys = new TreeSet<>(en.getKeys(true));
        assertEquals(enKeys, zhKeys);
        for (String type : TurretsCore.BUNDLED_TURRETS) {
            YamlConfiguration y = bundled("turrets/" + type);
            String id = y.getString("id");
            assertFalse(y.contains("display-name"), type + " takes its name from the language files");
            assertFalse(y.contains("lore"), type + " takes its description from the language files");
            for (YamlConfiguration lang : List.of(zh, en)) {
                assertFalse(lang.getString("turret-types." + id + ".name", "").isBlank(), "name of " + id);
                assertFalse(lang.getStringList("turret-types." + id + ".lore").isEmpty(), "lore of " + id);
            }
        }
        YamlConfiguration ammoFile = bundled("ammo.yml");
        for (String ammo : ammoFile.getConfigurationSection("items").getKeys(false)) {
            if (ammoFile.getBoolean("items." + ammo + ".custom")) {
                assertFalse(ammoFile.contains("items." + ammo + ".display-name"), ammo);
                for (YamlConfiguration lang : List.of(zh, en)) {
                    assertFalse(lang.getString("ammo-items." + ammo + ".name", "").isBlank(), "name of " + ammo);
                }
            }
        }
    }

    @Test
    void theDefaultsAreTheCarefulOnes() {
        YamlConfiguration c = bundled("config.yml");
        assertFalse(c.getBoolean("repair.enabled"), "repairs are off until the owner turns them on");
        assertTrue(c.getBoolean("money.enabled"));
        assertFalse(c.getBoolean("money.whole-amounts"), "M09: amounts keep their decimals unless the owner asks for whole ones");
        assertEquals("", c.getString("money.income-account"));
        assertFalse(c.getBoolean("on-hit-effects.commands.enabled"), "console commands are off");
        assertFalse(c.getBoolean("peacekeeping.default-on"));
        assertFalse(c.getBoolean("owner-offline.stop-firing"));
        assertEquals("OWNER", c.getString("upgrade.who-can-upgrade"));
        assertEquals("en_us", c.getString("language"), "one language for the whole server, English by default");
        assertFalse(bundled("weapons/siege.yml").getBoolean("siege.break-blocks", true), "siege doesn't break blocks by default");
        assertFalse(bundled("turrets/example-custom.yml").getBoolean("enabled", true), "the example type is off");
    }

    /** Every bundled turret and drone: three levels that cost only money, each firing faster and holding more. */
    @Test
    void theBundledTurretsAndDronesHaveThreeLevelsPaidWithMoney() {
        Map<String, Integer> prices = Map.of("2", 1000, "3", 2500);
        for (boolean turret : new boolean[] {true, false}) {
            for (String type : turret ? List.of("healing", "machine_gun", "rapid", "siege", "freeze")
                    : List.of("faf_missile", "healing", "laser", "machine_gun", "mortar", "shield_generator")) {
                String file = (turret ? "turrets/" : "drones/") + type + ".yml";
                YamlConfiguration unit = bundled(file);
                ConfigurationSection levels = turret ? unit.getConfigurationSection("levels") : together(unit, file);
                assertEquals(Set.of("1", "2", "3"), levels.getKeys(false), file);
                assertFalse(levels.contains("1.cost"), file);
                prices.forEach((level, price) -> {
                    assertEquals(price, levels.getInt(level + ".cost.money"), file + " level " + level);
                    assertEquals(Set.of("money"), levels.getConfigurationSection(level + ".cost").getKeys(false), file);
                    assertEquals("", levels.getString(level + ".permission", ""), file);
                });
                double cooldown = unit.getDouble("cooldown-ticks", bundled("weapons/" + unit.getString("weapon") + ".yml").getDouble("cooldown-ticks"));
                double before = levels.getDouble("1.cooldown-ticks", cooldown);
                for (int level = 2; level <= 3; level++) {
                    String at = file + " level " + level;
                    double now = levels.getDouble(level + ".cooldown-ticks", before);
                    assertTrue(now < before, at + " fires faster: " + now + " after " + before);
                    before = now;
                    for (String key : turret && type.equals("healing") ? List.of("range", "health") : List.of("range", "health", "max-ammo")) {
                        assertTrue(levels.getDouble(level + "." + key) > levels.getDouble((level - 1) + "." + key), at + " " + key);
                    }
                }
            }
        }
    }

    /** A drone's upgrades as levels of the whole drone, each costing what all of them cost together. */
    private static ConfigurationSection together(YamlConfiguration drone, String file) {
        YamlConfiguration out = new YamlConfiguration();
        ConfigurationSection upgrades = drone.getConfigurationSection("groups.default.upgrades");
        out.createSection("1");
        for (String item : upgrades.getKeys(false)) {
            assertEquals("", upgrades.getString(item + ".2.permission", "") + upgrades.getString(item + ".3.permission", ""), file);
            assertFalse(upgrades.contains(item + ".1.cost"), file);
            assertFalse(upgrades.contains(item + ".4"), file);
            for (String level : List.of("1", "2", "3")) {
                ConfigurationSection step = upgrades.getConfigurationSection(item + "." + level);
                if (step == null) {
                    assertEquals("1", level, file + " " + item);
                    continue;
                }
                step.getKeys(false).stream().filter(k -> !k.equals("cost")).forEach(k -> out.set(level + "." + k, step.get(k)));
                if (!level.equals("1")) {
                    assertEquals(Set.of("money"), step.getConfigurationSection("cost").getKeys(false), file + " " + item);
                    out.set(level + ".cost.money", out.getInt(level + ".cost.money") + step.getInt("cost.money"));
                }
            }
        }
        return out;
    }

    @Test
    void theVersionIsFilledIn() {
        String version = bundled("plugin.yml").getString("version");
        assertNotNull(version);
        assertFalse(version.contains("$"), version);
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+"), version);
    }

    @Test
    void withoutAServerThereIsNoWallet() {
        assertSame(Wallet.NONE, VaultWallet.find(Logger.getLogger("test")));
        assertFalse(Wallet.NONE.active());
        assertFalse(Wallet.NONE.take(null, 5).ok());
        assertEquals("1,000", Wallet.plain(1000));
        assertEquals("12.50", Wallet.plain(12.5));
    }
}
