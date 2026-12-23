package tw.sunlittown.ironroost.text;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.gun.GunLook;
import tw.sunlittown.ironroost.gun.GunStack;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.ironroost.shop.ShopMenus;
import tw.sunlittown.ironroost.testkit.FakeGunPort;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.type.TurretType;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** Focused tests for {@link UnitDescriptions} across guns, turrets, drones, shops and both languages. */
class UnitDescriptionsTest {

    @TempDir
    Path dir;

    FakePlatform platform;
    FakeGunPort gunPort;
    IronroostCore core;
    Mocks.TestPlayer ann;

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        tw.sunlittown.turrets.testkit.RetiredUnits.drones(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        gunPort = (FakeGunPort) core.guns().port();
        core.start();
        ann = Mocks.player(platform, "Ann");
        core.playerJoined(ann.id);
        core.guns().playerJoined(ann.player);
    }

    @AfterEach
    void stop() {
        core.stop();
    }

    private List<String> plain(List<Component> lines) {
        return lines.stream().map(Lang::plain).toList();
    }

    private void edit(String file, String from, String to) throws IOException {
        Path f = dir.resolve(file);
        String text = Files.readString(f).replace("\r\n", "\n");
        assertTrue(text.contains(from), file + " has " + from);
        Files.writeString(f, text.replace(from, to));
    }

    private static YamlConfiguration bundled(String path) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(UnitDescriptionsTest.class.getClassLoader().getResourceAsStream(path), path),
                StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ 1. both languages complete

    @Test
    void bothLanguagesHaveAllGunTurretDroneDescriptionsAndStats() {
        List<String> turrets = List.of("machine_gun", "rapid", "siege", "slowness", "healing", "poison-example");
        List<String> drones = List.of("machine_gun", "laser", "healing", "mortar", "faf_missile", "shield_generator");

        for (String code : List.of("en_us", "zh_tw")) {
            YamlConfiguration y = bundled("lang/" + code + ".yml");
            String goodFor = code.equals("en_us") ? "Good for:" : "適合：";

            for (String file : GunsCore.BUNDLED_GUNS) {
                String id = file.endsWith(".yml") ? file.substring(0, file.length() - 4) : file;
                List<String> lore = y.getStringList("gun-types." + id + ".lore");
                assertEquals(3, lore.size(), code + " gun-types." + id + ".lore has 3 lines");
                assertTrue(Lang.plain(Lang.parse(lore.get(2))).startsWith(goodFor),
                        code + " gun " + id + " ends with " + goodFor);
            }
            for (String id : turrets) {
                List<String> lore = y.getStringList("turret-types." + id + ".lore");
                assertEquals(3, lore.size(), code + " turret-types." + id + ".lore has 3 lines");
                assertTrue(Lang.plain(Lang.parse(lore.get(2))).startsWith(goodFor),
                        code + " turret " + id + " ends with " + goodFor);
            }
            for (String id : drones) {
                assertFalse(y.getString("drone-types." + id + ".name", "").isBlank(),
                        code + " drone-types." + id + ".name");
                List<String> lore = y.getStringList("drone-types." + id + ".lore");
                assertEquals(3, lore.size(), code + " drone-types." + id + ".lore has 3 lines");
                assertTrue(Lang.plain(Lang.parse(lore.get(2))).startsWith(goodFor),
                        code + " drone " + id + " ends with " + goodFor);
            }
            assertNotNull(y.getConfigurationSection("unit-stats"), code + " has unit-stats");
        }
    }

    // ------------------------------------------------------------------ 2. numbers follow changed config

