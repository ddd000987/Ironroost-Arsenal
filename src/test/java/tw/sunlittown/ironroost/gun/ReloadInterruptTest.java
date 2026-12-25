package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The ways a reload can end that ReloadTest doesn't walk through (death, leaving, the gun moved in the
 * inventory) and money that doesn't move as asked. Each may only lose rounds or give back exactly what was taken.
 */
class ReloadInterruptTest {

    @TempDir
    Path dir;

    @Test
    void dyingDuringAShellByShellReloadKeepsOnlyTheShellsLoaded() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.setItemMagazine(5);
        r.ammo("shotgun-shell", 30);
        r.reloadKey();
        r.ticks(8); // two shells in
        ItemStack item = r.w.port().itemAt(r.ann.player, 0);
        List<ItemStack> drops = new ArrayList<>(List.of(item));
        r.w.guns().hands().died(r.ann.player, drops);
        r.w.port().put(r.ann.player, 0, null);
        r.ticks(60);
        assertEquals(7, r.w.port().data.get(item).magazine());
        assertEquals(28, r.carried("shotgun-shell"));
        assertNull(r.holder().job(), "the reload ended with the death");
    }

    @Test
    void leavingDuringAReloadTakesNothingForTheUnfinishedStep() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(10);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(30); // the rifle loads at the end of its timer
        ItemStack item = r.w.port().itemAt(r.ann.player, 0);
        r.w.guns().playerLeft(r.ann.player);
        r.ticks(80);
        assertEquals(10, r.w.port().data.get(item).magazine());
        assertEquals(40, r.carried("rifle-round"));
    }

    @Test
    void movingTheGunInTheInventoryDuringAReloadStopsItAndTakesNothing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(10);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        r.ticks(20);
        ItemStack item = r.w.port().itemAt(r.ann.player, 0);
        r.w.guns().keys().inventoryClicked(r.ann.player);
        r.w.port().put(r.ann.player, 0, null);
        r.w.port().put(r.ann.player, 5, item);
        r.ticks(80);
        assertEquals(10, r.w.port().data.get(item).magazine());
        assertEquals(40, r.carried("rifle-round"));
        assertNull(r.holder().job());
    }

    @Test
    void moneyTakenForALoadThatCanNotBeWrittenIsGivenBack() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("cash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 32);
        double total = r.w.platform.wallet.total();
        r.reloadKey();
        r.ticks(5);
        r.w.port().failWrites = true;
        r.tick();
        r.w.port().failWrites = false;
        assertEquals(0, r.item().magazine());
        assertEquals(0, r.memory().magazine());
        assertEquals(32, r.w.platform.wallet.balance(r.ann.player), 1e-9, "the 30 taken came back");
        assertEquals(total, r.w.platform.wallet.total(), 1e-9);
    }

    @Test
    void anEconomyThatTakesLessThanAskedLoadsOnlyTheRoundsPaidFor() {
        ReloadWorld r = new ReloadWorld(dir);
        GunWorld.write(dir, "cents.yml", """
                shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
                reload: {magazine: 10, ammo: money, money-per-round: 0.75, duration-ticks: 6}
                """);
        r.w.core.turrets().reload();
        assertEquals(List.of(), r.w.core.turrets().reloadErrors(), r.w.core.turrets().problems().toString());
        r.w.platform.wallet.roundsDown = true; // asked 7.5, takes 7
        r.hold("cents");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 100);
        double total = r.w.platform.wallet.total();
        r.reloadKey();
        r.ticks(10);
        assertEquals(9, r.memory().magazine(), "7 pays for 9 rounds at 0.75, not 10");
        assertEquals(9, r.item().magazine());
        assertEquals(100 - 9 * 0.75, r.w.platform.wallet.balance(r.ann.player), 1e-9, "the 0.25 over came back");
        assertEquals(total, r.w.platform.wallet.total(), 1e-9);
    }

    @Test
    void anEconomyGoneDuringTheReloadLoadsNothingAndTakesNothing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("cash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 50);
        r.reloadKey();
        r.ticks(3);
        r.w.platform.wallet.active = false;
        r.ticks(10);
        r.w.platform.wallet.active = true;
        assertEquals(0, r.memory().magazine());
        assertEquals(0, r.item().magazine());
        assertEquals(50, r.w.platform.wallet.balance(r.ann.player), 1e-9);
        assertNull(r.holder().job());
    }

    @Test
    void infiniteAmmoAndSwitchingKindsStillGiveBackOnlyWhatWasLoaded() {
        ReloadWorld r = new ReloadWorld(dir);
        r.ann.permissions.add(GunsCore.PERM_INFINITE);
        r.hold("duo");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 10);
        r.reloadKey();
        r.ticks(40);
        assertEquals(10, r.memory().magazine());
        assertEquals(0, r.carried("rifle-round"));
        for (int i = 0; i < 5; i++) {
            r.pull();
            r.tick();
        }
        assertEquals(10, r.memory().magazine(), "infinite: shots take nothing");
        r.switchKey();
        r.switchKey();
        r.switchKey();
        assertEquals(10, r.returned("rifle-round") + r.carried("rifle-round"), "never more than the 10 loaded");
    }
}
