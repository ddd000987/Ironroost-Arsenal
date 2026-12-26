package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.CommandAliases;
import tw.sunlittown.ironroost.papi.PlaceholderValues;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Edge cases of the drone shop, menus, commands and API.
 */
class DroneFeatureEdgeCasesTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    // ------------------------------------------------------------------ one click never buys two levels

    @Test
    void aClickOnAnUpgradeButtonDrawnForAnEarlierLevelBuysNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone laser = w.unlock(p, "laser");
        w.platform.wallet.set(p.player, 10_000);
        w.drones().menus().openUpgrades(p.player, "laser");
        MenuView first = w.platform.openMenus.get(p.player);
        int slot = 13; // the button of a type that goes up as a whole in the bundled menus.yml
        assertEquals("drone-upgrade", first.page());
        Button stale = first.at(slot);
        stale.click(new MenuClick(p.player, first, slot, false, false));
        assertEquals(2, laser.level());
        double after = w.platform.wallet.balance(p.player);
        // the second click of a double click (or a page left open) still reaches the button drawn for level 1
        stale.click(new MenuClick(p.player, first, slot, false, false));
        assertEquals(2, laser.level(), "one click never buys two levels");
        assertEquals(after, w.platform.wallet.balance(p.player), "nothing paid for it");
        // the page drawn again buys the next level as usual
        MenuView again = w.platform.openMenus.get(p.player);
        again.at(slot).click(new MenuClick(p.player, again, slot, false, false));
        assertEquals(3, laser.level());
    }

    // ------------------------------------------------------------------ an offline admin change says what it wrote

    @Test
    void anOfflineSetLevelReportsTheLevelItReallyWrote() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  permission-groups: []", "  permission-groups: [vip]");
        w.edit("drones/machine_gun.yml", "groups:\n  default:\n",
                "groups:\n  vip:\n    levels:\n      1:\n        range: 20\n      2:\n        range: 22\n      3:\n        range: 24\n      4:\n        range: 26\n  default:\n");
        assertEquals(4, w.drones().type("machine_gun").def().maxLevel("vip"));
        assertEquals(3, w.drones().type("machine_gun").def().maxLevel("default"));
        UUID id = UUID.randomUUID();
        w.platform.known.put("away", new Platform.KnownPlayer(id, "Away"));
        List<DronesCore.Answer> answers = new ArrayList<>();
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.UNLOCK, "machine_gun", null), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.GROUP, null, "vip"), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, "machine_gun", "9"), answers::add);
        DronesCore.Answer set = answers.getLast();
        assertEquals("admin.level-set", set.key());
        Map<Object, Object> ph = placeholders(set);
        Mocks.TestPlayer p = new Mocks.TestPlayer("Away", id);
        p.with(Mocks.DEFAULT_PERMS);
        w.rejoin(p);
        assertEquals(4, w.drones().player(id).drone("machine_gun").level(), "the vip group's top level was written");
        assertEquals(4, ph.get("level"), "and the admin is told that level");
    }

    private static Map<Object, Object> placeholders(DronesCore.Answer a) {
        Object[] p = a.placeholders();
        Map<Object, Object> m = new java.util.HashMap<>();
        for (int i = 0; i + 1 < p.length; i += 2) {
            m.put(p[i], p[i + 1]);
        }
        return m;
    }

    // ------------------------------------------------------------------ permissions made from file names

    @Test
    void permissionsMadeFromTypeAndGroupNamesAreDeclaredSoOperatorsDontHaveThemByDefault() {
        // on a real server a permission no plugin declared is true for every operator
        DroneWorld w = new DroneWorld(dir);
        for (String type : w.drones().types().keySet()) {
            assertEquals(Boolean.FALSE, w.platform.declaredPermissions.get("ironroost.arsenal.drone.ammo.infinite." + type),
                    "infinite ammo for " + type + " is nobody's by default (machine_gun is in plugin.yml)");
        }
        w.edit("config.yml", "  permission-groups: []", "  permission-groups: [vip]");
        assertEquals(Boolean.FALSE, w.platform.declaredPermissions.get("ironroost.arsenal.drone.group.vip"),
                "a permission group is nobody's by default, operators included");
    }

    // ------------------------------------------------------------------ command shortcuts never take a name

    @Test
    void aShortcutIsSkippedWhenAPluginEnabledLaterDeclaresTheName() throws Exception {
        PluginDescriptionFile other = new PluginDescriptionFile(new StringReader(
                "name: Drones\nversion: 1\nmain: x.Y\ncommands:\n  drones:\n    aliases: [bd]\n"));
        PluginDescriptionFile self = new PluginDescriptionFile(new StringReader(
                "name: Ironroost-Arsenal\nversion: 1\nmain: a.B\ncommands:\n  arsenal:\n    aliases: [ars]\n"));
        var taken = CommandAliases.declaredByOthers(List.of(self, other), "Ironroost-Arsenal");
        org.bukkit.configuration.file.YamlConfiguration c = new org.bukkit.configuration.file.YamlConfiguration();
        c.loadFromString("command-aliases:\n  enabled: true\n");
        List<String> warnings = new ArrayList<>();
        Map<String, String> plan = CommandAliases.plan(c.getConfigurationSection("command-aliases"),
                name -> false || taken.contains(name), warnings);
        assertFalse(plan.containsKey("bd"), "the other plugin's alias stays theirs even though it registers after us");
        assertFalse(plan.containsKey("drones"));
        assertTrue(plan.containsKey("st"));
        assertEquals(2, warnings.size(), warnings.toString());
    }

    // ------------------------------------------------------------------ placeholders

    @Test
    void thePlansPlaceholderNamesWork() {
        DroneWorld w = new DroneWorld(dir);
        PlaceholderValues v = new PlaceholderValues(w.core);
        Mocks.TestPlayer p = w.join("Pilot");
        assertEquals("", v.value(p.id, "active"));
        assertEquals("false", v.value(p.id, "parked"));
        Drone d = w.unlock(p);
        w.give(d, "light", 1);
        w.summon(p);
        d.setDamageTaken(10.5);
        assertEquals("machine_gun", v.value(p.id, "active"));
        assertEquals("default", v.value(p.id, "group"));
        assertEquals("29.5", v.value(p.id, "health"));
        assertEquals("40", v.value(p.id, "health_max"));
        assertEquals("74", v.value(p.id, "health_percent"));
        assertEquals("32", v.value(p.id, "ammo"));
        assertEquals("160", v.value(p.id, "ammo_max"));
        assertEquals("20", v.value(p.id, "ammo_percent"));
        int[] upgrades = w.drones().upgrades(w.drones().player(p.id), d);
        assertEquals(String.valueOf(upgrades[0]), v.value(p.id, "drone_upgrades"));
        assertEquals(String.valueOf(upgrades[1]), v.value(p.id, "drone_max_upgrades"));
        assertEquals("false", v.value(p.id, "parked"));
        assertEquals("false", v.value(p.id, "stationary"));
        w.drones().park(p.player);
        assertEquals("true", v.value(p.id, "parked"));
        w.burst(p, new BlockPos("world", 5, 64, 5));
        w.core.turrets().storage().queue().drain(true);
        assertEquals("1", v.value(p.id, "turrets"));
        v.value(p.id, "turrets_total"); // the first asks the database in the background
        assertEquals("1", v.value(p.id, "turrets_total"));
        assertTrue(PlaceholderValues.NAMES.containsAll(List.of("active", "group", "health", "health_max", "health_percent", "ammo",
                "ammo_max", "ammo_percent", "parked", "stationary", "turrets", "turrets_total")));
    }

    // ------------------------------------------------------------------ the API is only the api package

    @Test
    void theApiAndAnAddonUsingItNeedNothingOutsideTheApiPackage() throws IOException {
        List<String> bad = new ArrayList<>();
        try (Stream<Path> files = Stream.concat(Files.walk(Path.of("src/main/java/tw/sunlittown/ironroost/api")),
                Files.walk(Path.of("src/test/java/com/example/irtest")))) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                if (List.of("ExternalApiTest.java", "ApiGunTest.java", "ApiActionsTest.java", "ApiTurretsTest.java").contains(f.getFileName().toString())) {
                    continue; // the tests that start the server around the addons
                }
                for (String line : Files.readAllLines(f)) {
                    if (line.startsWith("import ") && !Arrays.asList("java.", "org.bukkit.", "net.kyori.", "org.jetbrains.",
                            "tw.sunlittown.ironroost.api.").stream().anyMatch(ok -> line.replace("import static ", "import ")
                            .startsWith("import " + ok))) {
                        bad.add(f.getFileName() + ": " + line);
                    }
                }
            }
        }
        assertEquals(List.of(), bad);
    }

    // ------------------------------------------------------------------ a price that can't be read is never free

    @Test
    void aDronePriceWithAPartThatCantBeReadCantBePaidInsteadOfBeingFree() {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("drones/laser.yml", "  cost:\n    money: 150\n", "  cost:\n    money: lots\n");
        assertTrue(problems.stream().anyMatch(x -> x.contains("shop.cost")), problems.toString());
        Mocks.TestPlayer p = w.join("Buyer");
        w.platform.wallet.set(p.player, 500);
        assertEquals("shop.payment-unavailable", w.drones().buy(p.player, "laser").key());
        assertNull(w.drones().player(p.id).drone("laser"));
        assertEquals(500, w.platform.wallet.balance(p.player));
    }

    @Test
    void aTurretLevelPriceWithAPartThatCantBeReadCantBePaidInsteadOfBeingFree() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("turrets/burst.yml", "    cost:\n      items:\n        IRON_INGOT: 16\n        REDSTONE: 8\n", "    cost:\n      gems: 5\n");
        Mocks.TestPlayer p = w.join("Owner");
        Turret t = w.burst(p, new BlockPos("world", 5, 64, 5));
        assertFalse(w.core.turrets().upgrades().upgrade(p.player, t));
        assertEquals(1, t.level(), "an unknown kind of price makes the level unbuyable, not free");
    }

    @SuppressWarnings("unused")
    private static TurretCommand unused;
}
