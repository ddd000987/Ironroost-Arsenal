package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** No way of moving, copying or stopping a gun makes ammo. */
class DupeTest {

    @TempDir
    Path dir;

    @Test
    void aCopiedGunHasItsOwnMagazineAndAReloadFillsOnlyOne() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(0);
        GunStack original = r.item();
        ItemStack copy = r.w.port().item(original); // a creative-mode copy, id included
        r.w.port().put(r.ann.player, 1, copy);
        r.w.port().select(r.ann.player, 1);
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        GunStack held = r.w.inSlot(r.ann, 1);
        assertNotEquals(original.gunId(), held.gunId(), "the copy got its own id");
        r.ammo("rifle-round", 30);
        r.reloadKey();
        r.ticks(80);
        assertEquals(30, r.w.inSlot(r.ann, 1).magazine());
        assertEquals(0, r.w.inSlot(r.ann, 0).magazine(), "the original is still empty");
        assertEquals(0, r.carried("rifle-round"));
    }

    @Test
    void startingAndStoppingAReloadOverAndOverTakesNothingAndGivesNothing() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(10);
        r.ammo("rifle-round", 40);
        for (int i = 0; i < 30; i++) {
            r.reloadKey();
            r.ticks(1 + i % 50);
            r.w.port().select(r.ann.player, 1);
            r.w.guns().keys().slotChanged(r.ann.player, 1);
            r.w.port().select(r.ann.player, 0);
            r.w.guns().keys().slotChanged(r.ann.player, 0);
            r.tick();
        }
        assertEquals(40, r.carried("rifle-round"));
        assertEquals(10, r.item().magazine());
        assertEquals(0, r.returned("rifle-round"));
    }

    @Test
    void aShotgunStoppedOverAndOverOnlyKeepsTheShellsReallyLoaded() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.setItemMagazine(5);
        r.ammo("shotgun-shell", 30);
        for (int i = 0; i < 10; i++) {
            r.reloadKey();
            r.ticks(5); // one shell
            r.w.port().select(r.ann.player, 1);
            r.w.guns().keys().slotChanged(r.ann.player, 1);
            r.w.port().select(r.ann.player, 0);
            r.w.guns().keys().slotChanged(r.ann.player, 0);
            r.tick();
        }
        assertEquals(35, r.carried("shotgun-shell") + r.item().magazine(), "every shell is in the gun or the inventory");
        assertEquals(r.item().magazine(), r.memory().magazine());
    }

    @Test
    void switchingAmmoBackAndForthNeverMakesRounds() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.setItemMagazine(7);
        for (int i = 0; i < 10; i++) {
            r.switchKey();
            r.tick();
        }
        assertEquals(7, r.returned("rifle-round"), "the 7 came back once");
        assertEquals(0, r.returned("pistol-round"));
        assertEquals(0, r.item().magazine());
    }

    @Test
    void aGunDroppedDuringAReloadCarriesOnlyWhatFinishedLoading() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.setItemMagazine(5);
        r.ammo("shotgun-shell", 30);
        r.reloadKey();
        r.ticks(8); // two shells
        ItemStack item = r.w.port().itemAt(r.ann.player, 0);
        r.w.guns().keys().inventoryClicked(r.ann.player);
        r.w.guns().hands().released(r.ann.player, item, r.w.port().data.get(item));
        r.w.port().put(r.ann.player, 0, null);
        r.ticks(40);
        assertEquals(7, r.w.port().data.get(item).magazine());
        assertEquals(28, r.carried("shotgun-shell"));
    }
}
