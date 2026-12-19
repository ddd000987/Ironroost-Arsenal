package tw.sunlittown.turrets.ammo;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AmmoTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(0, 64, 0);

    // the bundled ammo page: arrow, spectral arrow and the custom shell in the first three list slots
    static final int ARROW = 9, SPECTRAL = 10, SHELL = 11, OPTIONS_AMMO = 23;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
    }

    AmmoService ammo() {
        return t.core.ammo();
    }

    long stock(Turret turret, String id) {
        return AmmoStock.of(turret).get(id);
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
        assertEquals(32, stock(turret, AmmoStock.FREE), "starting ammo can't be taken out");
        assertEquals(256, ammo().capacity(turret, t.burst()));
    }

    @Test
    void firingUsesAmmoAndStopsWhenItRunsOut() {
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        for (int i = 0; i < 400; i++) {
            t.core.ticker().run();
        }
        assertEquals(32, shots(), "one round per target hit, 32 rounds");
        assertEquals(0, turret.ammo());
        long notices = bob.messages.stream().filter(m -> m.contains("out of ammo")).count();
        assertEquals(1, notices, "the owner hears once, not every tick");
    }

    @Test
    void aVolleyIsCutToTheAmmoLeft() {
        t.edit("types/burst.yml", "    max-targets: 1\n    accuracy: 1.0\n    max-ammo: 256",
                "    max-targets: 3\n    accuracy: 1.0\n    max-ammo: 256");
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
            t.core.ticker().run();
        }
        assertEquals(0, t.platform.hits.size(), "no ammo, no shots");
    }

    @Test
    void roundsPerShotIsUsedPerTarget() {
        t.edit("types/burst.yml", "rounds-per-shot: 1", "rounds-per-shot: 5");
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        t.core.ticker().run();
        assertEquals(27, turret.ammo());
        ammo().setByCommand(turret, 4);
        for (int i = 0; i < 20; i++) {
            t.core.ticker().run();
        }
        assertEquals(4, turret.ammo(), "4 rounds is less than one shot");
    }

    @Test
    void infiniteAmmoPermissionIsRememberedWhileTheOwnerIsOffline() {
        bob.with(AmmoService.PERM_INFINITE);
        Turret turret = t.placeNew(bob, at);
        zombieAt(3);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().run();
        }
        assertEquals(10, shots());
        assertEquals(32, turret.ammo(), "nothing used");
        t.platform.players.remove(bob.id);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().run();
        }
        assertEquals(32, turret.ammo(), "still infinite while Bob is offline");

        t.edit("config.yml", "remember-offline-permission: true", "remember-offline-permission: false");
        assertFalse(ammo().isInfinite(turret));
        for (int i = 0; i < 200; i++) {
            t.core.ticker().run();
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
            t.core.ticker().run();
        }
        assertEquals(32, turret.ammo());
    }

    @Test
    void puttingInAndTakingOutThroughTheMenu() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        t.platform.putItem(bob.player, 1, "SPECTRAL_ARROW", null, 5);
        openAmmo(bob, turret);
        click(bob, ARROW, false, false);
        assertEquals(42, turret.ammo());
        assertEquals(0, t.platform.carried(bob.player, "ARROW", null));
        click(bob, SPECTRAL, false, true);
        assertEquals(52, turret.ammo(), "a spectral arrow is two rounds");
        assertEquals(10, stock(turret, "arrow"));
        assertEquals(10, stock(turret, "spectral"));

        click(bob, ARROW, true, false);
        assertEquals(Map.of("ARROW", 10), t.platform.receivedTotals(bob));
        assertEquals(42, turret.ammo());
        click(bob, ARROW, true, false);
        assertTrue(bob.lastMessage().contains("can come out"), bob.lastMessage());

        bob.received.clear();
        click(bob, 51, false, false); // take all out
        assertEquals(Map.of("SPECTRAL_ARROW", 5), t.platform.receivedTotals(bob));
        assertEquals(32, turret.ammo(), "only the starting ammo is left, and it stays");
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
    void clickingYourOwnInventoryPutsAmmoIn() {
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 3, "ARROW", null, 20);
        t.platform.putItem(bob.player, 4, "DIRT", null, 20);
        MenuView v = openAmmo(bob, turret);
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 57, true, false), 3);
        assertEquals(33, turret.ammo(), "right click puts in one");
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 57, false, false), 3);
        assertEquals(52, turret.ammo(), "left click puts in the stack");
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 58, false, false), 4);
        assertTrue(bob.lastMessage().contains("doesn't take"), bob.lastMessage());
        assertEquals(20, t.platform.carried(bob.player, "DIRT", null));
    }

    @Test
    void aTypeCanRefuseSomeAmmo() {
        t.edit("types/burst.yml", "    - spectral\n", "");
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "SPECTRAL_ARROW", null, 5);
        MenuView v = openAmmo(bob, turret);
        assertEquals(ARROW, v.buttons().keySet().stream().filter(s -> s >= 9 && s < 45).min(Integer::compare).orElseThrow());
        assertEquals(2, v.buttons().keySet().stream().filter(s -> s >= 9 && s < 45).count(), "arrow and shell only");
        t.core.menus().inventoryClick(new MenuClick(bob.player, v, 54, false, false), 0);
        assertEquals(32, turret.ammo());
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
        assertEquals(10, AmmoStock.of(loaded).get("arrow"));
        assertEquals(32, AmmoStock.of(loaded).get(AmmoStock.FREE));
    }

    @Test
    void ammoCanBeSwitchedOff() {
        t.edit("config.yml", "ammo:\n  # Switches ammo as a whole. When off, no turret needs ammo\n  enabled: true",
                "ammo:\n  # Switches ammo as a whole. When off, no turret needs ammo\n  enabled: false");
        Turret turret = t.placeNew(bob, at);
        t.core.menus().open(bob.player, turret, "options");
        assertNull(t.platform.openMenus.get(bob.player).at(OPTIONS_AMMO), "no ammo button");
        zombieAt(3);
        for (int i = 0; i < 400; i++) {
            t.core.ticker().run();
        }
        assertEquals(100, shots());
    }

    @Test
    void aTypeWithoutAmmoNeverRunsOut() {
        t.edit("types/burst.yml", "  required: true", "  required: false");
        Turret turret = t.placeNew(bob, at);
        assertEquals(0, turret.ammo());
        zombieAt(3);
        for (int i = 0; i < 40; i++) {
            t.core.ticker().run();
        }
        assertEquals(10, shots());
    }

    @Test
    void theOptionsPageLinksToTheAmmoPage() {
        Turret turret = t.placeNew(bob, at);
        t.core.menus().open(bob.player, turret, "options");
        MenuView v = t.platform.openMenus.get(bob.player);
        assertTrue(t.platform.iconOf(v.at(OPTIONS_AMMO).icon()).name().contains("32/256"));
        v.at(OPTIONS_AMMO).click(new MenuClick(bob.player, v, OPTIONS_AMMO, false, false));
        assertEquals("ammo", t.platform.openMenus.get(bob.player).page());
    }

    @Test
    void theAmmoListPages() {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            items.append("    a").append(i).append(":\n      material: ARROW\n      custom: true\n      rounds: 1\n");
        }
        t.edit("config.yml", "  items:\n    arrow:", "  items:\n" + items + "    arrow:");
        t.edit("types/burst.yml", "  items:\n    - arrow\n    - spectral\n    - shell\n", "  items: []\n");
        Turret turret = t.placeNew(bob, at);
        MenuView v = openAmmo(bob, turret);
        assertNotNull(v.at(53), "a next page");
        click(bob, 53, false, false);
        MenuView second = t.platform.openMenus.get(bob.player);
        assertEquals(1, second.pageIndex());
        assertEquals(44 - 36, second.buttons().keySet().stream().filter(s -> s >= 9 && s < 45).count());
    }

    @Test
    void deletedAmmoKindsAreNotAddedBack() throws Exception {
        t.edit("config.yml", "    spectral:\n      material: SPECTRAL_ARROW\n      rounds: 2\n", "");
        assertFalse(Files.readString(dir.resolve("config.yml")).contains("SPECTRAL_ARROW"));
        assertFalse(t.core.ammo().config().items().containsKey("spectral"));
    }

    @Test
    void badAmmoSettingsAreReported() {
        t.edit("config.yml", "      material: SPECTRAL_ARROW", "      material: NOT_AN_ITEM");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("ammo.items.spectral")), t.core.problems().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("'spectral'")), "the type is told too");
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
}
