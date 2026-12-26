package tw.sunlittown.ironroost.gun;

import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Blocks waiting to regenerate come back when their world is unloaded, and one that can't be put back doesn't stop the
 * others; mobs never pick up guns.
 */
class BlockReturnAndPickupTest {

    @TempDir
    Path dir;

    // ------------------------------------------------------------------ regeneration

    GunExplosions.Report breakTheWall(BlastWorld b) {
        b.stoneWall(10);
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 3);
        b.pull();
        assertTrue(b.untilBlast(40) > 0, "the rocket went off");
        GunExplosions.Report r = b.blasts().getLast();
        assertTrue(r.blocksBroken() > 0);
        return r;
    }

    @Test
    void unloadingTheWorldPutsItsBrokenBlocksBackAtOnce() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"));
        GunExplosions.Report r = breakTheWall(b);
        b.guns().explosions().worldUnloading(mock(World.class));
        assertEquals(r.blocksBroken(), b.guns().explosions().waitingToRegenerate(), "another world's unload changes nothing");
        b.guns().explosions().worldUnloading(b.ann.player.getWorld());
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
        assertEquals(r.blocksBroken(), b.w.port().blocksRestored.size(), "all came back before the world went");
    }

    @Test
    void aBlockThatCantBePutBackDoesntStopTheOthers() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"));
        GunExplosions.Report r = breakTheWall(b);
        b.w.port().restoreFailures = 1;
        assertDoesNotThrow(() -> b.ticks(400));
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
        assertEquals(r.blocksBroken() - 1, b.w.port().blocksRestored.size(), "every other block came back");
        assertTrue(b.w.platform.warnings.stream().anyMatch(m -> m.contains("could not be put back")),
                b.w.platform.warnings.toString());
    }

    // ------------------------------------------------------------------ tool base items

    @Test
    void onlyPlayersPickUpGuns() {
        GunWorld w = new GunWorld(dir);
        org.bukkit.inventory.ItemStack gun = w.guns().newItem(w.type("rifle"));
        GunListener l = new GunListener(w.guns());

        org.bukkit.entity.Item dropped = org.mockito.Mockito.mock(org.bukkit.entity.Item.class);
        org.mockito.Mockito.when(dropped.getItemStack()).thenReturn(gun);
        var piglin = new org.bukkit.event.entity.EntityPickupItemEvent(mock(org.bukkit.entity.Piglin.class), dropped, 0);
        l.onMobPickup(piglin);
        assertTrue(piglin.isCancelled(), "a piglin would keep a golden-hoe gun");

        var player = new org.bukkit.event.entity.EntityPickupItemEvent(w.join("Ann").player, dropped, 0);
        l.onMobPickup(player);
        assertFalse(player.isCancelled());

        org.bukkit.entity.Item plain = org.mockito.Mockito.mock(org.bukkit.entity.Item.class);
        org.mockito.Mockito.when(plain.getItemStack()).thenReturn(w.port().plainItem("gold_ingot"));
        var gold = new org.bukkit.event.entity.EntityPickupItemEvent(mock(org.bukkit.entity.Piglin.class), plain, 0);
        l.onMobPickup(gold);
        assertFalse(gold.isCancelled(), "other items are left to the game");
    }
}
