package tw.sunlittown.turrets.ammo;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.testkit.FakeDronePort;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AmmoTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(0, 64, 0);

    // the bundled ammo page: the bay starts at slot 9 (stacks in the order the turret uses them); the main menu's
    // ammo button is in slot 12
    static final int FIRST = 9, SECOND = 10, MAIN_AMMO = 12;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
    }

    AmmoService ammo() {
        return t.core.ammo();
    }

    long stock(Turret turret, String id) {
        return turret.ammoAccount().get(id);
    }

    void zombieAt(double x) {
        LivingEntity z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, 64, 0, 1000);
        t.platform.entities.add(z);
    }

    long shots() {
        return t.platform.effects.stream().filter(e -> e.startsWith("shoot")).count();
    }

    MenuView openAmmo(Mocks.TestPlayer p, Turret turret) {
        t.core.menus().open(p.player, turret, "ammo");
        return t.platform.openMenus.get(p.player);
    }

    void click(Mocks.TestPlayer p, int slot, boolean right, boolean shift) {
        MenuView v = t.platform.openMenus.get(p.player);
        assertNotNull(v.at(slot), "no button at " + slot);
        v.at(slot).click(new MenuClick(p.player, v, slot, right, shift));
    }

    @Test
    void aNewTurretComesWithItsStartingAmmo() {
        Turret turret = t.placeNew(bob, at);
        assertEquals(32, turret.ammo());
        assertEquals(32, stock(turret, AmmoCatalog.FREE), "starting ammo can't be taken out");
        assertEquals(256, ammo().capacity(turret, t.burst()));
    }

    @Test
    void firingUsesAmmoAndStopsWhenItRunsOut() {
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        for (int i = 0; i < 400; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(32, shots(), "one round per target hit, 32 rounds");
        assertEquals(0, turret.ammo());
        long notices = bob.messages.stream().filter(m -> m.contains("out of ammo")).count();
        assertEquals(1, notices, "the owner hears once, not every tick");
    }

    @Test
    void aVolleyIsCutToTheAmmoLeft() {
        t.edit("weapons/burst.yml", "  max-targets: 1\n", "  max-targets: 3\n");
        Turret turret = t.placeNew(bob, at);
        ammo().setByCommand(turret, 2);
        zombieAt(2);
        zombieAt(3);
        zombieAt(4);
        t.core.ticker().run();
        assertEquals(2, t.platform.hits.size());
        assertEquals(0, turret.ammo());
        t.platform.hits.clear();
        for (int i = 0; i < 20; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(0, t.platform.hits.size(), "no ammo, no shots");
    }

    @Test
    void roundsPerShotIsUsedPerTarget() {
        t.edit("weapons/burst.yml", "rounds-per-shot: 1", "rounds-per-shot: 5");
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        t.core.ticker().run();
        assertEquals(27, turret.ammo());
        ammo().setByCommand(turret, 4);
        for (int i = 0; i < 20; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(4, turret.ammo(), "4 rounds is less than one shot");
    }

    @Test
    void infiniteAmmoPermissionIsRememberedWhileTheOwnerIsOffline() {
        bob.with(AmmoService.PERM_INFINITE);
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(10, shots());
        assertEquals(32, turret.ammo(), "nothing used");
        t.platform.players.remove(bob.id);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(32, turret.ammo(), "still infinite while Bob is offline");

        t.edit("config.yml", "remember-offline-permission: true", "remember-offline-permission: false");
        assertFalse(ammo().isInfinite(turret));
        for (int i = 0; i < 200; i++) {
            t.core.ticker().runTicks(5);
        }
        assertTrue(turret.ammo() < 32, "now the offline owner's turret uses ammo");
    }

    @Test
    void anAdminCanMakeOneTurretInfinite() {
        Turret turret = t.placeNew(bob, at);
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        MenuView v = openAmmo(admin, turret);
        assertNotNull(v.at(8), "admins see the switch");
        click(admin, 8, false, false);
        assertTrue(ammo().isInfinite(turret));
        assertNull(openAmmo(bob, turret).at(8), "the owner doesn't");
        zombieAt(3);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(32, turret.ammo());
    }

    int amountAt(Mocks.TestPlayer p, int slot) {
        return t.platform.iconAmounts.get(t.platform.openMenus.get(p.player).at(slot).icon());
    }

    @Test
    void puttingInAndTakingOutThroughTheMenu() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        t.platform.putItem(bob.player, 1, "SPECTRAL_ARROW", null, 5);
        openAmmo(bob, turret);
        assertNull(t.platform.openMenus.get(bob.player).at(FIRST), "starting ammo is no item, so the bay is empty");
        click(bob, 47, false, false); // put all in
        assertEquals(52, turret.ammo(), "a spectral arrow is two rounds");
        assertEquals(10, stock(turret, "arrow"));
        assertEquals(10, stock(turret, "spectral"));
        assertEquals(10, amountAt(bob, FIRST));
        assertEquals(5, amountAt(bob, SECOND));

        click(bob, FIRST, false, false); // the whole stack
        assertEquals(Map.of("ARROW", 10), t.platform.receivedTotals(bob));
        assertEquals(42, turret.ammo());
        assertEquals(5, amountAt(bob, FIRST), "the spectral arrows moved up");

        bob.received.clear();
        click(bob, FIRST, true, false); // half
        assertEquals(Map.of("SPECTRAL_ARROW", 3), t.platform.receivedTotals(bob));
        assertEquals(2, amountAt(bob, FIRST));

        bob.received.clear();
        click(bob, 51, false, false); // take all out
        assertEquals(Map.of("SPECTRAL_ARROW", 2), t.platform.receivedTotals(bob));
        assertEquals(32, turret.ammo(), "only the starting ammo is left, and it stays");
        assertNull(t.platform.openMenus.get(bob.player).at(FIRST));
    }

    @Test
    void takingOutFromTheBayByStackHalfAndKind() {
        Turret turret = t.placeNew(bob, at);
        for (int slot = 0; slot < 3; slot++) {
            t.platform.putItem(bob.player, slot, "ARROW", null, 64);
        }
        ammo().depositAll(bob.player, turret);
        openAmmo(bob, turret);
        assertEquals(64, amountAt(bob, FIRST));
        assertEquals(64, amountAt(bob, SECOND));
        assertEquals(64, amountAt(bob, 11));
        click(bob, SECOND, true, false);
        assertEquals(Map.of("ARROW", 32), t.platform.receivedTotals(bob));
        assertEquals(32, amountAt(bob, 11), "the stacks close up");
        bob.received.clear();
        click(bob, 11, true, false);
        assertEquals(Map.of("ARROW", 16), t.platform.receivedTotals(bob), "half of the stack of 32");
        bob.received.clear();
        click(bob, FIRST, false, true); // shift: all of that kind
        assertEquals(Map.of("ARROW", 144), t.platform.receivedTotals(bob));
        assertEquals(32, turret.ammo());
    }

    @Test
    void roundsThatMakeNoWholeItemAreOnlyInTheInfo() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "SPECTRAL_ARROW", null, 1);
        ammo().depositAll(bob.player, turret);
        ammo().setByCommand(turret, 1); // half of a spectral arrow is left
        assertEquals(1, stock(turret, "spectral"));
        MenuView v = openAmmo(bob, turret);
        assertNull(v.at(FIRST));
        List<String> lore = t.platform.iconOf(v.at(4).icon()).lore();
        assertTrue(lore.stream().anyMatch(l -> l.endsWith("come out): 1")), lore.toString());
        assertTrue(lore.stream().anyMatch(l -> l.contains("spectral_arrow") && l.contains("2 rounds")), lore.toString());
    }

    @Test
    void onlyTheTaggedItemCountsForCustomAmmo() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", null, 5);
        assertEquals(0, ammo().depositAll(bob.player, turret));
        assertEquals(5, t.platform.carried(bob.player, "IRON_NUGGET", null), "plain nuggets stay");
        t.platform.putItem(bob.player, 1, "IRON_NUGGET", "shell", 2);
        assertEquals(2, ammo().depositAll(bob.player, turret));
        assertEquals(96, turret.ammo(), "two magazines of 32");
        assertEquals(5, t.platform.carried(bob.player, "IRON_NUGGET", null));
    }

    @Test
    void depositsStopAtTheCapacity() {
        Turret turret = t.placeNew(bob, at);
        for (int slot = 0; slot < 4; slot++) {
            t.platform.putItem(bob.player, slot, "ARROW", null, 64);
        }
        t.platform.putItem(bob.player, 4, "ARROW", null, 44);
        assertEquals(224, ammo().depositAll(bob.player, turret));
        assertEquals(256, turret.ammo());
        assertEquals(76, t.platform.carried(bob.player, "ARROW", null));
        assertEquals(0, ammo().depositAll(bob.player, turret));
        assertTrue(bob.lastMessage().contains("is full"), bob.lastMessage());
    }

    @Test
    void shiftClickingYourOwnInventoryPutsAmmoIn() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 3, "ARROW", null, 20);
        t.platform.putItem(bob.player, 4, "DIRT", null, 20);
        MenuView v = openAmmo(bob, turret);
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 57, false, true), 3);
        assertEquals(52, turret.ammo(), "shift-click puts in the stack");
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 58, false, true), 4);
        assertTrue(bob.lastMessage().contains("doesn't take"), bob.lastMessage());
        assertEquals(20, t.platform.carried(bob.player, "DIRT", null));
    }

    @Test
    void aTypeCanRefuseSomeAmmo() {
        t.edit("weapons/burst.yml", "    - spectral\n", "");
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "SPECTRAL_ARROW", null, 5);
        MenuView v = openAmmo(bob, turret);
        List<String> lore = t.platform.iconOf(v.at(4).icon()).lore();
        assertEquals(3, lore.stream().filter(l -> l.startsWith("- ")).count(), "arrow, shell and light only: " + lore);
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 54, false, true), 0);
        assertEquals(32, turret.ammo());
        assertEquals(5, t.platform.carried(bob.player, "SPECTRAL_ARROW", null));
    }

    @Test
    void onlyTheOwnerTakesAmmoOutByDefault() {
        t.edit("config.yml", "can-open-menu: false", "can-open-menu: true");
        Turret turret = t.place(bob, at);
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        tw.sunlittown.turrets.rule.TrustedList.add(turret, eve.id, "Eve");
        t.platform.putItem(eve.player, 0, "ARROW", null, 3);
        ammo().setByCommand(turret, 10);
        assertEquals(3, ammo().depositAll(eve.player, turret), "trusted players may put ammo in");
        assertEquals(0, ammo().withdrawAll(eve.player, turret));
        assertNull(openAmmo(eve, turret).at(51), "no take-all button for Eve");
        assertEquals(3, ammo().withdrawAll(bob.player, turret));
    }

    @Test
    void pickingUpGivesBackWhatWasPutIn() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        t.platform.putItem(bob.player, 1, "IRON_NUGGET", "shell", 1);
        ammo().depositAll(bob.player, turret);
        assertTrue(t.core.service().pickUp(bob.player, turret));
        Map<String, Integer> got = t.platform.receivedTotals(bob);
        assertEquals(10, got.get("ARROW"));
        assertEquals(1, got.get("ammo:shell"));
        assertEquals(2, got.size(), "the free starting ammo is not given");
    }

    @Test
    void breakingDropsWhatWasPutIn() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 70);
        ammo().depositAll(bob.player, turret);
        t.breakBlock(new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player));
        assertNull(t.core.turrets().byId(turret.id()));
        assertEquals(Map.of("ARROW", 70), t.platform.droppedTotals());
        assertEquals(2, t.platform.drops.stream().filter(d -> t.platform.madeItems.containsKey(d.item())).count(),
                "in stacks of 64");
    }

    @Test
    void ammoIsSavedWithTheTurret() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        t.core.stop();
        TestCore again = new TestCore(dir);
        Turret loaded = again.core.turrets().byId(turret.id());
        assertEquals(42, loaded.ammo());
        assertEquals(10, loaded.ammoAccount().get("arrow"));
        assertEquals(32, loaded.ammoAccount().get(AmmoCatalog.FREE));
    }

    @Test
    void ammoCanBeSwitchedOff() {
        t.edit("config.yml", "ammo:\n  # Switches ammo as a whole. When off, no turret needs ammo\n  enabled: true",
                "ammo:\n  # Switches ammo as a whole. When off, no turret needs ammo\n  enabled: false");
        Turret turret = t.placeNew(bob, at);
        t.core.menus().open(bob.player, turret, "main");
        assertNull(t.platform.openMenus.get(bob.player).at(MAIN_AMMO), "no ammo button");
        zombieAt(3);
        for (int i = 0; i < 400; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(100, shots());
    }

    @Test
    void aTypeWithoutAmmoNeverRunsOut() {
        t.edit("weapons/burst.yml", "  required: true", "  required: false");
        Turret turret = t.placeNew(bob, at);
        assertEquals(0, turret.ammo());
        zombieAt(3);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().runTicks(5);
        }
        assertEquals(10, shots());
    }

    @Test
    void theMainMenuLinksToTheAmmoPageAndBack() {
        Turret turret = t.placeNew(bob, at);
        t.core.menus().open(bob.player, turret, "main");
        MenuView v = t.platform.openMenus.get(bob.player);
        assertTrue(t.platform.iconOf(v.at(MAIN_AMMO).icon()).name().contains("32/256"));
        v.at(MAIN_AMMO).click(new MenuClick(bob.player, v, MAIN_AMMO, false, false));
        assertEquals("ammo", t.platform.openMenus.get(bob.player).page());
        click(bob, 49, false, false);
        assertEquals("main", t.platform.openMenus.get(bob.player).page());
        t.core.menus().open(bob.player, turret, "options");
        assertNull(t.platform.openMenus.get(bob.player).at(23), "no longer on the options page");
    }

    @Test
    void anOptionsPageThatStillHasTheAmmoButtonKeepsIt() {
        t.edit("menus.yml", "options:\n", "options:\n# own layout\n");
        t.edit("menus.yml", "    priority:\n", "    ammo:\n      slot: 23\n      material: ARROW\n    priority:\n");
        Turret turret = t.placeNew(bob, at);
        t.core.menus().open(bob.player, turret, "options");
        MenuView v = t.platform.openMenus.get(bob.player);
        v.at(23).click(new MenuClick(bob.player, v, 23, false, false));
        assertEquals("ammo", t.platform.openMenus.get(bob.player).page());
    }

    @Test
    void theAmmoBayPages() {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            items.append("  a").append(i).append(":\n    material: ARROW\n    custom: true\n    rounds: 1\n");
        }
        t.edit("ammo.yml", "items:\n  arrow:", "items:\n" + items + "  arrow:");
        t.edit("weapons/burst.yml", "  items:\n    - arrow\n    - spectral\n    - shell\n    - light\n", "  accept-all: true\n");
        Turret turret = t.placeNew(bob, at);
        for (int i = 0; i < 40; i++) {
            t.platform.putItem(bob.player, 0, "ARROW", "a" + i, 1);
            ammo().depositAll(bob.player, turret);
        }
        MenuView v = openAmmo(bob, turret);
        assertNotNull(v.at(53), "a next page");
        click(bob, 53, false, false);
        MenuView second = t.platform.openMenus.get(bob.player);
        assertEquals(1, second.pageIndex());
        // 36 stacks a page
        assertEquals(4, second.buttons().keySet().stream().filter(s -> s >= 9 && s < 45).count());
        click(bob, FIRST, false, false); // taking one keeps the page
        assertEquals(1, t.platform.openMenus.get(bob.player).pageIndex());
        assertEquals(3, t.platform.openMenus.get(bob.player).buttons().keySet().stream().filter(s -> s >= 9 && s < 45).count());
    }

    @Test
    void deletedAmmoKindsAreNotAddedBack() throws Exception {
        t.edit("weapons/burst.yml", "    - spectral\n", "");
        t.edit("weapons/slowness.yml", "    - spectral\n", "");
        t.edit("ammo.yml", "  spectral:\n    material: SPECTRAL_ARROW\n    rounds: 2\n", "");
        assertFalse(Files.readString(dir.resolve("ammo.yml")).contains("SPECTRAL_ARROW"));
        assertFalse(t.core.ammo().catalog().has("spectral"));
    }

    @Test
    void badAmmoSettingsAreReported() {
        t.edit("ammo.yml", "    material: SPECTRAL_ARROW", "    material: NOT_AN_ITEM");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("ammo.yml") && p.contains("items.spectral")), t.core.problems().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("burst") && p.contains("spectral")), "the type is told too");
        assertFalse(t.core.reloadErrors().isEmpty(), "and the reload is refused, so nothing takes more ammo meanwhile");
        assertTrue(t.core.ammo().catalog().has("spectral"), "the kinds in use stay");
    }

    @Test
    void theRemovalReasonDecidesWhatComesBack() {
        t.edit("config.yml", "return-on-pick-up: true", "return-on-pick-up: false");
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        t.core.service().pickUp(bob.player, turret);
        assertEquals(Map.of(), t.platform.receivedTotals(bob));
        assertEquals(TurretService.Removal.values().length, 3);
    }

    // ------------------------------------------------------------------ M05 acceptance (plan section 10.1, A01-A06)

    AmmoItem kind(String id) {
        return ammo().catalog().get(id);
    }

    /** A01: one stack of light boxes shared by a turret and a drone; each fires and pays from its own rounds. */
    @Test
    void a01OneStackFeedsATurretAndADroneEachFromItsOwnRounds() {
        Turret turret = t.placeNew(bob, at);
        ammo().setByCommand(turret, 0);
        FakeDronePort drones = new FakeDronePort();
        AmmoAccount drone = drones.drone(drones.add(bob.id, "machine_gun").unitId()).ammo;
        AmmoRules droneRules = new AmmoRules(true, List.of("light"), false, 1, 0);
        AmmoItem light = kind("light");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "light", 3);

        assertEquals(2, ammo().deposit(bob.player, turret, light, 2, -1));
        assertEquals(1, ammo().depositInto(bob.player, drone, 128, droneRules, light, 1, -1).items());
        assertEquals(0, t.platform.carried(bob.player, "IRON_NUGGET", "light"));
        assertEquals(64, turret.ammo());
        assertEquals(32, drone.total());

        zombieAt(3);
        t.fire();
        // the drone's firing loop comes in M07; it pays through the same ledger as the turret's volley did
        AmmoLedger.commit(drone, AmmoLedger.reserve(drone, "drone-shot", 1, droneRules, ammo().catalog()), 1);
        assertEquals(63, turret.ammo());
        assertEquals(31, drone.total());

        assertEquals(1, ammo().withdraw(bob.player, turret, light, 1));
        assertEquals(31, turret.ammo());
        assertEquals(31, drone.total(), "the drone's rounds are its own");
        assertEquals(Map.of("ammo:light", 1), t.platform.receivedTotals(bob));

        t.core.stop();
        TestCore again = new TestCore(dir);
        Turret loaded = again.core.turrets().byId(turret.id());
        assertEquals(31, loaded.ammo(), "the same after a restart");
        assertEquals(Map.of("light", 31L), loaded.ammoAccount().asMap());
    }

    /** A02: an item goes in whole or not at all. */
    @Test
    void a02AnItemGoesInWholeOrNotAtAll() {
        t.edit("turrets/burst.yml", "    max-ammo: 256\n", "    max-ammo: 128\n");
        Turret turret = t.placeNew(bob, at);
        ammo().setByCommand(turret, 100);
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "light", 1);
        assertEquals(0, ammo().deposit(bob.player, turret, kind("light"), 1, -1));
        assertEquals(100, turret.ammo());
        assertEquals(1, t.platform.carried(bob.player, "IRON_NUGGET", "light"), "the box isn't taken");
        assertTrue(bob.lastMessage().contains("full"), bob.lastMessage());
        ammo().setByCommand(turret, 96);
        t.platform.putItem(bob.player, 1, "IRON_NUGGET", "light", 5);
        assertEquals(1, ammo().depositAll(bob.player, turret));
        assertEquals(128, turret.ammo());
        assertEquals(5, t.platform.carried(bob.player, "IRON_NUGGET", "light"), "only one box of the six");
    }

    /** A05: whole items only, of the kind put in, never the free rounds, nothing given twice, the rest stays. */
    @Test
    void a05TakingOutKeepsEverythingAccountedFor() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        t.platform.putItem(bob.player, 1, "ARROW", null, 3);
        ammo().depositAll(bob.player, turret);
        assertEquals(99, turret.ammo());
        // fire 36 rounds: 32 free, the 3 arrows, then 1 round of a shell (plan section 4.1's example)
        ammo().setInfinite(turret, false);
        t.edit("weapons/burst.yml", "rounds-per-shot: 1", "rounds-per-shot: 36");
        zombieAt(3);
        t.fire();
        assertEquals(Map.of("shell", 63L), turret.ammoAccount().asMap());

        assertEquals(0, ammo().withdraw(bob.player, turret, kind("arrow"), 10), "shell rounds don't come out as arrows");
        assertEquals(1, ammo().withdraw(bob.player, turret, kind("shell"), 1));
        assertEquals(0, ammo().withdraw(bob.player, turret, kind("shell"), 1), "a second click finds no whole shell");
        assertEquals(31, turret.ammo(), "31 rounds stay and can still be fired");
        assertEquals(Map.of("ammo:shell", 1), t.platform.receivedTotals(bob));
        assertEquals(0, ammo().withdrawAll(bob.player, turret));
    }

    @Test
    void a05AFullInventoryKeepsTheAmmoInTheTurret() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 64);
        t.platform.putItem(bob.player, 1, "ARROW", null, 36);
        ammo().depositAll(bob.player, turret);
        for (int slot = 0; slot < 36; slot++) {
            t.platform.putItem(bob.player, slot, "DIRT", null, 64);
        }
        assertEquals(0, ammo().withdraw(bob.player, turret, kind("arrow"), 100));
        assertTrue(bob.lastMessage().contains("no room"), bob.lastMessage());
        assertEquals(132, turret.ammo(), "nothing left the turret");
        assertTrue(t.platform.drops.isEmpty(), "and nothing was dropped");

        t.platform.inventories.get(bob.id).remove(5); // one free slot: 64 arrows fit
        assertEquals(64, ammo().withdraw(bob.player, turret, kind("arrow"), 100));
        assertEquals(68, turret.ammo(), "the 36 arrows that didn't fit stay in");
        assertEquals(Map.of("ARROW", 64), t.platform.receivedTotals(bob));
    }

    @Test
    void a05TwoPeopleTakingOutAtOnceGetNoMoreThanWasPutIn() {
        Turret turret = t.placeNew(bob, at);
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 3);
        t.platform.putItem(bob.player, 1, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        int a = ammo().withdrawAll(bob.player, turret);
        int b = ammo().withdrawAll(admin.player, turret);
        int c = ammo().withdrawAll(bob.player, turret);
        assertEquals(13, a + b + c);
        Map<String, Integer> all = new java.util.HashMap<>(t.platform.receivedTotals(bob));
        t.platform.receivedTotals(admin).forEach((k, v) -> all.merge(k, v, Integer::sum));
        assertEquals(Map.of("ARROW", 10, "ammo:shell", 3), all);
        assertEquals(32, turret.ammo(), "the free starting rounds stay");
        assertEquals(Map.of(AmmoCatalog.FREE, 32L), turret.ammoAccount().asMap());
    }

    /** A06: only this plugin's real items count; a wrong, broken or foreign mark is never taken as ammo. */
    @Test
    void a06QuestionableItemsAreNeverAmmo() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putStack(bob.player, 0, new PlayerItems.Stack("ARROW", null, 5, true));            // renamed arrows
        t.platform.putStack(bob.player, 1, new PlayerItems.Stack("ARROW", "arrow", 5, true));         // a mark naming a plain kind
        t.platform.putStack(bob.player, 2, new PlayerItems.Stack("IRON_NUGGET", "bogus", 5, true));   // a mark naming no kind
        t.platform.putStack(bob.player, 3, new PlayerItems.Stack("IRON_NUGGET", null, 5, true, true)); // a broken mark
        t.platform.putStack(bob.player, 4, new PlayerItems.Stack("DIAMOND", "shell", 5, true));       // shell mark, wrong item
        assertEquals(0, ammo().depositAll(bob.player, turret));
        assertEquals(32, turret.ammo());
        for (int slot = 0; slot < 5; slot++) {
            assertNull(ammo().kindIn(bob.player, slot, t.burst()), "slot " + slot);
        }

        Turret siege = t.placeType(bob, "siege", TestCore.pos(10, 64, 0));
        ammo().setByCommand(siege, 0);
        t.platform.putItem(bob.player, 6, "IRON_NUGGET", "light", 2);
        assertEquals(0, ammo().depositAll(bob.player, siege), "same item as a shell, but a light box: siege doesn't take it");
        assertEquals(0, ammo().deposit(bob.player, siege, kind("light"), 2, -1));
        assertEquals(2, t.platform.carried(bob.player, "IRON_NUGGET", "light"));
    }

    @Test
    void a06BadNumbersAndUnknownKindsAreRefused() {
        t.edit("ammo.yml", "  arrow:\n    material: ARROW\n    rounds: 1\n", "  arrow:\n    material: ARROW\n    rounds: 2000000000\n");
        assertFalse(t.core.reloadErrors().isEmpty(), "too many rounds an item: the reload is refused");
        assertEquals(1, kind("arrow").rounds(), "the kinds in use stay");
        t.edit("ammo.yml", "rounds: 2000000000", "rounds: 1");
        t.edit("turrets/burst.yml", "    max-ammo: 256\n", "    max-ammo: 99999999999\n");
        assertFalse(t.core.reloadErrors().isEmpty(), "too big a capacity");
        t.edit("turrets/burst.yml", "    max-ammo: 99999999999\n", "    max-ammo: 256\n");
        t.edit("weapons/burst.yml", "    - arrow\n", "    - arow\n");
        assertFalse(t.core.reloadErrors().isEmpty(), "a misspelt kind");
        assertTrue(ammo().rules(t.burst()).order().contains("arrow"), "the rules in use stay: still arrows, never everything");
        t.edit("weapons/burst.yml", "    - arow\n", "");
        assertTrue(t.core.reloadErrors().isEmpty(), t.core.reloadErrors().toString());
        assertFalse(ammo().rules(t.burst()).accepts("arrow", ammo().catalog()));
    }

    @Test
    void a06PuttingATurretBackTenTimesGivesNothingTwice() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        for (int i = 0; i < 10; i++) {
            Turret now = t.core.turrets().at(at);
            assertTrue(t.core.service().pickUp(bob.player, now));
            org.bukkit.inventory.ItemStack back = bob.received.stream().filter(it -> t.platform.typeOf(it) != null)
                    .reduce((x, y) -> y).orElseThrow();
            bob.received.remove(back);
            t.platform.putBlock(at, "LODESTONE");
            t.placeBlock(new org.bukkit.event.block.BlockPlaceEvent(Mocks.block(at, Material.LODESTONE),
                    org.mockito.Mockito.mock(org.bukkit.block.BlockState.class), org.mockito.Mockito.mock(org.bukkit.block.Block.class),
                    back, bob.player, true));
            assertEquals(0, t.core.turrets().at(at).ammo(), "no new starting rounds, round " + i);
        }
        assertEquals(Map.of("ARROW", 10), t.platform.receivedTotals(bob).entrySet().stream()
                .filter(e -> !e.getKey().equals("LODESTONE")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                "the arrows came back once");
    }

    /** Plan section 4.4: rounds taken out are saved as gone before the items are handed over. */
    @Test
    void takenOutAmmoIsSavedBeforeItIsHandedOver() throws Exception {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        t.core.requestSave();
        t.core.storage().flush(1000);
        long[] storedWhenHanded = {-1};
        ammo().setBarrier(new AmmoService.SaveBarrier() {
            public boolean failing(java.util.UUID id) { return false; }
            public void saveThen(java.util.UUID id, java.util.UUID receiver, Runnable then, Runnable refused) {
                t.core.requestSave();
                t.core.storage().flush(1000);
                try {
                    storedWhenHanded[0] = t.core.storage().units().load(id).orElseThrow().totalAmmo();
                } catch (java.sql.SQLException e) {
                    throw new AssertionError(e);
                }
                assertTrue(t.platform.receivedTotals(bob).isEmpty(), "nothing handed over yet");
                then.run();
            }
        });
        assertEquals(10, ammo().withdraw(bob.player, turret, kind("arrow"), 10));
        assertEquals(32, storedWhenHanded[0], "the database had the turret without the arrows first");
        assertEquals(Map.of("ARROW", 10), t.platform.receivedTotals(bob));
    }

    /** The real barrier: the turret's write is in the database when the withdrawal returns; a failing database stops it. */
    @Test
    void takingOutWaitsWhileTheDatabaseIsFailing() throws Exception {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        assertEquals(4, ammo().withdraw(bob.player, turret, kind("arrow"), 4));
        assertEquals(38, t.core.storage().units().load(turret.id()).orElseThrow().totalAmmo(), "written before handing over");
        assertFalse(t.core.storage().queue().has("unit:" + turret.id()));

        tw.sunlittown.ironroost.store.WriteQueue.Op broken = new tw.sunlittown.ironroost.store.WriteQueue.Op() {
            public String key() { return "broken"; }
            public tw.sunlittown.ironroost.store.WriteResult run() throws java.sql.SQLException {
                throw new java.sql.SQLException("Communications link failure", "08S01");
            }
            public tw.sunlittown.ironroost.store.WriteQueue.Op merge(tw.sunlittown.ironroost.store.WriteQueue.Op newer) { return this; }
            public String describe() { return "broken"; }
        };
        t.core.storage().queue().add(broken);
        t.core.storage().queue().drain(true);
        assertTrue(t.core.storage().queue().failing());
        assertEquals(0, ammo().withdraw(bob.player, turret, kind("arrow"), 4));
        assertTrue(bob.lastMessage().contains("can't be saved"), bob.lastMessage());
        assertEquals(38, turret.ammo(), "nothing left the turret");
        assertEquals(Map.of("ARROW", 4), t.platform.receivedTotals(bob));
        t.core.storage().queue().cancel("broken");
    }

    /** The M04 review's point: from now on turrets hold real items, so a stop with the database down must not lose them. */
    @Test
    void ammoPutInWhileTheDatabaseIsDownSurvivesAStop() throws Exception {
        Turret turret = t.placeNew(bob, at);
        t.core.requestSave();
        t.core.storage().flush(1000);
        t.core.storage().queue().add(new tw.sunlittown.ironroost.store.WriteQueue.Op() {
            public String key() { return "aaa-down"; }
            public tw.sunlittown.ironroost.store.WriteResult run() throws java.sql.SQLException {
                throw new java.sql.SQLException("Communications link failure", "08S01");
            }
            public tw.sunlittown.ironroost.store.WriteQueue.Op merge(tw.sunlittown.ironroost.store.WriteQueue.Op newer) { return this; }
            public String describe() { return "down"; }
        });
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        assertEquals(10, ammo().depositAll(bob.player, turret));
        t.core.storage().setShutdownWait(300);
        t.core.stop();
        assertTrue(Files.exists(dir.resolve("data/pending-writes.dat")));

        TestCore again = new TestCore(dir);
        Turret loaded = again.core.turrets().byId(turret.id());
        assertEquals(42, loaded.ammo(), "the arrows put in while the database was down are there");
        assertEquals(10, loaded.ammoAccount().get("arrow"));
        assertFalse(Files.exists(dir.resolve("data/pending-writes.dat")));
    }

    /** Drone files are checked against ammo.yml the same way, with the same weapon (section 6.1's shared machine gun). */
    @Test
    void droneTypesReadTheirAmmoByTheSameRules() throws Exception {
        Files.createDirectories(dir.resolve("drones"));
        Files.writeString(dir.resolve("drones/mg.yml"), """
                id: mg
                weapon: burst
                ammo:
                  items: [light]
                levels:
                  1: {range: 10, max-ammo: 128, health: 50}
                """);
        t.core.reload();
        assertTrue(t.core.reloadErrors().isEmpty(), t.core.reloadErrors().toString());
        AmmoRules mg = t.core.droneAmmo().get("mg");
        assertEquals(List.of("light"), mg.order(), "its own list replaces the weapon's");
        assertTrue(mg.required(), "needing ammo comes from the weapon");
        assertTrue(ammo().rules(t.burst()).accepts("light", ammo().catalog()), "and the turret with that weapon takes it too");

        t.edit("drones/mg.yml", "items: [light]", "items: [lihgt]");
        assertTrue(t.core.reloadErrors().stream().anyMatch(e -> e.contains("drones/mg.yml") && e.contains("lihgt")),
                t.core.reloadErrors().toString());
        assertEquals(List.of("light"), t.core.droneAmmo().get("mg").order(), "refused: the rules in use stay");
    }

    // ------------------------------------------------------------------ review of M05

    /** Taking out every kind at once: an empty slot one kind fills is not counted again for the next kind. */
    @Test
    void takingOutEverythingCountsEachEmptySlotOnce() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 64);
        t.platform.putItem(bob.player, 1, "SPECTRAL_ARROW", null, 32);
        assertEquals(96, ammo().depositAll(bob.player, turret));
        for (int slot = 0; slot < 35; slot++) {
            t.platform.putItem(bob.player, slot, "DIRT", null, 64);
        }
        assertEquals(64, ammo().withdrawAll(bob.player, turret), "one empty slot: one stack of arrows");
        assertEquals(Map.of("ARROW", 64), t.platform.receivedTotals(bob).entrySet().stream()
                .filter(e -> !e.getKey().equals("DIRT")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        assertTrue(t.platform.drops.isEmpty(), "nothing dropped on the ground");
        assertEquals(64, stock(turret, "spectral"), "the spectral arrows that had no room stay in the turret");
    }

    /** Partly filled stacks of a kind still take that kind, beside the shared empty slots. */
    @Test
    void takingOutEverythingUsesEachKindsOwnStacksToo() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 64);
        t.platform.putItem(bob.player, 1, "ARROW", null, 10);
        t.platform.putItem(bob.player, 2, "SPECTRAL_ARROW", null, 20);
        assertEquals(94, ammo().depositAll(bob.player, turret));
        for (int slot = 0; slot < 36; slot++) {
            t.platform.putItem(bob.player, slot, "DIRT", null, 64);
        }
        t.platform.putItem(bob.player, 0, "ARROW", null, 54);          // room for 10 arrows on this stack
        t.platform.putItem(bob.player, 1, "SPECTRAL_ARROW", null, 60); // room for 4 spectral arrows on this one
        t.platform.inventories.get(bob.id).remove(2);                 // and one empty slot
        assertEquals(10 + 64 + 4, ammo().withdrawAll(bob.player, turret));
        assertTrue(t.platform.drops.isEmpty(), "everything fitted");
        assertEquals(16 * 2, stock(turret, "spectral"), "16 spectral arrows stay in");
        assertEquals(0, stock(turret, "arrow"));
    }

    /**
     * The server drops main-thread tasks once the plugin is being disabled, so items still waiting for their write
     * when the server stops are handed over by the stop itself, after the write, and only once.
     */
    @Test
    void itemsWaitingForTheirWriteAreHandedOverWhenTheServerStops() throws Exception {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        t.core.requestSave();
        t.core.storage().flush(1000);

        t.platform.holdAsync = true; // the write is slow: the server stops before it comes back
        assertEquals(10, ammo().withdraw(bob.player, turret, kind("arrow"), 10));
        assertFalse(t.platform.receivedTotals(bob).containsKey("ARROW"), "waiting for the write");
        t.core.stop();
        assertEquals(10, t.platform.receivedTotals(bob).get("ARROW"), "handed over by the stop");
        t.platform.holdAsync = false;
        for (Runnable r : List.copyOf(t.platform.heldAsync)) {
            r.run(); // the write task finishes late
        }
        assertEquals(10, t.platform.receivedTotals(bob).get("ARROW"), "and not a second time");

        TestCore again = new TestCore(dir);
        assertEquals(0, again.core.turrets().byId(turret.id()).ammoAccount().get("arrow"), "saved as taken out");
        again.core.stop();
    }

    /** The same for a turret taken down just before the stop: what it held comes out once. */
    @Test
    void aTurretTakenDownJustBeforeTheStopStillGivesItsAmmoBack() throws Exception {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        ammo().depositAll(bob.player, turret);
        t.core.requestSave();
        t.core.storage().flush(1000);

        t.platform.holdAsync = true;
        assertTrue(t.core.service().pickUp(bob.player, turret));
        assertFalse(t.platform.receivedTotals(bob).containsKey("ARROW"));
        t.core.stop();
        assertEquals(10, t.platform.receivedTotals(bob).get("ARROW"));
        t.platform.holdAsync = false;
        for (Runnable r : List.copyOf(t.platform.heldAsync)) {
            r.run();
        }
        assertEquals(10, t.platform.receivedTotals(bob).get("ARROW"));
        TestCore again = new TestCore(dir);
        assertNull(again.core.turrets().byId(turret.id()), "and the turret is gone for good");
        again.core.stop();
    }

    /** Plan section 4.2: a reload can't change what a kind in use is worth (2 shells must never come out as 63). */
    @Test
    void aReloadCantChangeWhatAKindIsWorth() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        ammo().depositAll(bob.player, turret);
        t.edit("ammo.yml", "    material: IRON_NUGGET\n    rounds: 32\n    custom: true\n    item-model: \"\"\n    glow: true\n",
                "    material: IRON_NUGGET\n    rounds: 1\n    custom: true\n    item-model: \"\"\n    glow: true\n");
        assertTrue(t.core.reloadErrors().stream().anyMatch(e -> e.contains("items.shell.rounds")), t.core.reloadErrors().toString());
        assertEquals(32, kind("shell").rounds(), "the kinds in use stay");
        assertEquals(2, ammo().withdrawAll(bob.player, turret), "two shells in, two shells out");

        t.edit("ammo.yml", "    rounds: 1\n    custom: true\n    item-model: \"\"\n    glow: true\n",
                "    rounds: 32\n    custom: true\n    item-model: \"\"\n    glow: true\n");
        assertTrue(t.core.reloadErrors().isEmpty(), t.core.reloadErrors().toString());
        t.edit("ammo.yml", "  arrow:\n    material: ARROW\n", "  arrow:\n    material: DIAMOND\n");
        assertTrue(t.core.reloadErrors().stream().anyMatch(e -> e.contains("items.arrow.material")), t.core.reloadErrors().toString());
        t.edit("ammo.yml", "  arrow:\n    material: DIAMOND\n", "  arrow:\n    material: ARROW\n");
        t.edit("ammo.yml", "items:\n", "items:\n  heavy:\n    material: IRON_INGOT\n    rounds: 64\n");
        assertTrue(t.core.reloadErrors().isEmpty(), "a new kind is fine: " + t.core.reloadErrors());
        assertEquals(64, kind("heavy").rounds());
    }

    private long emptyNotices() {
        return bob.messages.stream().filter(m -> m.contains("out of ammo")).count();
    }

    private void runUpkeep() {
        for (int i = 0; i < t.platform.repeating.size(); i++) {
            if (t.platform.repeatPeriods.get(i) == 20) {
                t.platform.repeating.get(i).run();
            }
        }
    }

    @Test
    void anOwnerWhoWasOfflineHearsAboutTheEmptyTurretWhenTheyAreBack() {
        Turret turret = t.placeNew(bob, at);
        ammo().setByCommand(turret, 1);
        t.platform.players.remove(bob.id);
        zombieAt(3);
        t.core.ticker().run();
        assertEquals(0, turret.ammo());
        runUpkeep();
        assertEquals(0, emptyNotices());

        t.platform.players.put(bob.id, bob.player);
        runUpkeep();
        runUpkeep();
        assertEquals(1, emptyNotices(), "told once");
    }

    @Test
    void aNoticeHeldBackByTheCooldownComesAfterIt() {
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        ammo().setByCommand(turret, 1);
        t.fire();
        assertEquals(1, emptyNotices());
        ammo().setByCommand(turret, 1);
        t.fire();
        runUpkeep();
        assertEquals(1, emptyNotices(), "not twice within the cooldown");

        t.platform.now += 3_600_000;
        runUpkeep();
        runUpkeep();
        assertEquals(2, emptyNotices());
    }

    @Test
    void aTurretRefilledBeforeTheOwnerIsBackSendsNoNotice() {
        Turret turret = t.placeNew(bob, at);
        ammo().setByCommand(turret, 1);
        t.platform.players.remove(bob.id);
        zombieAt(3);
        t.core.ticker().run();
        ammo().setByCommand(turret, 10);
        t.platform.players.put(bob.id, bob.player);
        runUpkeep();
        assertEquals(0, emptyNotices());
    }
}
