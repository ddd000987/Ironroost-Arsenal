package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * State models (user decision: a switch, off by default). With
 * {@code guns.resource-pack.state-models: true} the gun in hand carries a second custom model data string while it is
 * reloaded, aimed, empty or carried sprinting, and loses it when that ends or the gun leaves the hand. Only those
 * strings change: never the gun's data on the item.
 */
class StateModelTest {

    @TempDir
    Path dir;

    static final List<String> PLAIN = List.of("ironroost:pistol");

    static List<String> state(String s) {
        return List.of("ironroost:pistol", s);
    }

    /** The bundled guns, with {@code guns:} lines in config.yml before the start. */
    private ReloadWorld world(String... gunsConfig) {
        StringBuilder sb = new StringBuilder("config-version: 1\nguns:\n");
        for (String line : gunsConfig) {
            sb.append(line).append('\n');
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("config.yml"), sb.toString());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new ReloadWorld(dir);
    }

    private ReloadWorld on() {
        return world("  aim-pose: false", "  resource-pack:", "    state-models: true"); // AimPoseTest has the raised model
    }

    private static List<String> strings(ReloadWorld r, int slot) {
        return r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, slot));
    }

    @Test
    void offByDefaultNothingChangesTheItem() {
        ReloadWorld r = new ReloadWorld(dir);
        assertFalse(r.w.guns().settings().stateModels(), "the user's decision: off unless switched on");
        r.hold("pistol");
        r.ann.sprinting = true;
        r.ticks(5);
        r.ann.sprinting = false;
        r.ammo("pistol-round", 10);
        r.pull();
        r.reloadKey();
        r.ticks(40);
        assertTrue(r.w.port().modelChanges.isEmpty(), "no item was touched for a state: " + r.w.port().modelChanges);
    }

    @Test
    void sprintingAimingReloadingAndEmptyEachShowTheirModel() {
        ReloadWorld r = on();
        assertTrue(r.w.guns().settings().stateModels());
        r.hold("pistol");
        r.tick();
        assertEquals(PLAIN, strings(r, 0));
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("sprint"), strings(r, 0));
        r.ann.sprinting = false;
        r.tick();
        assertEquals(PLAIN, strings(r, 0), "the state string is taken off again");

        r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK); // the pistol's scope
        r.tick();
        assertEquals(state("aim"), strings(r, 0));

        r.ammo("pistol-round", 10);
        r.ticks(10); // the scope's delay before the first shot
        r.pull();
        assertEquals(6, r.memory().magazine());
        r.reloadKey(); // a reload ends the zoom
        r.tick();
        assertEquals(state("reload"), strings(r, 0));
        r.ticks(40);
        assertEquals(PLAIN, strings(r, 0));

        for (int i = 0; i < 7; i++) {
            r.pull();
            r.ticks(8);
        }
        assertEquals(0, r.memory().magazine());
        assertEquals(state("empty"), strings(r, 0));
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("empty"), strings(r, 0), "empty comes before sprinting");
        r.reloadKey();
        r.tick();
        assertEquals(state("reload"), strings(r, 0), "reloading comes first of all");
    }

    @Test
    void aGunFiredWhileSprintingStaysRaisedUntilItRests() {
        ReloadWorld r = on();
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("sprint"), strings(r, 0));
        r.pull();
        r.tick();
        assertEquals(PLAIN, strings(r, 0), "the muzzle points where the player shoots");
        r.ticks(GunStates.SPRINT_POSE_AFTER_SHOT);
        assertEquals(state("sprint"), strings(r, 0));
    }

    @Test
    void aStateNeverWritesTheGunsData() {
        ReloadWorld r = on();
        r.hold("pistol");
        r.tick();
        int writes = r.w.port().writes.size();
        GunStack before = r.item();
        for (int i = 0; i < 6; i++) {
            r.ann.sprinting = !r.ann.sprinting;
            r.tick();
        }
        assertEquals(6, r.w.port().modelChanges.size(), "every change of state shows: " + r.w.port().modelChanges);
        assertEquals(writes, r.w.port().writes.size(), "only the model strings changed, never the gun's data");
        assertEquals(before, r.item());
    }

    @Test
    void aGunLeavingTheHandLosesItsState() {
        ReloadWorld r = on();
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("sprint"), strings(r, 0));
        r.w.port().select(r.ann.player, 1);
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        assertEquals(PLAIN, strings(r, 0), "switching slots takes it off");

        r.w.port().select(r.ann.player, 0);
        r.w.guns().keys().slotChanged(r.ann.player, 0);
        r.tick();
        assertEquals(state("sprint"), strings(r, 0));
        ItemStack item = r.w.port().itemAt(r.ann.player, 0);
        r.w.port().put(r.ann.player, 0, null);
        r.w.guns().hands().released(r.ann.player, item, r.w.port().data.get(item)); // dropped
        assertEquals(PLAIN, r.w.port().stringsOf(item), "a dropped gun shows its plain model");
    }

    @Test
    void takingAGunInHandClearsAStateItCarriedFromBefore() {
        ReloadWorld r = on();
        ItemStack old = r.w.guns().newItem(r.w.type("pistol"));
        r.w.port().modelStrings(old, state("reload")); // as a crash or another server left it
        r.w.port().put(r.ann.player, 0, old);
        r.w.port().select(r.ann.player, 0);
        r.w.guns().keys().slotChanged(r.ann.player, 0);
        r.tick();
        assertEquals(PLAIN, strings(r, 0));
    }

    @Test
    void switchingTheSettingOffTakesTheStatesOff() throws Exception {
        ReloadWorld r = on();
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("sprint"), strings(r, 0));
        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("state-models: true", "state-models: false"));
        r.w.core.turrets().reload();
        assertFalse(r.w.guns().settings().stateModels());
        assertEquals(PLAIN, strings(r, 0));
        r.ticks(3);
        assertEquals(PLAIN, strings(r, 0), "and it stays off");
    }

    @Test
    void theItemModelModeWritesTheStateTooButNothingWithout() {
        ReloadWorld r = world("  resource-pack:", "    state-models: true", "    model-mode: item-model");
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(state("sprint"), strings(r, 0), "the item model's definition selects on the second string");
        r.ann.sprinting = false;
        r.tick();
        assertEquals(List.of(), strings(r, 0));
    }

    @Test
    void grenadesNeverChange() {
        ReloadWorld r = on();
        r.hold("grenade");
        r.ann.sprinting = true;
        r.ticks(3);
        assertTrue(r.w.port().modelChanges.isEmpty(), "a stack of grenades is never rewritten: " + r.w.port().modelChanges);
    }

    /**
     * A gun moved in the player's own inventory while it showed a state (the server isn't told when) kept its state
     * model; once the owner switched state models off, nothing ever took it off again, so it was held in its sprint or
     * aim pose for good.
     */
    @Test
    void aStateLeftOnAGunMovedInTheInventoryComesOffOnceTheSettingIsOff() throws Exception {
        ReloadWorld r = world("  resource-pack:", "    state-models: true");
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(List.of("ironroost:pistol", "sprint"), strings(r, 0));
        ItemStack gun = r.w.port().itemAt(r.ann.player, 0);
        r.w.port().put(r.ann.player, 0, null);
        r.w.port().put(r.ann.player, 5, gun); // moved by a click in the player's own inventory

        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("state-models: true", "state-models: false"));
        r.w.core.turrets().reload();
        assertFalse(r.w.guns().settings().stateModels());
        assertEquals(List.of("ironroost:pistol", "sprint"), strings(r, 5), "the reload only reaches the hands");

        r.w.port().select(r.ann.player, 5);
        r.w.guns().keys().slotChanged(r.ann.player, 5);
        r.tick();
        assertEquals(List.of("ironroost:pistol"), strings(r, 5), "taken in hand, it shows its plain model again");

        int changes = r.w.port().modelChanges.size();
        r.w.port().select(r.ann.player, 1);
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        r.w.port().select(r.ann.player, 5);
        r.w.guns().keys().slotChanged(r.ann.player, 5);
        r.ticks(3);
        assertEquals(changes, r.w.port().modelChanges.size(), "a gun without a state is never rewritten while it's off");
    }
}
