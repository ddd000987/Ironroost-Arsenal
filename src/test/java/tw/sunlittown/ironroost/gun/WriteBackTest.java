package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G03 (plan 6.5): shots change memory only; the magazine is written to the item when the shooter stops, and everything
 * that adds rounds is written first. Whatever happens, rounds are never created: the item never claims more than
 * memory plus what was really taken, so losing memory (a crash) can only give back shots, never rounds nobody had.
 */
class WriteBackTest {

    @TempDir
    Path dir;

    @Test
    void theMagazineIsWrittenWhenTheShooterHasStoppedForTheIdleTicks() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.pull();
        r.ticks(7);
        r.pull();
        r.ticks(7);
        r.pull();
        assertEquals(4, r.memory().magazine());
        assertEquals(7, r.item().magazine(), "shots only change memory");
        r.ticks(19);
        assertEquals(7, r.item().magazine());
        r.tick();
        assertEquals(4, r.item().magazine(), "written 20 ticks after the last shot");
        assertFalse(r.holder().unwritten(r.memory().gunId()));
    }

    @Test
    void aReloadAfterUnwrittenShotsWritesTheLowerCountPlusTheLoad() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.ammo("pistol-round", 10);
        int start = r.carried("pistol-round") + r.memory().magazine();
        r.pull();
        r.ticks(7);
        r.pull();
        r.ticks(7);
        r.pull();
        r.reloadKey();
        r.ticks(40);
        assertEquals(7, r.memory().magazine());
        assertEquals(7, r.item().magazine());
        assertEquals(start - 3, r.carried("pistol-round") + r.item().magazine(), "only the 3 shots are gone");
    }

    @Test
    void aGunWrittenBackWhileAnotherIsLetGoKeepsItsLowerCount() {
        // G07b found: a gun whose rounds memory still held (it was off the slots at the last write-back, on the cursor)
        // comes back into the selected slot while another gun is in hand. Letting the other gun go writes this one too;
        // taking it in hand must then read its item again, or the count read before the write wins and rounds appear.
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        ItemStack pistol = r.w.port().itemAt(r.ann.player, 0);
        for (int i = 0; i < 3; i++) {
            r.pull();
            r.ticks(8);
        }
        assertEquals(4, r.memory().magazine());
        r.w.port().put(r.ann.player, 0, null); // picked up onto the cursor: no write-back can find it now
        r.w.hold(r.ann, "rifle", 2);
        assertTrue(r.holder().unwritten(r.w.port().data.get(pistol).gunId()), "memory still owes the pistol its 3 shots");
        r.w.port().put(r.ann.player, 3, pistol); // put down in the hotbar and selected
        r.w.port().select(r.ann.player, 3);
        r.w.guns().slotChanged(r.ann.player, 3);
        assertEquals(4, r.w.inSlot(r.ann, 3).magazine(), "the item got memory's count");
        assertEquals(4, r.holder().current().magazine(), "and memory didn't take the old count back");
        r.ticks(30);
        assertEquals(4, r.w.inSlot(r.ann, 3).magazine());
    }

    static LongStream seeds() {
        return LongStream.rangeClosed(1, 25);
    }

    @ParameterizedTest
    @MethodSource("seeds")
    void randomPlayNeverCreatesRounds(long seed) {
        ReloadWorld r = new ReloadWorld(dir.resolve("s" + seed));
        SplittableRandom random = new SplittableRandom(seed);
        r.hold("duo");
        r.ammo("rifle-round", 25);
        r.ammo("pistol-round", 25);
        long start = owned(r);
        long itemStart = onItem(r);
        long allBefore = r.memory().magazine() + loose(r);
        List<String> steps = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            long before = owned(r);
            int pick = random.nextInt(7);
            String step;
            switch (pick) {
                case 0 -> { r.pull(); step = "pull"; }
                case 1 -> { int n = 1 + random.nextInt(15); r.ticks(n); step = "ticks " + n; }
                case 2 -> { r.reloadKey(); step = "reload"; }
                case 3 -> { r.tick(); r.switchKey(); step = "switch ammo"; }
                case 4 -> {
                    r.w.port().select(r.ann.player, 1);
                    r.w.guns().slotChanged(r.ann.player, 1);
                    r.w.port().select(r.ann.player, 0);
                    r.w.guns().slotChanged(r.ann.player, 0);
                    step = "slot away and back";
                }
                case 5 -> { r.w.guns().inventoryClicked(r.ann.player); step = "inventory click"; }
                default -> { r.ticks(25); step = "idle"; }
            }
            r.tick();
            steps.add(step);
            long after = owned(r);
            String where = "seed " + seed + ", steps " + steps;
            if (pick == 0) {
                assertTrue(after == before || after == before - 1, "a pull fires at most one round: " + where);
            } else {
                assertEquals(before, after, "only shots take rounds away: " + where);
            }
            assertTrue(after <= start, where);
            long all = r.memory().magazine() + loose(r);
            assertTrue(all <= allBefore, "no step adds rounds, free ones included: " + where);
            allBefore = all;
            assertTrue(onItem(r) <= itemStart, "the item never claims more than there was: " + where);
            assertTrue(r.item().magazine() >= r.memory().magazine() || !r.item().ammoId().equals(r.memory().ammoId()),
                    "memory may only have fewer rounds than the item: " + where);
        }
    }

    /**
     * Rounds Ann owns as memory counts them: the paid-for rounds in the magazine, the ammo she carries and what came back
     * to her. The free magazine the gun came with is left out: shots use it first and switching ammo drops it (R2).
     */
    static long owned(ReloadWorld r) {
        return r.memory().paidRounds() + loose(r);
    }

    /** The same, as the gun item says (what a crash would leave). */
    static long onItem(ReloadWorld r) {
        return r.item().paidRounds() + loose(r);
    }

    private static long loose(ReloadWorld r) {
        return r.carried("rifle-round") + r.carried("pistol-round") + r.returned("rifle-round") + r.returned("pistol-round");
    }
}
