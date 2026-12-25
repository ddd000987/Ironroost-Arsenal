package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Dual wielding. Both hands hold guns that allow it: the right click works the
 * main hand's gun, the left click fires the off hand's, the drop key reloads both and nothing aims. Each gun keeps one
 * memory whichever hand holds it, so no step ever creates a round.
 */
class DualWieldTest {

    static final int OFF = GunPort.OFF_HAND_SLOT;

    /** A gun allowed in both hands that fires every tick, with its own ammo, a reload and a slide. */
    static final String TWIN = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            dual-wield: true
            reload:
              magazine: 10
              ammo: [pistol-round]
              duration-ticks: 10
            action: {type: slide, open-ticks: 2, close-ticks: 3}
            """;

    @TempDir
    Path dir;

    private static ReloadWorld world(Path dir) {
        return new ReloadWorld(dir, new String[] {"twin.yml", TWIN});
    }

    /** Ann holds {@code main} in slot 0 and {@code off} in her off hand. Returns the off hand's item. */
    private static ItemStack dual(ReloadWorld r, String main, String off) {
        r.hold(main);
        ItemStack item = r.w.guns().newItem(r.w.type(off));
        r.w.port().put(r.ann.player, OFF, item);
        r.w.guns().hands().inHand(r.ann.player);
        return item;
    }

    private static GunsCore.Input left(ReloadWorld r) {
        return r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK);
    }

    private static GunStack offItem(ReloadWorld r) {
        return r.w.inSlot(r.ann, OFF);
    }

    private static GunStack offMemory(ReloadWorld r) {
        GunHolder off = r.holder().offHandIfAny();
        return off == null ? null : off.current();
    }

    @Test
    void theLeftClickFiresTheOffHandsGunAndTheRightClickTheMainHands() {
        ReloadWorld r = world(dir);
        dual(r, "pistol", "pistol");
        assertTrue(r.w.guns().hands().dualWielding(r.ann.player));
        assertTrue(r.lastBar().contains("left click"), "the player is told how the two guns fire: " + r.lastBar());
        assertTrue(r.pull().handled());
        assertEquals(6, r.memory().magazine(), "the right click fired the main hand's pistol");
        assertEquals(7, offMemory(r).magazine(), "the off hand's pistol didn't fire");
        r.ticks(8);
        assertTrue(left(r).handled());
        assertEquals(6, offMemory(r).magazine(), "the left click fired the off hand's pistol");
        assertEquals(6, r.memory().magazine());
        assertEquals(2, r.w.platform.events(tw.sunlittown.ironroost.api.event.GunShootEvent.class).size(),
                "two shots, each through the shared shot path");
    }

    @Test
    void aGunAloneInTheOffHandDoesNothing() {
        ReloadWorld r = world(dir);
        dual(r, "rifle", "pistol"); // the bundled rifle doesn't allow dual wielding
        assertFalse(r.w.guns().hands().dualWielding(r.ann.player));
        left(r); // the rifle's scope key
        assertNull(offMemory(r));
        assertEquals(7, offItem(r).magazine(), "the off hand's pistol never fired");
    }

    @Test
    void twoGunsCantBeAimedAndTakingTheSecondEndsAZoom() {
        ReloadWorld r = world(dir);
        r.hold("pistol");
        left(r); // the pistol's scope
        assertTrue(r.holder().zooming());
        r.w.port().put(r.ann.player, OFF, r.w.guns().newItem(r.w.type("pistol")));
        r.w.guns().hands().inHand(r.ann.player);
        assertFalse(r.holder().zooming(), "a zoom ends when the player starts dual wielding");
        assertEquals(0, r.w.port().zoomOf(r.ann.player));
        left(r);
        assertFalse(r.holder().zooming(), "the left click fires now, it doesn't aim");
    }

    @Test
    void theDropKeyReloadsBothGunsAndOnlyAmmoReallyTakenIsLoaded() {
        ReloadWorld r = world(dir);
        dual(r, "twin", "twin");
        r.ammo("pistol-round", 64);
        for (int i = 0; i < 4; i++) {
            r.pull();
            left(r);
            r.tick();
        }
        assertEquals(6, r.memory().magazine());
        assertEquals(6, offMemory(r).magazine());
        int before = r.carried("pistol-round");
        assertTrue(r.reloadKey().handled());
        assertNotNull(r.holder().job(), "the main hand reloads");
        assertNotNull(r.holder().offHandIfAny().job(), "and so does the off hand, at the same time");
        r.ticks(30);
        assertEquals(10, r.item().magazine());
        assertEquals(10, offItem(r).magazine());
        assertEquals(before - 8, r.carried("pistol-round"), "the 8 rounds loaded came out of the inventory");
    }

    @Test
    void movingAGunToTheOtherHandDoesntSkipItsDelay() {
        ReloadWorld r = world(dir);
        dual(r, "pistol", "pistol"); // 7 ticks between shots
        r.pull();
        UUID fired = r.memory().gunId();
        // the two pistols trade hands: the one that just fired is in the off hand now
        ItemStack main = r.w.port().itemAt(r.ann.player, 0);
        ItemStack off = r.w.port().itemAt(r.ann.player, OFF);
        r.w.guns().keys().inventoryClicked(r.ann.player);
        r.w.port().put(r.ann.player, 0, off);
        r.w.port().put(r.ann.player, OFF, main);
        r.tick();
        r.w.guns().hands().inHand(r.ann.player);
        assertEquals(fired, offMemory(r).gunId());
        left(r);
        assertEquals(6, offMemory(r).magazine(), "still the pistol's delay: no second shot yet");
        r.ticks(7);
        left(r);
        assertEquals(5, offMemory(r).magazine(), "after the delay it fires");
    }

    @Test
    void aCopyInTheOtherHandGetsANewId() {
        ReloadWorld r = world(dir);
        r.hold("pistol");
        GunStack original = r.item();
        r.w.port().put(r.ann.player, OFF, r.w.port().item(original)); // the same gun data, id included
        r.w.guns().hands().inHand(r.ann.player);
        assertTrue(r.w.guns().hands().dualWielding(r.ann.player));
        assertNotEquals(original.gunId(), offItem(r).gunId(), "two items can't be the same gun");
        assertEquals(original.gunId(), r.item().gunId(), "the one in the main hand keeps its id");
    }

    @Test
    void theServerCanSwitchDualWieldingOff() throws Exception {
        ReloadWorld r = world(dir);
        dual(r, "pistol", "pistol");
        assertTrue(r.w.guns().hands().dualWielding(r.ann.player));
        Path config = dir.resolve("config.yml");
        String text = Files.readString(config);
        String on = "dual-wield:\n    enabled: true";
        assertTrue(text.contains(on), "the switch is in the bundled config.yml");
        Files.writeString(config, text.replace(on, "dual-wield:\n    enabled: false"));
        r.w.core.turrets().reload();
        r.w.guns().hands().inHand(r.ann.player);
        assertFalse(r.w.guns().hands().dualWielding(r.ann.player));
        left(r);
        assertEquals(7, offItem(r).magazine());
    }

    @Test
    void weaponsThatAreUsedUpOrStabCantBeDualWielded() {
        ReloadWorld r = new ReloadWorld(dir, new String[] {"twin.yml", TWIN}, new String[] {"twinknife.yml", """
                shoot: {mode: semi}
                dual-wield: true
                melee: {range: 3}
                reload: {ammo: none}
                """}, new String[] {"twinnade.yml", """
                shoot: {mode: semi, consume-item: true}
                dual-wield: true
                reload: {ammo: none}
                """});
        assertTrue(DualWieldSpec.allows(r.w.type("twin")));
        assertFalse(DualWieldSpec.allows(r.w.type("twinknife")), "a knife");
        assertFalse(DualWieldSpec.allows(r.w.type("twinnade")), "a grenade");
        assertTrue(DualWieldSpec.allows(r.w.type("pistol")), "the bundled pistol");
        assertTrue(DualWieldSpec.allows(r.w.type("revolver")), "the bundled revolver");
        assertFalse(DualWieldSpec.allows(r.w.type("rifle")), "every other bundled gun stays one-handed");
    }

    @Test
    void leavingTheOffHandWritesItsRoundsBack() {
        ReloadWorld r = world(dir);
        dual(r, "twin", "twin");
        for (int i = 0; i < 3; i++) {
            left(r);
            r.tick(); // one press a tick counts
        }
        assertEquals(7, offMemory(r).magazine());
        assertEquals(10, offItem(r).magazine(), "shots only change memory");
        r.hold("rifle"); // the main hand takes a one-handed gun: the off hand's twin lets go
        assertFalse(r.w.guns().hands().dualWielding(r.ann.player));
        assertEquals(7, offItem(r).magazine(), "its rounds were written onto it");
    }

    // ------------------------------------------------------------------ never a round created

    static LongStream seeds() {
        return LongStream.rangeClosed(1, 25);
    }

    @ParameterizedTest
    @MethodSource("seeds")
    void randomDualPlayNeverCreatesRounds(long seed) {
        ReloadWorld r = world(dir.resolve("s" + seed));
        SplittableRandom random = new SplittableRandom(seed);
        dual(r, "twin", "twin");
        r.ammo("pistol-round", 40);
        UUID a = r.item().gunId();
        UUID b = offItem(r).gunId();
        long start = owned(r, a, b);
        long itemStart = onItems(r, a, b);
        List<String> steps = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            long before = owned(r, a, b);
            int pick = random.nextInt(8);
            String step;
            switch (pick) {
                case 0 -> { r.pull(); step = "right"; }
                case 1 -> { left(r); step = "left"; }
                case 2 -> { int n = 1 + random.nextInt(15); r.ticks(n); step = "ticks " + n; }
                case 3 -> { r.reloadKey(); step = "reload"; }
                case 4 -> {
                    // the guns trade hands (the swap key on a gun that lets it, or an inventory move)
                    ItemStack main = r.w.port().itemAt(r.ann.player, 0);
                    ItemStack off = r.w.port().itemAt(r.ann.player, OFF);
                    r.w.port().put(r.ann.player, 0, off);
                    r.w.port().put(r.ann.player, OFF, main);
                    r.w.guns().keys().handsSwapped(r.ann.player);
                    step = "swap hands";
                }
                case 5 -> {
                    r.w.port().select(r.ann.player, 1);
                    r.w.guns().keys().slotChanged(r.ann.player, 1);
                    r.w.port().select(r.ann.player, 0);
                    r.w.guns().keys().slotChanged(r.ann.player, 0);
                    step = "slot away and back";
                }
                case 6 -> { r.w.guns().keys().inventoryClicked(r.ann.player); step = "inventory click"; }
                default -> { r.ticks(25); step = "idle"; }
            }
            r.tick();
            steps.add(step);
            long after = owned(r, a, b);
            String where = "seed " + seed + ", steps " + steps;
            if (pick <= 1) {
                assertTrue(after == before || after == before - 1, "a click fires at most one round: " + where);
            } else if (pick == 2) {
                assertTrue(after <= before, "ticks only fire (a held gun) or load what was taken: " + where);
            } else {
                assertEquals(before, after, "only shots take rounds away: " + where);
            }
            assertTrue(after <= start, where);
            assertTrue(onItems(r, a, b) <= itemStart, "the items never claim more than there was: " + where);
            for (UUID id : new UUID[] {a, b}) {
                GunStack item = itemOf(r, id);
                GunStack memory = memoryOf(r, id);
                assertTrue(item.magazine() >= memory.magazine() || !item.ammoId().equals(memory.ammoId()),
                        "memory may only have fewer rounds than the item, in either hand: " + where);
            }
        }
    }

    /** A gun's item, wherever it is in Ann's inventory. */
    private static GunStack itemOf(ReloadWorld r, UUID id) {
        for (int slot : r.w.port().inventory(r.ann.player).keySet()) {
            GunStack s = r.w.inSlot(r.ann, slot);
            if (s != null && s.gunId().equals(id)) {
                return s;
            }
        }
        throw new AssertionError("gun " + id + " is gone");
    }

    /** A gun as memory has it: its cached magazine while it differs from the item, else the item. */
    private static GunStack memoryOf(ReloadWorld r, UUID id) {
        GunStack cached = r.holder().cached(id);
        return cached != null && r.holder().unwritten(id) ? cached : itemOf(r, id);
    }

    private static long owned(ReloadWorld r, UUID a, UUID b) {
        return memoryOf(r, a).magazine() + memoryOf(r, b).magazine() + loose(r);
    }

    private static long onItems(ReloadWorld r, UUID a, UUID b) {
        return itemOf(r, a).magazine() + itemOf(r, b).magazine() + loose(r);
    }

    private static long loose(ReloadWorld r) {
        return r.carried("pistol-round") + r.returned("pistol-round");
    }
}