    @Test
    void gunStatsFollowChangedConfigValues() throws Exception {
        GunType rifle = core.guns().registry().get("rifle");
        List<String> before = plain(core.guns().look(rifle).lore());
        assertTrue(before.stream().anyMatch(s -> s.contains("10.2") && s.contains("x2")), before.toString());
        assertTrue(before.stream().anyMatch(s -> s.contains("10/s")), before.toString());
        assertTrue(before.stream().anyMatch(s -> s.contains("30")), before.toString());
        assertTrue(before.contains("Durability: 3000"), before.toString());

        edit("guns/rifle.yml", "base: 10.2", "base: 15.5");
        edit("guns/rifle.yml", "magazine: 30", "magazine: 42");
        edit("guns/rifle.yml", "shots-per-second: 10", "shots-per-second: 14");
        edit("guns/rifle.yml", "durability: 3000", "durability: 2900");
        core.turrets().reload();

        rifle = core.guns().registry().get("rifle");
        List<String> shop = plain(core.guns().look(rifle).lore());
        assertTrue(shop.stream().anyMatch(s -> s.contains("15.5") && s.contains("x2")), shop.toString());
        assertTrue(shop.stream().anyMatch(s -> s.contains("14/s")), shop.toString());
        assertTrue(shop.stream().anyMatch(s -> s.contains("42")), shop.toString());
        assertTrue(shop.stream().anyMatch(s -> s.equals("Durability: 2900")), shop.toString());

        ItemStack item = core.guns().newItem(rifle);
        List<String> onItem = plain(gunPort.looks.get(item).lore());
        assertTrue(onItem.stream().anyMatch(s -> s.equals("Durability: 2900 / 2900")), onItem.toString());

        // Write-back updates current durability on the item without breaking identity
        GunStack worn = gunPort.data.get(item).withDurability(2874);
        gunPort.rewrite(item, worn);
        List<String> afterWear = plain(gunPort.looks.get(item).lore());
        assertTrue(afterWear.stream().anyMatch(s -> s.equals("Durability: 2874 / 2900")), afterWear.toString());

        // no line for a gun that never wears, nor for any gun with wear switched off
        edit("config.yml", "  durability:\n    enabled: true", "  durability:\n    enabled: false");
        core.turrets().reload();
        assertNoDurability(core.guns().registry().get("rifle"));
        edit("config.yml", "  durability:\n    enabled: false", "  durability:\n    enabled: true");
        edit("guns/rifle.yml", "durability: 2900", "durability: 0");
        core.turrets().reload();
        assertNoDurability(core.guns().registry().get("rifle"));
    }

    private void assertNoDurability(GunType gun) {
        List<String> shop = plain(core.guns().look(gun).lore());
        List<String> onItem = plain(gunPort.looks.get(core.guns().newItem(gun)).lore());
        assertFalse(shop.stream().anyMatch(s -> s.contains("Durability:")), shop.toString());
        assertEquals(shop, onItem);
    }

    @Test
    void turretAndDroneStatsFollowChangedConfigValues() throws Exception {
        TurretType burst = core.turrets().types().get("burst");
        List<String> tBefore = plain(core.turrets().turretDescription(burst, 1));
        assertTrue(tBefore.stream().anyMatch(s -> s.equals("Range: 12 blocks")), tBefore.toString());
        assertTrue(tBefore.stream().anyMatch(s -> s.equals("Health: 40")), tBefore.toString());

        edit("turrets/burst.yml", "    range: 12", "    range: 19");
        edit("turrets/burst.yml", "    health: 40", "    health: 95");
        edit("drones/machine_gun.yml", "wear-every-rounds: 15", "wear-every-rounds: 25");
        edit("drones/machine_gun.yml", "        range: 10", "        range: 17");
        core.turrets().reload();

        burst = core.turrets().types().get("burst");
        List<String> tAfter = plain(core.turrets().turretDescription(burst, 1));
        assertTrue(tAfter.stream().anyMatch(s -> s.equals("Range: 19 blocks")), tAfter.toString());
        assertTrue(tAfter.stream().anyMatch(s -> s.equals("Health: 95")), tAfter.toString());

        DroneType mg = core.drones().type("machine_gun");
        List<String> dAfter = plain(core.drones().droneDescription(mg, "default", 1));
        assertTrue(dAfter.stream().anyMatch(s -> s.equals("Range: 17 blocks")), dAfter.toString());
        assertTrue(dAfter.stream().anyMatch(s -> s.equals("Firing wear: 1 HP / 25 shots")), dAfter.toString());
    }

    // ------------------------------------------------------------------ 3. inapplicable lines omitted

