package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Edge cases of dual wielding. */
class DualWieldEdgeCasesTest {

    @TempDir
    Path dir;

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

    private static List<String> strings(ReloadWorld r, int slot) {
        return r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, slot));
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

    /**
     * Dual wielding didn't ask whether the player may use the off hand's gun: a player without its permission lost the
     * main hand's left click (the pistol's scope) to a gun that only answered "no permission".
     */
    @Test
    void aPlayerWhoMayNotUseTheOffHandsGunKeepsTheMainHandsScope() {
        ReloadWorld r = world();
        r.ann.denied.add("ironroost.arsenal.gun.type.revolver");
        r.hold("pistol");
        r.w.port().put(r.ann.player, GunPort.OFF_HAND_SLOT, r.w.guns().newItem(r.w.type("revolver")));
        r.w.guns().hands().inHand(r.ann.player);
        int rounds = r.w.inSlot(r.ann, GunPort.OFF_HAND_SLOT).magazine();
        assertFalse(r.w.guns().hands().dualWielding(r.ann.player));
        assertTrue(r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK).handled());
        assertTrue(r.holder().zooming(), "the left click works the main hand's pistol: its scope");
        assertEquals(rounds, r.w.inSlot(r.ann, GunPort.OFF_HAND_SLOT).magazine(), "the revolver never fired");

        r.ann.denied.clear();
        r.w.guns().hands().inHand(r.ann.player);
        assertTrue(r.w.guns().hands().dualWielding(r.ann.player), "with the permission back, the two guns are dual wielded");
    }
}
