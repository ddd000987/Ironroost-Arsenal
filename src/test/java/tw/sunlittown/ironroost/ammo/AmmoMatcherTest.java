package tw.sunlittown.ironroost.ammo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static tw.sunlittown.ironroost.ammo.AmmoLedgerContractTest.*;

/** A06, the item side: only what an item really is counts, and nothing questionable falls back to an ordinary item. */
class AmmoMatcherTest {

    @Test
    void ordinaryItemsAreTheirMaterialsKind() {
        assertEquals(ARROW, AmmoMatcher.kindOf("ARROW", null, false, false, CATALOG));
        assertEquals(SPECTRAL, AmmoMatcher.kindOf("SPECTRAL_ARROW", null, false, false, CATALOG));
        assertNull(AmmoMatcher.kindOf("DIRT", null, false, false, CATALOG));
        assertNull(AmmoMatcher.kindOf("IRON_NUGGET", null, false, false, CATALOG), "an ordinary nugget is no shell");
    }

    @Test
    void aRenamedOrOtherwiseSpecialItemIsNoAmmo() {
        assertNull(AmmoMatcher.kindOf("ARROW", null, false, true, CATALOG));
        assertFalse(AmmoMatcher.is(ARROW, "ARROW", null, false, true));
    }

    @Test
    void customAmmoNeedsItsMarkAndItsMaterial() {
        assertEquals(SHELL, AmmoMatcher.kindOf("IRON_NUGGET", "shell", false, false, CATALOG));
        assertEquals(SHELL, AmmoMatcher.kindOf("IRON_NUGGET", "shell", false, true, CATALOG), "its name doesn't matter");
        assertEquals(LIGHT, AmmoMatcher.kindOf("IRON_NUGGET", "light", false, false, CATALOG), "same material, other mark");
        assertNull(AmmoMatcher.kindOf("DIAMOND", "shell", false, false, CATALOG), "the right mark on another material");
        assertNull(AmmoMatcher.kindOf("IRON_NUGGET", "bogus", false, false, CATALOG), "a mark naming no kind");
        assertNull(AmmoMatcher.kindOf("ARROW", "arrow", false, false, CATALOG), "a mark naming an ordinary kind");
        assertNull(AmmoMatcher.kindOf("IRON_NUGGET", null, true, false, CATALOG), "a broken mark");
        assertNull(AmmoMatcher.kindOf("ARROW", null, true, false, CATALOG), "a broken mark never falls back to ordinary");
        assertTrue(AmmoMatcher.is(SHELL, "IRON_NUGGET", "shell", false, true));
        assertFalse(AmmoMatcher.is(SHELL, "IRON_NUGGET", "light", false, false));
        assertFalse(AmmoMatcher.is(SHELL, "IRON_NUGGET", "shell", true, false));
        assertFalse(AmmoMatcher.is(ARROW, "ARROW", "arrow", false, false));
    }

    @Test
    void theInventoryRuleIsTheSame() {
        var shell = tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.of(SHELL);
        var arrow = tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.of(ARROW);
        assertTrue(shell.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("IRON_NUGGET", "shell", 1, true)));
        assertFalse(shell.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("DIAMOND", "shell", 1, true)));
        assertFalse(shell.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("IRON_NUGGET", "light", 1, true)));
        assertFalse(shell.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("IRON_NUGGET", null, 1, true, true)));
        assertTrue(arrow.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("ARROW", null, 3, false)));
        assertFalse(arrow.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("ARROW", null, 3, true)), "renamed");
        assertFalse(arrow.matches(new tw.sunlittown.turrets.platform.PlayerItems.Stack("ARROW", null, 3, true, true)), "broken mark");
    }
}
