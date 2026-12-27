package tw.sunlittown.ironroost.gun;

import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A heal amount another plugin sets to NaN heals nothing, and an injection used up without an eye position still heals.
 */
class InjectionAndDropKeyEdgeCasesTest {

    @TempDir
    Path dir;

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
