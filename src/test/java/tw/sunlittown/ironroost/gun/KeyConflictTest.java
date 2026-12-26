package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.drone.DroneListener;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * One key per action on each gun, and the swap-hands key shared with the drone hotkey: with a
 * gun that uses the key, the gun has it; with a gun that doesn't, or no gun, the drone hotkey has it.
 */
class KeyConflictTest {

    @TempDir
    Path dir;

    private static GunKeys keys(Object... pairs) {
        Map<GunAction, GunTrigger> m = new EnumMap<>(GunAction.class);
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((GunAction) pairs[i], (GunTrigger) pairs[i + 1]);
        }
        return new GunKeys(m);
    }

    @Test
    void aSneakingKeyWinsOverThePlainOneWhileSneaking() {
        GunKeys k = new GunKeys(GunKeys.DEFAULTS);
        assertEquals(Optional.of(GunAction.SWITCH_MODE), k.actionFor(GunTrigger.Key.SWAP_HANDS, false));
        assertEquals(Optional.of(GunAction.SWITCH_AMMO), k.actionFor(GunTrigger.Key.SWAP_HANDS, true));
        assertEquals(Optional.of(GunAction.SHOOT), k.actionFor(GunTrigger.Key.RIGHT_CLICK, true), "shooting while crouched works");
        GunKeys sneakOnly = keys(GunAction.RELOAD, GunTrigger.SNEAK_DROP);
        assertEquals(Optional.empty(), sneakOnly.actionFor(GunTrigger.Key.DROP, false));
        assertEquals(Optional.of(GunAction.RELOAD), sneakOnly.actionFor(GunTrigger.Key.DROP, true));
        assertFalse(sneakOnly.uses(GunTrigger.Key.SWAP_HANDS));
        assertTrue(sneakOnly.uses(GunTrigger.Key.DROP));
        assertEquals(List.of(), k.conflicts());
    }

    @Test
    void twoActionsOnOneKeyAreListed() {
        GunKeys k = keys(GunAction.SHOOT, GunTrigger.RIGHT_CLICK, GunAction.SCOPE, GunTrigger.RIGHT_CLICK,
                GunAction.RELOAD, GunTrigger.NONE);
        assertEquals(List.of("right-click: shoot, scope"), k.conflicts());
        assertEquals(Optional.of(GunAction.SHOOT), k.actionFor(GunTrigger.Key.RIGHT_CLICK, false), "the first keeps it");
        assertEquals(GunTrigger.NONE, k.trigger(GunAction.RELOAD));
    }

    @Test
    void aFileWithTwoActionsOnOneKeyIsRefused() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("scope:\n  trigger: right-click\n  zoom: [2]\n");
        ConfigProblems problems = new ConfigProblems();
        new GunTypeLoader(m -> true, c -> false, List.of()).read("bad.yml", y, problems);
        assertEquals(1, problems.errors().size(), problems.toString());
        assertTrue(problems.errors().getFirst().startsWith("guns/bad.yml: two actions use the same key (right-click: shoot, scope)"),
                problems.errors().getFirst());
    }

    @Test
    void triggerNamesAreRead() {
        assertEquals(GunTrigger.SNEAK_SWAP_HANDS, GunTrigger.parse("sneak-swap-hands"));
        assertEquals(GunTrigger.DROP, GunTrigger.parse("DROP_ITEM"));
        assertEquals(GunTrigger.SWAP_HANDS, GunTrigger.parse("f"));
        assertEquals(GunTrigger.NONE, GunTrigger.parse("none"));
        assertNull(GunTrigger.parse("sneak-none"));
        assertNull(GunTrigger.parse("jump"));
        for (GunTrigger t : GunTrigger.values()) {
            assertEquals(t, GunTrigger.parse(t.configName()));
        }
    }

    // ------------------------------------------------------------------ the swap-hands key and the drone hotkey

    /** One press of F as the server delivers it: gun (LOW), drone hotkey (HIGH, skips if cancelled), gun again (HIGHEST). */
    private PlayerSwapHandItemsEvent pressF(GunWorld w, Mocks.TestPlayer p) {
        ItemStack inHand = w.port().itemAt(p.player, w.port().slot(p.player, Hand.MAIN));
        PlayerSwapHandItemsEvent e = new PlayerSwapHandItemsEvent(p.player, null, inHand);
        GunListener guns = new GunListener(w.guns());
        guns.onSwapHands(e);
        if (!e.isCancelled()) {
            new DroneListener(w.core.drones(), null).onSwapHands(e);
        }
        if (!e.isCancelled()) {
            guns.onSwapHandsLast(e);
        }
        return e;
    }

    /** A player with a drone, on a server that has the drone hotkey on. */
    private Mocks.TestPlayer pilot(GunWorld w) {
        Path config = dir.resolve("config.yml");
        try {
            String text = Files.readString(config);
            assertTrue(text.contains("  hotkey:\n    enabled: false"));
            Files.writeString(config, text.replace("  hotkey:\n    enabled: false", "  hotkey:\n    enabled: true"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        w.core.turrets().reload();
        Mocks.TestPlayer p = w.join("Pilot");
        assertTrue(w.core.drones().unlock(p.player, "machine_gun").ok());
        return p;
    }

    @Test
    void aGunThatUsesTheKeyHasIt() {
        GunWorld w = new GunWorld(dir);
        List<GunUse> ammoSwitches = new ArrayList<>();
        w.guns().keys().handle(GunAction.SWITCH_AMMO, ammoSwitches::add);
        Mocks.TestPlayer p = pilot(w);
        w.hold(p, "rifle", 0);

        PlayerSwapHandItemsEvent f = pressF(w, p);
        assertTrue(f.isCancelled());
        assertEquals(FireMode.SEMI, w.inSlot(p, 0).mode(), "F switched the fire mode and wrote it on the item");
        assertEquals("Fire mode: single", p.bars.getLast(), "above the hotbar");
        assertTrue(p.messages.stream().noneMatch(m -> m.contains("Fire mode")), "not in the chat: " + p.messages);
        w.tick();
        pressF(w, p);
        assertEquals(FireMode.AUTO, w.inSlot(p, 0).mode(), "and back");

        p.sneaking = true;
        w.tick();
        PlayerSwapHandItemsEvent sneakF = pressF(w, p);
        assertTrue(sneakF.isCancelled());
        assertEquals(1, ammoSwitches.size(), "sneak + F switches the ammo kind on a gun with two");
        assertNull(w.core.drones().activeOf(p.player), "and doesn't call the drone");
    }

    @Test
    void aGunThatDoesntUseTheKeyLeavesItToTheDrone() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer p = pilot(w);
        w.hold(p, "sidearm", 0);
        p.sneaking = true;
        PlayerSwapHandItemsEvent sneakF = pressF(w, p);
        assertTrue(sneakF.isCancelled());
        assertNotNull(w.core.drones().activeOf(p.player), "the drone hotkey had the key");
        assertEquals("sidearm", w.inSlot(p, 0).typeId(), "the pistol stayed in the main hand");

        p.sneaking = false;
        w.tick();
        PlayerSwapHandItemsEvent plainF = pressF(w, p);
        assertTrue(plainF.isCancelled(), "cancel.swap-hands: the gun never goes to the off hand");
        assertNotNull(w.core.drones().activeOf(p.player), "plain F is not the drone hotkey (it needs sneaking)");
    }

    @Test
    void byDefaultTheKeyCallsNoDrone() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        assertTrue(w.core.drones().unlock(p.player, "machine_gun").ok());
        w.port().put(p.player, 0, w.port().plainItem("torch"));
        p.sneaking = true;
        assertFalse(pressF(w, p).isCancelled(), "the items swap as usual");
        assertNull(w.core.drones().activeOf(p.player));
    }

    @Test
    void withoutAGunTheKeyIsTheDroneHotkeyAgain() {
        GunWorld w = new GunWorld(dir);
        Mocks.TestPlayer p = pilot(w);
        w.hold(p, "rifle", 0);
        p.sneaking = true;
        pressF(w, p);
        assertNull(w.core.drones().activeOf(p.player));
        // the gun is put away: an empty slot is selected
        w.port().select(p.player, 4);
        w.guns().keys().slotChanged(p.player, 4);
        w.tick();
        PlayerSwapHandItemsEvent e = pressF(w, p);
        assertTrue(e.isCancelled());
        assertNotNull(w.core.drones().activeOf(p.player), "after putting the gun away, F calls the drone");

        // and nothing of the gun's keeps a plain item from swapping
        w.core.drones().hotkey(p.player);
        p.sneaking = false;
        w.port().put(p.player, 4, w.port().plainItem("torch"));
        w.tick();
        assertFalse(pressF(w, p).isCancelled());
    }

    @Test
    void theDefaultKeysMatchThePlan() {
        assertEquals(Map.of(GunAction.SHOOT, GunTrigger.RIGHT_CLICK, GunAction.SCOPE, GunTrigger.LEFT_CLICK,
                GunAction.RELOAD, GunTrigger.DROP, GunAction.SWITCH_MODE, GunTrigger.SWAP_HANDS,
                GunAction.SWITCH_AMMO, GunTrigger.SNEAK_SWAP_HANDS), GunKeys.DEFAULTS);
        assertEquals(Set.of(), Set.copyOf(new GunKeys(GunKeys.DEFAULTS).conflicts()));
    }
}