    @Test
    void inapplicableLinesAreLeftOutForSpecialUnits() {
        // Shotgun pellets format: "10 x 10.8"
        List<String> shotgun = plain(core.guns().look(core.guns().registry().get("shotgun")).lore());
        assertTrue(shotgun.stream().anyMatch(s -> s.contains("10 x 10.8")), shotgun.toString());

        // Knife: no magazine, no ammo, no durability
        List<String> knife = plain(core.guns().look(core.guns().registry().get("knife")).lore());
        assertTrue(knife.stream().anyMatch(s -> s.startsWith("Damage:")), knife.toString());
        assertTrue(knife.stream().anyMatch(s -> s.equals("Range: 3 blocks")), knife.toString());
        assertFalse(knife.stream().anyMatch(s -> s.startsWith("Magazine:")), knife.toString());
        assertFalse(knife.stream().anyMatch(s -> s.startsWith("Ammo:")), knife.toString());

        // Grenade: damage, radius, fuse; no magazine or ammo
        List<String> grenade = plain(core.guns().look(core.guns().registry().get("grenade")).lore());
        assertTrue(grenade.stream().anyMatch(s -> s.equals("Damage: 19")), grenade.toString());
        assertTrue(grenade.stream().anyMatch(s -> s.startsWith("Radius:")), grenade.toString());
        assertTrue(grenade.stream().anyMatch(s -> s.equals("Fuse: 3s")), grenade.toString());
        assertFalse(grenade.stream().anyMatch(s -> s.startsWith("Magazine:")), grenade.toString());

        // Flashbang: radius and fuse, NO damage
        List<String> flash = plain(core.guns().look(core.guns().registry().get("flashbang")).lore());
        assertFalse(flash.stream().anyMatch(s -> s.startsWith("Damage:")), flash.toString());
        assertTrue(flash.stream().anyMatch(s -> s.equals("Radius: 8 blocks")), flash.toString());
        assertTrue(flash.stream().anyMatch(s -> s.equals("Fuse: 2s")), flash.toString());

        // Stim: heal only, no damage/magazine/ammo
        List<String> stim = plain(core.guns().look(core.guns().registry().get("stim")).lore());
        assertTrue(stim.stream().anyMatch(s -> s.equals("Heal: 8")), stim.toString());
        assertFalse(stim.stream().anyMatch(s -> s.startsWith("Damage:")), stim.toString());
        assertFalse(stim.stream().anyMatch(s -> s.startsWith("Magazine:")), stim.toString());

        // Healing turret: heal, no damage, no ammo
        TurretType healing = core.turrets().types().get("healing");
        List<String> hTurret = plain(core.turrets().turretDescription(healing, 1));
        assertTrue(hTurret.stream().anyMatch(s -> s.equals("Heal: 2")), hTurret.toString());
        assertFalse(hTurret.stream().anyMatch(s -> s.startsWith("Damage:")), hTurret.toString());
        assertFalse(hTurret.stream().anyMatch(s -> s.startsWith("Ammo:")), hTurret.toString());

        // Slowness turret: slowness effect line
        TurretType slow = core.turrets().types().get("slowness");
        List<String> sTurret = plain(core.turrets().turretDescription(slow, 1));
        assertTrue(sTurret.stream().anyMatch(s -> s.equals("Slowness: Lv.1 (3s)")), sTurret.toString());

        // Teleport drone: ammo per shot > 1, no damage, no firing wear
        DroneType tp = core.drones().type("teleport");
        List<String> tpLines = plain(core.drones().droneDescription(tp, "default", 1));
        assertFalse(tpLines.stream().anyMatch(s -> s.startsWith("Damage:")), tpLines.toString());
        assertFalse(tpLines.stream().anyMatch(s -> s.startsWith("Firing wear:")), tpLines.toString());
        assertTrue(tpLines.stream().anyMatch(s -> s.contains("(5/shot)")), tpLines.toString());

        // Shield drone: shield percentage range
        DroneType shield = core.drones().type("shield_generator");
        List<String> shLines = plain(core.drones().droneDescription(shield, "default", 1));
        assertTrue(shLines.stream().anyMatch(s -> s.equals("Shield: 20%-30%")), shLines.toString());
    }

    // ------------------------------------------------------------------ 4. shop and item show same block

