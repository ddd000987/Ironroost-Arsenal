package tw.sunlittown.ironroost.drone;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.turrets.testkit.TestDrones;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The bundled drones and their weapons as a new server gets them. Checks what must hold for any balance, never a number. */
class BundledDronesTest {

    @TempDir
    Path dir;
    private DroneWorld w;

    private static final List<String> WEAPONS = List.of("machine_gun", "laser", "mortar", "faf_missile", "shield_generator");

    @BeforeEach
    void theBundledFiles() throws Exception {
        List<String> files = new ArrayList<>();
        TestDrones.IDS.forEach(id -> files.add("drones/" + id + ".yml"));
        WEAPONS.forEach(id -> files.add("weapons/" + id + ".yml"));
        for (String file : files) { // before the fake server puts the test drones there
            Files.createDirectories(dir.resolve(file).getParent());
            Files.writeString(dir.resolve(file), text(file));
        }
        w = new DroneWorld(dir);
    }

    private static String text(String file) throws Exception {
        try (InputStream in = BundledDronesTest.class.getClassLoader().getResourceAsStream(file)) {
            assertNotNull(in, file);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static YamlConfiguration yaml(String file) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text(file));
        return y;
    }

    @Test
    void allOfThemLoadWithoutProblemsAndNothingIsLeftOpen() throws Exception {
        assertEquals(List.of(), List.copyOf(w.core.turrets().problems()));
        for (String id : TestDrones.IDS) {
            assertNotNull(w.drones().type(id), id);
            assertEquals("drones/" + id + ".yml", w.drones().type(id).file());
            assertFalse(text("drones/" + id + ".yml").contains("PLACEHOLDER"), id);
            assertFalse(text("drones/" + id + ".yml").contains("\r"), id);
        }
        for (String id : WEAPONS) {
            assertNotNull(w.core.catalog().weapons().get(id), id);
            assertFalse(text("weapons/" + id + ".yml").contains("PLACEHOLDER"), id);
            assertFalse(text("weapons/" + id + ".yml").contains("\r"), id);
        }
        assertNotNull(w.core.turrets().types().get("machine_gun"), "the turret with the same weapon loads too");
        assertTrue(yaml("weapons/machine_gun.yml").getBoolean("ignore-hurt-cooldown"));
    }

    /** The lowest, average and highest of what one action does: damage, health given back or the share of a hit. */
    private static double[] effect(ResolvedStats s) {
        StatValues v = s.values();
        if (v.extra().containsKey("heal")) {
            return new double[] {v.extra("heal", 0), v.extra("heal", 0), v.extra("heal", 0)};
        }
        double average = v.damage() + v.bonusRollChance() * (v.damageMax() - v.damage()) / 2;
        return new double[] {v.damage(), average, v.damageMax()};
    }

    @Test
    void everyLevelIsBetterThanTheOneBelow() {
        for (String id : TestDrones.IDS) {
            int levels = w.drones().type(id).def().maxLevel("default");
            assertTrue(levels >= 2, id);
            for (int level = 1; level <= levels; level++) {
                ResolvedStats now = w.core.catalog().stats(UnitKind.DRONE, id, "default", level);
                String what = id + " level " + level;
                assertTrue(effect(now)[0] > 0 && now.health(0) > 0 && now.maxAmmo(0) > 0 && now.wearEveryRounds() > 0, what);
                if (level == 1) {
                    continue;
                }
                ResolvedStats before = w.core.catalog().stats(UnitKind.DRONE, id, "default", level - 1);
                double[] a = effect(before), b = effect(now);
                for (int i = 0; i < 3; i++) {
                    assertTrue(b[i] >= a[i], what + " does at least as much");
                }
                assertTrue(b[1] / now.cooldownTicks() > a[1] / before.cooldownTicks(), what + " does more over time");
                assertTrue(now.cooldownTicks() <= before.cooldownTicks(), what);
                assertTrue(now.range() >= before.range(), what);
                assertTrue(now.values().accuracy() >= before.values().accuracy(), what);
                assertTrue(now.values().maxTargets() >= before.values().maxTargets(), what);
                assertTrue(now.health(0) >= before.health(0), what);
                assertTrue(now.maxAmmo(0) >= before.maxAmmo(0), what);
                assertTrue(now.wearEveryRounds() >= before.wearEveryRounds(), what);
                for (String key : List.of("splash-radius", "push", "regen-amount")) {
                    assertTrue(now.values().extra(key, 0) >= before.values().extra(key, 0), what + " " + key);
                }
            }
        }
    }

    @Test
    void pricesRiseWithTheLevels() throws Exception {
        for (String id : TestDrones.IDS) {
            YamlConfiguration y = yaml("drones/" + id + ".yml");
            assertTrue(y.getBoolean("shop.enabled"), id);
            double last = y.getDouble("shop.cost.money");
            assertTrue(last > 0, id);
            ConfigurationSection levels = y.getConfigurationSection("groups.default.levels");
            for (int level = 2; level <= levels.getKeys(false).size(); level++) {
                double price = levels.getDouble(level + ".cost.money");
                assertTrue(price > last, id + " level " + level + ": " + price);
                last = price;
            }
        }
    }

    @Test
    void theShieldNeverTakesAWholeHit() {
        for (int level = 1; level <= w.drones().type("shield_generator").def().maxLevel("default"); level++) {
            assertTrue(effect(w.core.catalog().stats(UnitKind.DRONE, "shield_generator", "default", level))[2] < 1);
        }
    }
}
