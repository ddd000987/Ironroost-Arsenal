package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
 * G06 review.
 * <ul>
 *   <li>A server that already has the gun ammo kinds in ammo.yml (written by a 1.1 test build before G06) gets their
 *   bundled {@code shop:} prices once on update, by the same step that adds new ammo kinds once. A price the owner wrote
 *   is never touched, and a price the owner deleted afterwards stays deleted.</li>
 * </ul>
 */
class G06ReviewTest {

    static final List<String> GUN_KINDS = AmmoUpgradeTest.GUN_KINDS;

    @TempDir
    Path dir;

    static YamlConfiguration bundledAmmo() {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = G06ReviewTest.class.getClassLoader().getResourceAsStream("ammo.yml")) {
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return y;
    }

    /** data/bundled-list-entries.txt as a 1.1 test build before G06 left it: every ammo kind, no shop prices. */
    void markKindsOffered(List<String> alsoSettings) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String kind : bundledAmmo().getConfigurationSection("items").getKeys(false)) {
            lines.add("ammo.yml:items." + kind);
        }
        lines.addAll(alsoSettings);
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data/bundled-list-entries.txt"), lines);
    }

    /** The bundled ammo.yml without the gun kinds' shop prices, as such a build wrote it. */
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
    void kindsTheServerAlreadyHasGetTheirBundledPricesOnUpdate() throws Exception {
        YamlConfiguration ammo = ammoWithoutPrices();
        ammo.set("items.rifle-round.glow", true); // the owner's own change
        Files.writeString(dir.resolve("ammo.yml"), ammo.saveToString());
        markKindsOffered(List.of());

        GunWorld w = new GunWorld(dir, List.of(), true);
        assertEquals(List.of(), w.core.turrets().reloadErrors());
        YamlConfiguration disk = onDisk();
        YamlConfiguration bundled = bundledAmmo();
        for (String kind : GUN_KINDS) {
            String key = "items." + kind + ".shop";
            assertEquals(bundled.getInt(key + ".amount"), disk.getInt(key + ".amount"), kind);
            assertEquals(bundled.getDouble(key + ".cost.money"), disk.getDouble(key + ".cost.money"), 1e-9, kind);
            assertTrue(w.guns().shop().ammo().containsKey(kind), kind + " is on sale at once");
        }
        assertTrue(disk.getBoolean("items.rifle-round.glow"), "the owner's change stays");
        assertEquals("GOLD_NUGGET", disk.getString("items.rifle-round.material"));
        assertFalse(disk.isConfigurationSection("items.light.shop"), "kinds without a bundled price get none");
        String marker = Files.readString(dir.resolve("data/bundled-list-entries.txt"));
        assertTrue(marker.contains("ammo.yml:items.rifle-round.shop"), marker);
    }

    @Test
    void aPriceTheOwnerWroteOrDeletedIsTheirs() throws Exception {
        YamlConfiguration ammo = ammoWithoutPrices();
        ammo.set("items.rifle-round.shop.amount", 10);
        ammo.set("items.rifle-round.shop.cost.items.IRON_INGOT", 2); // items only: no money may be added to it
        Files.writeString(dir.resolve("ammo.yml"), ammo.saveToString());
        markKindsOffered(List.of("ammo.yml:items.pistol-round.shop")); // offered before, then deleted by the owner

        GunWorld w = new GunWorld(dir, List.of(), true);
        YamlConfiguration disk = onDisk();
        assertEquals(10, disk.getInt("items.rifle-round.shop.amount"));
        assertEquals(2, disk.getInt("items.rifle-round.shop.cost.items.IRON_INGOT"));
        assertFalse(disk.contains("items.rifle-round.shop.cost.money"), "the bundled money isn't added to their price");
        assertTrue(w.guns().shop().ammo().get("rifle-round").cost().stream().noneMatch(MoneyCost.class::isInstance));
        assertFalse(disk.contains("items.pistol-round.shop"), "a price they deleted isn't put back");
        assertFalse(w.guns().shop().ammo().containsKey("pistol-round"));
        assertTrue(disk.isConfigurationSection("items.sniper-round.shop"));

        // they stop selling sniper rounds: the price stays gone through reloads
        YamlConfiguration edited = onDisk();
        edited.set("items.sniper-round.shop", null);
        Files.writeString(dir.resolve("ammo.yml"), edited.saveToString());
        w.core.turrets().reload();
        assertEquals(List.of(), w.core.turrets().reloadErrors());
        assertFalse(onDisk().contains("items.sniper-round.shop"));
        assertFalse(w.guns().shop().ammo().containsKey("sniper-round"));
        assertTrue(w.guns().shop().ammo().containsKey("rifle-round"));
    }

    @Test
    void aServerUpdatingFromOneZeroGetsTheKindsWithTheirPrices() throws Exception {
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
}
