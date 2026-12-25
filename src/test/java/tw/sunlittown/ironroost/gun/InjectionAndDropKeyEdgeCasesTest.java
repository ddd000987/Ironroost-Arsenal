package tw.sunlittown.ironroost.gun;

import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Q is kept from dropping the main gun only when the off hand's gun really reloads with it, a heal
 * amount another plugin sets to NaN heals nothing, and an injection used up without an eye position still heals.
 */
class InjectionAndDropKeyEdgeCasesTest {

    @TempDir
    Path dir;

    /** A gun allowed in both hands whose Q switches the fire mode and whose reload is on sneak + Q only. */
    static final String SWITCHER = """
            shoot: {mode: semi, modes: [semi, auto], mode-trigger: drop, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            dual-wield: true
            reload:
              trigger: sneak-drop
              magazine: 10
              ammo: [pistol-round]
              duration-ticks: 10
            """;

    @Test
    void anOffHandGunWhoseQIsNoReloadDoesntKeepTheMainGunFromBeingDropped() {
        ReloadWorld r = new ReloadWorld(dir, new String[] {"quiet.yml", InjectionAndDropKeyTest.QUIET},
                new String[] {"switcher.yml", SWITCHER});
        r.hold("quiet");
        r.w.port().put(r.ann.player, GunPort.OFF_HAND_SLOT, r.w.guns().newItem(r.w.type("switcher")));
        r.w.guns().hands().inHand(r.ann.player);
        assertTrue(r.w.guns().hands().dualWielding(r.ann.player));
        ItemStack mainItem = r.w.port().itemAt(r.ann.player, 0);
        assertFalse(r.w.guns().keys().dropKey(r.ann.player, mainItem),
                "the off hand's Q would do nothing while dual wielding, so Q drops the main gun");
    }

    @Test
    void aHealAmountSetToNaNHealsNothing() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.ann.health = 10;
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof EntityRegainHealthEvent r) {
                r.setAmount(Double.NaN);
            }
        });
        b.hold("stim", 3);
        b.pull();
        Double healed = b.w.port().healed.get(b.ann.id);
        assertTrue(healed == null || healed == 0, "no NaN reaches the player's health: " + healed);
    }

    @Test
    void anInjectionUsedUpWithoutAnEyePositionStillHeals() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.ann.health = 10;
        b.hold("stim", 3);
        b.w.port().noEye = true;
        b.pull();
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0), "the stim was used up");
        assertEquals(8, b.w.port().healed.get(b.ann.id), 1e-9, "so it heals");
        assertFalse(b.w.port().effects.isEmpty(), "and gives its effects");
    }
}
