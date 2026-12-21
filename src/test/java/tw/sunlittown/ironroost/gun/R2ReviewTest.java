package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Entity;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Overall review R2 (item and ammo duplication). A new gun's magazine could be cashed out as ammo items with the
 * switch-ammo key, and a gun could leave the player with its magazine as of before the last shots (an item frame, a
 * decorated pot, another plugin's command, a grave plugin reading the inventory at death).
 */
class R2ReviewTest {

    @TempDir
    Path dir;

    // ------------------------------------------------------------------ free rounds

    @Test
    void aNewGunsMagazineCanNotBeCashedOutWithTheSwitchAmmoKey() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        assertEquals(10, r.item().magazine());
        assertEquals(10, r.item().freeRounds(), "the magazine came with the gun");
        assertTrue(r.switchKey().handled());
        assertEquals(0, r.item().magazine());
        assertEquals(0, r.returned("rifle-round"), "nothing back: buying guns and switching was a free ammo tap");
    }

    @Test
    void shotsUseTheFreeRoundsFirstAndOnlyLoadedRoundsComeBack() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("duo");
        r.ammo("rifle-round", 10);
        for (int i = 0; i < 3; i++) {
            r.pull();
            r.ticks(2);
        }
        assertEquals(7, r.memory().magazine());
        assertEquals(7, r.memory().freeRounds(), "the 3 shots were free rounds");
        r.reloadKey();
        r.ticks(40);
        assertEquals(10, r.item().magazine());
        assertEquals(3, r.item().paidRounds(), "3 loaded from items");
        assertEquals(7, r.carried("rifle-round"));
        r.tick();
        r.switchKey();
        assertEquals(3, r.returned("rifle-round"), "the 3 loaded rounds come back");
        assertEquals(10, r.carried("rifle-round") + r.returned("rifle-round"), "never more than was carried");
    }

    @Test
    void aGunItemWrittenBeforeFreeRoundsWereKeptCountsItsWholeMagazineAsFree() {
        Map<String, Object> values = new HashMap<>();
        GunItemData.Store store = new GunItemData.Store() {
            public String getString(String k) { return (String) values.get(k); }
            public Integer getInt(String k) { return (Integer) values.get(k); }
            public void setString(String k, String v) { values.put(k, v); }
            public void setInt(String k, int v) { values.put(k, v); }
        };
        GunItemData.write(store, new GunStack("rifle", UUID.randomUUID(), 12, "rifle-round", FireMode.SEMI, 5, 4));
        assertEquals(4, GunItemData.read(store).stack().freeRounds(), "kept on the item");
        values.remove(GunItemData.FREE);
        assertEquals(12, GunItemData.read(store).stack().freeRounds(), "unknown: none of it may come back as items");
    }

    @Test
    void freeRoundsAreNeverMoreThanTheMagazine() {
        GunStack s = new GunStack("rifle", UUID.randomUUID(), 5, "rifle-round", FireMode.SEMI, 5, 99);
        assertEquals(5, s.freeRounds());
        assertEquals(2, s.withMagazine(2).freeRounds());
        assertEquals(5, s.withMagazine(2).withMagazine(8).freeRounds() + 3, "a reload adds paid rounds only");
    }

    // ------------------------------------------------------------------ the magazine goes with the gun

    /** A sniper rifle with nothing on the right click (it shoots with the left): that click is left to the server. */
    private GunWorld sneakSniper(Mocks.TestPlayer[] ann) {
        GunWorld.write(dir, "sniper.yml", "shoot:\n  trigger: left-click\nscope:\n  trigger: none\n");
        GunWorld w = new GunWorld(dir);
        ann[0] = w.join("Ann");
        w.hold(ann[0], "sniper", 0);
        return w;
    }

    private static int staleMemory(GunWorld w, Mocks.TestPlayer ann) {
        GunHolder h = w.guns().holder(ann.player);
        int lower = h.current().magazine() - 3;
        h.remember(h.current().withMagazine(lower), true); // 3 shots not written yet
        return lower;
    }

    @Test
    void aRightClickOnAnEntityTheGunDoesNotUseWritesTheMagazineFirst() {
        Mocks.TestPlayer[] ann = new Mocks.TestPlayer[1];
        GunWorld w = sneakSniper(ann);
        int lower = staleMemory(w, ann[0]);
        PlayerInteractEntityEvent frame = new PlayerInteractEntityEvent(ann[0].player, mock(Entity.class), EquipmentSlot.HAND);
        new GunListener(w.guns()).onInteractEntity(frame);
        assertFalse(frame.isCancelled(), "left to the server (an item frame may take the gun)");
        assertEquals(lower, w.inSlot(ann[0], 0).magazine(), "so it goes with its magazine as it is");
    }

    @Test
    void aRightClickOnABlockTheGunDoesNotUseWritesTheMagazineFirst() {
        Mocks.TestPlayer[] ann = new Mocks.TestPlayer[1];
        GunWorld w = sneakSniper(ann);
        int lower = staleMemory(w, ann[0]);
        Block pot = mock(Block.class);
        new GunListener(w.guns()).onInteract(new PlayerInteractEvent(ann[0].player, Action.RIGHT_CLICK_BLOCK, null, pot,
                BlockFace.UP, EquipmentSlot.HAND));
        assertEquals(lower, w.inSlot(ann[0], 0).magazine(), "a decorated pot or a shelf may take it");
    }

    @Test
    void aCommandWritesTheMagazineFirst() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer ann = w.join("Ann");
        w.hold(ann, "rifle", 0);
        int lower = staleMemory(w, ann);
        new GunListener(w.guns()).onCommand(new PlayerCommandPreprocessEvent(ann.player, "/ah sell 100", new java.util.HashSet<>()));
        assertEquals(lower, w.inSlot(ann, 0).magazine(), "another plugin's command may take the gun in hand");
    }

    @Test
    void dyingWritesTheInventorysItemToo() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer ann = w.join("Ann");
        ItemStack inInventory = w.hold(ann, "rifle", 0);
        int lower = staleMemory(w, ann);
        ItemStack dropCopy = w.port().item(w.inSlot(ann, 0)); // the server's copy in the drops
        w.guns().died(ann.player, new ArrayList<>(List.of(dropCopy)));
        assertEquals(lower, w.port().data.get(dropCopy).magazine());
        assertEquals(lower, w.port().data.get(inInventory).magazine(), "a grave plugin may take the items from here");
        assertFalse(w.guns().holder(ann.player).unwritten(w.port().data.get(dropCopy).gunId()), "and memory forgot it");
    }
}
