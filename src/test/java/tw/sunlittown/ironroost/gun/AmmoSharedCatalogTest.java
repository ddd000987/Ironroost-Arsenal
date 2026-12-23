package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.ammo.AmmoService;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** G03 (plan 3.1, V04): guns use the ammo kinds of ammo.yml, the same items drones and turrets take. */
class AmmoSharedCatalogTest {

    @TempDir
    Path dir;

    @Test
    void theBundledGunsUseTheNewAmmoKindsOfAmmoYml() {
        ReloadWorld r = new ReloadWorld(dir);
        for (String kind : List.of("pistol-round", "rifle-round", "shotgun-shell", "heavy-shell", "rocket",
                "energy-cell")) {
            AmmoItem a = r.kind(kind);
            assertNotNull(a, kind);
            assertTrue(a.custom(), kind + " is a marked item, not every item of its material");
            assertEquals(1, a.rounds(), kind);
        }
        assertEquals(List.of("rifle-round"), r.w.type("rifle").reload().ammo());
        assertEquals(List.of("pistol-round"), r.w.type("pistol").reload().ammo());
        assertEquals(List.of("pistol-round"), r.w.type("smg").reload().ammo());
        assertEquals(List.of("shotgun-shell"), r.w.type("shotgun").reload().ammo());
        assertEquals(List.of("rifle-round"), r.w.type("sniper").reload().ammo());
        assertEquals(4, r.w.type("sniper").reload().ammoPerShot(), "a sniper round costs four rifle rounds");
        assertEquals("rifle-round", r.w.guns().registry().get("rifle").newStack(java.util.UUID.randomUUID()).ammoId());
    }

    @Test
    void oneStackOfRoundsFeedsADroneAndAGunEachTakingItsOwn() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        AmmoService ammo = r.w.core.turrets().ammo();
        YamlConfiguration drone = new YamlConfiguration();
        drone.set("required", true);
        drone.set("items", List.of("rifle-round"));
        List<String> problems = new ArrayList<>();
        AmmoRules rules = r.catalog().rules(drone, "drones/test.yml", problems);
        assertTrue(problems.isEmpty(), problems.toString());
        AmmoAccount droneAmmo = AmmoAccount.empty();
        AmmoService.Exchange e = ammo.depositInto(r.ann.player, droneAmmo, 10, rules, r.kind("rifle-round"), 64, -1);
        assertEquals(AmmoLedger.Outcome.DONE, e.outcome());
        assertEquals(10, droneAmmo.total());
        assertEquals(30, r.carried("rifle-round"));
        r.reloadKey();
        r.ticks(80);
        assertEquals(30, r.memory().magazine());
        assertEquals(0, r.carried("rifle-round"), "the gun took the other 30");
        assertEquals(10, droneAmmo.total(), "the drone keeps its own 10");
        assertEquals(10, droneAmmo.get("rifle-round"));
    }

    @Test
    void aGunTakingTwoKindsLoadsTheOneThePlayerHasWhenEmpty() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.setItemMagazine(0);
        assertEquals("rifle-round", r.memory().ammoId());
        r.ammo("pistol-round", 20);
        r.reloadKey();
        r.ticks(20);
        assertEquals(10, r.memory().magazine());
        assertEquals("pistol-round", r.memory().ammoId(), "the first kind the player carries");
        assertEquals("pistol-round", r.item().ammoId());
        assertEquals(10, r.carried("pistol-round"));
    }

    @Test
    void aMagazineHoldingOneKindIsNeverToppedUpWithAnother() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.setItemMagazine(4); // 4 rifle rounds
        r.ammo("pistol-round", 20);
        assertEquals(GunReloading.Start.NO_AMMO,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("duo"), r.memory(), r.w.now()));
        assertEquals(20, r.carried("pistol-round"));
    }

    @Test
    void switchingAmmoGivesBackTheRoundsAsWholeItemsAfterTheItemIsEmptied() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.setItemMagazine(7);
        int writesBefore = r.w.port().writes.size();
        assertTrue(r.switchKey().handled());
        assertEquals("pistol-round", r.item().ammoId());
        assertEquals(0, r.item().magazine());
        assertEquals(0, r.memory().magazine());
        assertTrue(r.w.port().writes.size() > writesBefore, "the item was written");
        assertEquals(7, r.returned("rifle-round"), "7 rifle rounds back");
        r.tick(); // a second press in the same tick counts as the same press
        r.switchKey();
        assertEquals("rifle-round", r.item().ammoId());
        assertEquals(7, r.returned("rifle-round"), "an empty magazine gives nothing back");
        assertEquals(0, r.returned("pistol-round"));
    }

    @Test
    void switchingAmmoWhileTheItemCanNotBeWrittenChangesNothing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.setItemMagazine(7);
        r.w.port().failWrites = true;
        r.switchKey();
        r.w.port().failWrites = false;
        assertEquals(7, r.item().magazine());
        assertEquals("rifle-round", r.item().ammoId());
        assertEquals(0, r.returned("rifle-round"));
    }
}
