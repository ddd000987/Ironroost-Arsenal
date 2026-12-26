package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.upgrade.MoneyCost;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Gun shop prices and wear when files or settings change.
 * <ul>
 *   <li>An ammo kind a newer version added comes with its bundled {@code shop:} price. A price the owner wrote is never
 *   touched, and one they deleted stays deleted.</li>
 *   <li>A gun made while its type didn't wear out starts full, not worn out, when the owner later gives the type a
 *   durability.</li>
 * </ul>
 */
class GunPriceUpdateTest {

    static final List<String> GUN_KINDS = AmmoUpgradeTest.GUN_KINDS;

    @TempDir
    Path dir;

    static YamlConfiguration bundledAmmo() {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = GunPriceUpdateTest.class.getClassLoader().getResourceAsStream("ammo.yml")) {
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return y;
    }

    /** data/bundled-list-entries.txt with every ammo kind: they were all offered before. */
    void markKindsOffered() throws IOException {
        List<String> lines = new ArrayList<>();
        for (String kind : bundledAmmo().getConfigurationSection("items").getKeys(false)) {
            lines.add("ammo.yml:items." + kind);
        }
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data/bundled-list-entries.txt"), lines);
    }

    /** The bundled ammo.yml without the gun kinds' shop prices: the owner deleted them. */
    static YamlConfiguration ammoWithoutPrices() {
        YamlConfiguration y = bundledAmmo();
        for (String kind : GUN_KINDS) {
            assertTrue(y.isConfigurationSection("items." + kind + ".shop"), kind + " has a bundled price");
            y.set("items." + kind + ".shop", null);
        }
        return y;
    }

    YamlConfiguration onDisk() {
        return YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile());
    }

    @Test
    void aPriceTheOwnerWroteOrDeletedIsTheirs() throws Exception {
        YamlConfiguration ammo = ammoWithoutPrices();
        ammo.set("items.rifle-round.shop.amount", 10);
        ammo.set("items.rifle-round.shop.cost.items.IRON_INGOT", 2); // items only: no money may be added to it
        Files.writeString(dir.resolve("ammo.yml"), ammo.saveToString());
        markKindsOffered();

        GunWorld w = new GunWorld(dir, List.of(), true);
        YamlConfiguration disk = onDisk();
        assertEquals(10, disk.getInt("items.rifle-round.shop.amount"));
        assertEquals(2, disk.getInt("items.rifle-round.shop.cost.items.IRON_INGOT"));
        assertFalse(disk.contains("items.rifle-round.shop.cost.money"), "the bundled money isn't added to their price");
        assertTrue(w.guns().shop().ammo().get("rifle-round").cost().stream().noneMatch(MoneyCost.class::isInstance));
        assertFalse(disk.contains("items.pistol-round.shop"), "a price they deleted isn't put back");
        assertFalse(w.guns().shop().ammo().containsKey("pistol-round"));

        // it stays gone through reloads
        w.core.turrets().reload();
        assertEquals(List.of(), w.core.turrets().reloadErrors());
        assertFalse(onDisk().contains("items.shotgun-shell.shop"));
        assertFalse(w.guns().shop().ammo().containsKey("shotgun-shell"));
        assertTrue(w.guns().shop().ammo().containsKey("rifle-round"));
    }

    @Test
    void newAmmoKindsComeWithTheirPrices() throws Exception {
        Files.writeString(dir.resolve("ammo.yml"), AmmoUpgradeTest.ammoWithout(GUN_KINDS));
        List<String> lines = new ArrayList<>();
        for (String kind : bundledAmmo().getConfigurationSection("items").getKeys(false)) {
            if (!GUN_KINDS.contains(kind)) {
                lines.add("ammo.yml:items." + kind);
            }
        }
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data/bundled-list-entries.txt"), lines);

        GunWorld w = new GunWorld(dir, List.of(), true);
        for (String kind : GUN_KINDS) {
            assertTrue(onDisk().isConfigurationSection("items." + kind + ".shop"), kind);
            assertTrue(w.guns().shop().ammo().containsKey(kind), kind);
        }
    }

    // ------------------------------------------------------------------ wear switched on later

    static final String PLAIN = """
            display-name: "<gray>Plain Gun"
            shoot:
              mode: semi
              delay-between-shots: 1
              projectile-speed: 100
              projectile: {range: 100, trail: ""}
            reload: {magazine: 50, ammo: none}
            durability: 0
            """;

    @Test
    void gunsMadeBeforeTheTypeWoreOutStartFullWhenItDoes() throws IOException {
        GunWorld w = new GunWorld(dir, List.<String[]>of(new String[] {"plain.yml", PLAIN}), true);
        Mocks.TestPlayer ann = w.join("Ann");
        w.hold(ann, "plain", 1); // a second one, not in hand
        w.hold(ann, "plain", 0);
        GunStack before = w.guns().holder(ann.player).current();
        assertEquals(GunStack.UNWORN, before.durability(), "no wear counted while the type doesn't wear out");

        GunShopTest.edit(dir, "guns/plain.yml", "durability: 0", "durability: 5");
        w.core.turrets().reload();
        assertEquals(List.of(), w.core.turrets().reloadErrors());
        assertEquals(5, w.guns().holder(ann.player).current().durability(), "the gun in hand starts full");
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(2);
        GunStack fired = w.guns().holder(ann.player).current();
        assertEquals(49, fired.magazine(), "it fires: it isn't worn out");
        assertEquals(4, fired.durability());
        assertEquals(4, w.core.guns().view(w.type("plain"), fired, false).durability());

        w.port().select(ann.player, 1);
        w.guns().keys().slotChanged(ann.player, 1);
        assertEquals(5, w.guns().holder(ann.player).current().durability(), "the other one starts full too");
        assertEquals(5, w.inSlot(ann, 1).durability(), "and its item says so");

        // switched off again: no wear is kept, and a later durability starts full once more
        GunShopTest.edit(dir, "guns/plain.yml", "durability: 5", "durability: 0");
        w.core.turrets().reload();
        assertEquals(GunStack.UNWORN, w.guns().holder(ann.player).current().durability());
        assertEquals(0, w.core.guns().view(w.type("plain"), w.guns().holder(ann.player).current(), false).durability());
        assertEquals("never-wears", w.guns().repair().repairInHand(ann.player).key());
    }
}
