package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.gun.reload.ActionType;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The reload key, the ammo it takes, money and free reloads, shell-by-shell loading, and reading reload: files. */
class ReloadTest {

    @TempDir
    Path dir;

    @Test
    void anEmptyRifleOpensLoadsAndClosesTakingItsRoundsFromTheInventory() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        assertTrue(r.reloadKey().handled());
        assertTrue(r.holder().reloading());
        r.ticks(64); // open 8 + load 57 - 1
        assertEquals(0, r.memory().magazine(), "the rounds go in when the load step ends");
        assertEquals(40, r.carried("rifle-round"), "and nothing is taken before");
        r.tick();
        assertEquals(30, r.memory().magazine());
        assertEquals(30, r.item().magazine(), "written to the item at once");
        assertFalse(r.holder().unwritten(r.memory().gunId()), "memory is what the item says");
        assertEquals(10, r.carried("rifle-round"));
        assertTrue(r.holder().reloading(), "the slide still closes");
        r.ticks(8);
        assertFalse(r.holder().reloading());
        assertFalse(r.holder().actionOpen(r.memory().gunId()));
    }

    @Test
    void aPartlyEmptyMagazineOnlyLoadsAndFillsWhatIsMissing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(25);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(56);
        assertEquals(25, r.memory().magazine());
        r.tick(); // no slide work with rounds left: 57 ticks
        assertEquals(30, r.memory().magazine());
        assertEquals(35, r.carried("rifle-round"));
        assertFalse(r.holder().reloading());
    }

    @Test
    void itLoadsWhatThePlayerHasAndTellsWhenThereIsNone() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        assertEquals(GunReloading.Start.NO_AMMO,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("rifle"), r.memory(), r.w.now()));
        assertTrue(r.lastBar().contains("Standard Ammo"), r.lastBar());
        assertFalse(r.holder().reloading());
        r.ammo("rifle-round", 12);
        r.reloadKey();
        r.ticks(80);
        assertEquals(12, r.memory().magazine());
        assertEquals(0, r.carried("rifle-round"));
    }

    @Test
    void aReloadIsShownByTheItemsBarOnly() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        r.ann.bars.clear();
        r.reloadKey();
        r.ticks(20);
        r.reloadKey(); // again while it runs
        r.ticks(100);
        assertEquals(30, r.memory().magazine());
        assertTrue(r.ann.bars.stream().allMatch(String::isEmpty), r.ann.bars.toString());
        assertFalse(r.ann.bars.isEmpty(), "the line about an empty magazine is cleared");
    }

    @Test
    void aFullMagazineIsNotReloadedAndAPlainItemIsNoAmmo() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        assertEquals(GunReloading.Start.FULL,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("rifle"), r.memory(), r.w.now()));
        r.setItemMagazine(0);
        r.w.platform.putItem(r.ann.player, 9, "GOLD_NUGGET", null, 64); // ordinary gold nuggets
        assertEquals(GunReloading.Start.NO_AMMO,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("rifle"), r.memory(), r.w.now()));
    }

    @Test
    void switchingSlotsStopsTheReloadAndTakesNothing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(30);
        r.w.port().select(r.ann.player, 1);
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        r.ticks(100);
        assertEquals(40, r.carried("rifle-round"));
        assertEquals(0, r.item().magazine());
        assertNull(r.holder().job());
    }

    @Test
    void ammoTakenOutDuringTheReloadIsNotLoaded() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(20);
        r.w.platform.takeSlot(r.ann.player, 9, 40);
        r.ticks(100);
        assertEquals(0, r.item().magazine());
        assertFalse(r.holder().reloading(), "the reload ends");
        assertTrue(r.ann.bars.stream().anyMatch(b -> b.contains("no Standard Ammo")), r.ann.bars.toString());
    }

    @Test
    void aGunThatCanNotBeWrittenGetsNothingAndTheItemsGoBack() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(25);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(56);
        r.w.port().failWrites = true;
        r.tick();
        r.w.port().failWrites = false;
        assertEquals(25, r.item().magazine());
        assertEquals(25, r.memory().magazine());
        assertEquals(40, r.carried("rifle-round") + r.returned("rifle-round"), "the 5 taken came back");
        assertFalse(r.holder().reloading());
    }

    @Test
    void moneyAmmoPaysPerRoundAndNeedsAnEconomy() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("cash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 32);
        double total = r.w.platform.wallet.total();
        r.reloadKey();
        r.ticks(6);
        assertEquals(6, r.memory().magazine(), "32 buys 6 rounds at 5");
        assertEquals(2, r.w.platform.wallet.balance(r.ann.player), 1e-9);
        assertEquals(total, r.w.platform.wallet.total(), 1e-9, "money only moved, none was made");
        r.w.platform.wallet.set(r.ann.player, 2);
        assertEquals(GunReloading.Start.NO_MONEY,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("cash"), r.memory(), r.w.now()));
        r.w.platform.wallet.active = false;
        assertEquals(GunReloading.Start.NO_ECONOMY,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("cash"), r.memory(), r.w.now()));
        assertEquals(List.of("cash"), r.w.guns().reloading().moneyGunsWithoutEconomy());
    }

    @Test
    void aGunWithoutAmmoReloadsForFree() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("aim");
        r.setItemMagazine(3);
        r.reloadKey();
        r.ticks(40);
        assertEquals(50, r.memory().magazine());
        assertEquals(50, r.item().magazine());
    }

    @Test
    void theShotgunLoadsShellByShellAndAShotStopsIt() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        GunType shotgun = r.w.type("shotgun");
        assertEquals(ActionType.PUMP, shotgun.reload().action().type());
        assertTrue(shotgun.reload().stepwise());
        r.setItemMagazine(0);
        r.ammo("shotgun-shell", 20);
        r.reloadKey();
        r.ticks(4);
        assertEquals(1, r.memory().magazine(), "one shell after 4 ticks");
        assertEquals(1, r.item().magazine(), "each shell written as it goes in");
        r.ticks(8);
        assertEquals(3, r.memory().magazine());
        r.pull(); // stops loading; the pump is worked first (the gun was empty)
        assertEquals(3, r.memory().magazine(), "no shot while the pump closes");
        assertTrue(r.holder().reloading());
        r.ticks(14);
        assertFalse(r.holder().reloading());
        assertEquals(17, r.carried("shotgun-shell"));
        r.pull();
        assertEquals(2, r.memory().magazine(), "fires once the action is closed");
    }

    @Test
    void aFullShotgunReloadTakesEveryShellOnce() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.setItemMagazine(4);
        r.ammo("shotgun-shell", 20);
        r.reloadKey();
        r.ticks(40);
        assertEquals(8, r.memory().magazine());
        assertEquals(16, r.carried("shotgun-shell"));
        assertFalse(r.holder().reloading(), "no pump work with shells left in it");
    }

    @Test
    void thePlayerWhoMayNotUseTheGunReallyDropsItWithTheDropKey() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        var item = r.w.port().itemAt(r.ann.player, 0);
        assertTrue(r.w.guns().keys().dropKey(r.ann.player, item), "with permission Q reloads (the drop is cancelled)");
        r.ann.denied.add(GunsCore.PERM_USE);
        assertFalse(r.w.guns().keys().dropKey(r.ann.player, item), "without it Q drops the gun");
    }

    @Test
    void readingReloadSectionsNeverTurnsAMistakeIntoFreeAmmo() {
        GunTypeLoader loader = new GunTypeLoader(m -> true, Set.of("rifle-round", "light")::contains, List.of());
        ConfigProblems p = new ConfigProblems();
        GunType money = loader.read("m.yml", yaml("reload: {ammo: money}"), p);
        assertTrue(p.hasErrors(), "money without a price refuses the file: " + p);
        p = new ConfigProblems();
        loader.read("u.yml", yaml("reload: {ammo: [nothing]}"), p);
        assertTrue(p.hasErrors(), "an unknown kind refuses the file");
        p = new ConfigProblems();
        GunType full = loader.read("f.yml", yaml("""
                reload:
                  magazine: 8
                  ammo: [rifle-round]
                  duration-ticks: 30
                  rounds-per-load: 2
                action: {type: lever, open-ticks: 3, close-ticks: 4, frequency: 2}
                """), p);
        assertFalse(p.hasErrors(), p.toString());
        assertEquals(30, full.reload().durationTicks());
        assertEquals(2, full.reload().roundsPerLoad());
        assertEquals(ActionType.LEVER, full.reload().action().type());
        assertEquals(4, full.reload().action().closeTicks());
        assertEquals(2, full.reload().action().frequency());
        p = new ConfigProblems();
        GunType bad = loader.read("b.yml", yaml("action: {type: crank}"), p);
        assertFalse(p.hasErrors());
        assertEquals(ActionType.NONE, bad.reload().action().type(), "an unknown action is a warning and none");
        assertFalse(p.isEmpty());
        assertNotNull(money);
    }

    @Test
    void anAmmoItemBiggerThanTheMagazineIsWarnedAbout() {
        tw.sunlittown.turrets.testkit.LegacyAmmo.installKinds(dir); // kinds worth many rounds an item
        ReloadWorld r = new ReloadWorld(dir);
        GunWorld.write(dir, "boxed.yml", "reload: {magazine: 20, ammo: [light]}\n");
        List<String> problems = r.w.core.turrets().reload();
        assertTrue(String.join("\n", problems).contains("never load"), problems.toString());
        assertNotNull(r.w.type("boxed"), "a warning, not an error");
    }

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return y;
    }
}