    @Test
    void shopAndItemShowSameDescriptionBlock() {
        // Turret: shop entry starts with level-1 description, matching level-1 item
        TurretType burst = core.turrets().types().get("burst");
        List<String> expectedTurret = plain(core.turrets().turretDescription(burst, 1));
        ItemStack turretItem = core.turrets().service().newTurretItem(burst, 1, 1, ann.player);
        List<String> itemTexts = platform.itemTexts.get(turretItem);
        // itemTexts has [name, lore...]
        assertEquals(expectedTurret, itemTexts.subList(1, itemTexts.size()));

        core.shopMenus().open(ann.player, ShopMenus.Tab.TURRETS);
        MenuView turretView = platform.openMenus.get(ann.player);
        List<String> shopTurretLore = findShopEntryLore(turretView, "Burst Turret");
        assertNotNull(shopTurretLore, "Burst Turret is in turret shop");
        assertEquals(expectedTurret, shopTurretLore.subList(0, expectedTurret.size()),
                "turret shop starts with the same description block as the item");

        // Upgraded turret item shows its stored level's stats
        ItemStack lvl3 = core.turrets().service().newTurretItem(burst, 1, 3, ann.player);
        List<String> lvl3Texts = platform.itemTexts.get(lvl3);
        assertTrue(lvl3Texts.stream().anyMatch(s -> s.equals("Damage: 6")), lvl3Texts.toString());
        assertTrue(lvl3Texts.stream().anyMatch(s -> s.equals("Range: 16 blocks")), lvl3Texts.toString());

        // Drone: shop entry starts with level-1 description, followed by price/buy lines
        DroneType mg = core.drones().type("machine_gun");
        List<String> expectedDrone = plain(core.drones().droneDescription(mg, "default", 1));
        core.shopMenus().open(ann.player, ShopMenus.Tab.DRONES);
        MenuView droneView = platform.openMenus.get(ann.player);
        List<String> shopDroneLore = findShopEntryLore(droneView, "Machine Gun Drone");
        assertNotNull(shopDroneLore, "Machine Gun Drone is in drone shop");
        assertEquals(expectedDrone, shopDroneLore.subList(0, expectedDrone.size()),
                "drone shop starts with the drone description block");
        assertTrue(shopDroneLore.size() > expectedDrone.size(), "price/buy lines follow the description");

        // Gun: shop icon uses look(type).lore() followed by buy/price lines
        GunType rifle = core.guns().registry().get("rifle");
        List<String> expectedGun = plain(core.guns().look(rifle).lore());
        ItemStack gunItem = core.guns().newItem(rifle);
        List<String> onItem = plain(gunPort.looks.get(gunItem).lore());
        assertEquals(expectedGun, onItem.stream().map(l -> l.replace("3000 / 3000", "3000")).toList(),
                "the item says what the shop says, with its wear left");
    }

    private List<String> findShopEntryLore(MenuView view, String name) {
        for (int slot = 0; slot < 36; slot++) {
            Button b = view.at(slot);
            if (b == null) {
                continue;
            }
            FakePlatform.Icon ic = platform.icons.get(b.icon());
            if (ic != null && ic.name().equals(name)) {
                return ic.lore();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 5. custom types & file lore overrides

    @Test
    void fileLoreWinsForFlavourAndCustomTypeWithoutLangGetsStatsOnly() throws Exception {
        // File lore override on a turret keeps stat block underneath
        edit("turrets/burst.yml", "id: burst\n", "id: burst\nlore:\n  - '<white>Custom turret line.'\n");
        // Custom gun without lang entry gets stat block only (no leading blank line)
        String rifleText = Files.readString(dir.resolve("guns/rifle.yml")).replace("\r\n", "\n");
        Files.writeString(dir.resolve("guns/my-custom-gun.yml"), rifleText);
        core.turrets().reload();

        TurretType burst = core.turrets().types().get("burst");
        List<String> burstLines = plain(core.turrets().turretDescription(burst, 1));
        assertEquals("Custom turret line.", burstLines.get(0));
        assertEquals("", burstLines.get(1));
        assertTrue(burstLines.stream().anyMatch(s -> s.startsWith("Damage:")), burstLines.toString());

        GunType custom = core.guns().registry().get("my-custom-gun");
        assertNotNull(custom);
        List<String> customLines = plain(core.guns().look(custom).lore());
        assertFalse(customLines.isEmpty());
        assertTrue(customLines.get(0).startsWith("Damage:"), "no leading blank line when flavour is empty: " + customLines);
    }

    // ------------------------------------------------------------------ 6. stacking identical turret items

    @Test
    void identicalTurretItemsHaveIdenticalLoreAndCanStack() {
        TurretType burst = core.turrets().types().get("burst");
        ItemStack a = core.turrets().service().newTurretItem(burst, 1, 1, ann.player);
        ItemStack b = core.turrets().service().newTurretItem(burst, 1, 1, ann.player);
        assertEquals(platform.itemTexts.get(a), platform.itemTexts.get(b),
                "two level-1 turret items have identical name and lore");
        assertEquals(platform.typeOf(a), platform.typeOf(b));
        assertEquals(platform.levelOf(a), platform.levelOf(b));

        ItemStack c = core.turrets().service().newTurretItem(burst, 1, 3, ann.player);
        ItemStack d = core.turrets().service().newTurretItem(burst, 1, 3, ann.player);
        assertEquals(platform.itemTexts.get(c), platform.itemTexts.get(d),
                "two level-3 turret items have identical name and lore");
        assertNotEquals(platform.itemTexts.get(a), platform.itemTexts.get(c),
                "different levels show their own level stats");
    }
}
